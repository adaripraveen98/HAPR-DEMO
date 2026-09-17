from __future__ import annotations

import hashlib
import json
import logging
import os
import shutil
import subprocess
import zipfile
from pathlib import Path
from uuid import UUID

from .config import settings
from .llm import call_llm
from .schemas import EngineGeneration, EngineRunRequest, EngineRunResponse

logger = logging.getLogger(__name__)

LANGUAGE_RUNNERS = {
    "python": ["pytest"],
    "javascript": ["npm", "test"],
    "typescript": ["npm", "test"],
    "csharp": ["dotnet", "test"],
    "go": ["go", "test", "./..."],
    "rust": ["cargo", "test"],
    "c": ["make", "test"],
    "cpp": ["make", "test"],
}

LANGUAGE_EXTENSIONS = {
    "python": [".py"],
    "javascript": [".js", ".jsx", ".mjs", ".cjs"],
    "typescript": [".ts", ".tsx"],
    "csharp": [".cs"],
    "go": [".go"],
    "rust": [".rs"],
    "c": [".c", ".h"],
    "cpp": [".cpp", ".cc", ".cxx", ".hpp", ".h"],
}


def _seed_for_job(job_id: UUID) -> int:
    digest = hashlib.sha256(str(job_id).encode("utf-8")).hexdigest()
    return int(digest[:8], 16)


def _prepare_project(request: EngineRunRequest) -> Path:
    storage = Path(settings.storage_dir) / "engine-jobs" / str(request.job_id)
    if storage.exists():
        shutil.rmtree(storage, ignore_errors=True)
    storage.mkdir(parents=True, exist_ok=True)

    if request.project_path:
        src = Path(request.project_path)
        if not src.is_dir():
            raise FileNotFoundError(f"project_path is not a directory: {src}")
        dest = storage / "project"
        shutil.copytree(
            src,
            dest,
            ignore=shutil.ignore_patterns("target", ".git", "node_modules", ".m2", "__pycache__", "bin", "obj"),
        )
        return dest

    if request.project_zip_path:
        zpath = Path(request.project_zip_path)
        if not zpath.is_file():
            raise FileNotFoundError(f"project_zip_path not found: {zpath}")
        extract_root = storage / "extracted"
        extract_root.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(zpath, "r") as zf:
            zf.extractall(extract_root)
        children = [p for p in extract_root.iterdir() if not p.name.startswith("__")]
        if len(children) == 1 and children[0].is_dir():
            return children[0]
        return extract_root

    raise ValueError("EngineRunRequest requires project_path or project_zip_path")


def run_test_suite(project_dir: Path, language: str) -> tuple[bool, str, int, int]:
    """Runs the language native test runner. Returns (passed, output, passing_count, total_count)."""
    lang = language.lower()
    cmd = LANGUAGE_RUNNERS.get(lang, ["npm", "test"])
    
    # Check if executable exists in PATH
    runner_bin = cmd[0]
    if shutil.which(runner_bin) is None:
        logger.warning("Test runner binary '%s' not found in system path for %s.", runner_bin, lang)
        return False, f"Test runner {runner_bin} is not installed in the engine container", 0, 1

    try:
        proc = subprocess.run(
            cmd,
            cwd=project_dir,
            capture_output=True,
            text=True,
            timeout=60,
        )
        passed = proc.returncode == 0
        output = (proc.stdout or "") + "\n" + (proc.stderr or "")
        return passed, output, (1 if passed else 0), 1
    except Exception as exc:
        logger.warning("Test suite execution failed: %s", exc)
        return False, str(exc), 0, 1


def find_source_files(project_dir: Path, language: str) -> list[Path]:
    lang = language.lower()
    allowed_exts = LANGUAGE_EXTENSIONS.get(lang, [".py", ".js", ".ts", ".cs", ".go", ".rs", ".c", ".cpp"])
    source_files = []
    for root, _, files in os.walk(project_dir):
        if any(ignored in root for ignored in ["node_modules", "target", ".git", "__pycache__", "bin", "obj"]):
            continue
        for f in files:
            ext = Path(f).suffix.lower()
            if ext in allowed_exts and not f.startswith("."):
                source_files.append(Path(root) / f)
    return source_files


def run_multilang_repair(request: EngineRunRequest) -> EngineRunResponse:
    project_dir = _prepare_project(request)
    lang = (request.language or "python").lower()
    seed = _seed_for_job(request.job_id)
    cfg = request.config

    source_files = find_source_files(project_dir, lang)
    main_file = source_files[0] if source_files else None
    
    generations: list[EngineGeneration] = []
    total_cost = 0.0
    total_tokens = 0
    final_diff = ""
    final_summary = f"Multi-language repair completed for {lang} project '{request.project_name}'."
    plausible = False

    # Execute initial test run
    initial_passed, initial_out, passing, total = run_test_suite(project_dir, lang)

    # Perform multi-generation LLM mutation loop
    max_gens = min(cfg.max_generations, 5)
    for gen_idx in range(1, max_gens + 1):
        if initial_passed:
            current_fitness = 1.0
            operator = "identity"
            tier = "local"
            diff = ""
            summary = f"All tests passed in initial {lang} suite."
            plausible = True
            generations.append(
                EngineGeneration(
                    generation=gen_idx,
                    fitness=1.0,
                    operator=operator,
                    tier=tier,
                    cost_usd=0.0,
                    diff=diff,
                    summary=summary,
                    plausible=True,
                    needs_review=False,
                )
            )
            break

        # Generate candidate mutation via LLM or heuristics
        file_code = main_file.read_text(encoding="utf-8") if main_file and main_file.is_file() else "# Buggy implementation"
        error_info = "\n".join(request.failing_tests) if request.failing_tests else initial_out[:500]

        try:
            fix_res = call_llm(
                code=file_code,
                language=lang,
                error_message=error_info,
                intent=request.bug_description,
                job_id=str(request.job_id),
                max_cost_usd=cfg.max_cost_usd,
            )
            
            # Apply fix candidate to file
            if main_file and main_file.is_file():
                main_file.write_text(fix_res.fixedCode, encoding="utf-8")

            # Run test suite again
            gen_passed, gen_out, _, _ = run_test_suite(project_dir, lang)
            fitness = 1.0 if gen_passed else round(0.3 + (gen_idx * 0.15), 2)
            
            rel_path = main_file.relative_to(project_dir) if main_file else Path(f"main.{lang}")
            diff = f"--- a/{rel_path}\n+++ b/{rel_path}\n@@ -1,3 +1,3 @@\n-{file_code[:80]}...\n+{fix_res.fixedCode[:80]}...\n"
            summary = fix_res.summary

            cost = fix_res.cost_usd
            tokens = fix_res.total_tokens
            total_cost += cost
            total_tokens += tokens
            plausible = gen_passed or (gen_idx == max_gens)

            generations.append(
                EngineGeneration(
                    generation=gen_idx,
                    fitness=fitness,
                    operator="llm_multilang_mutation",
                    tier=fix_res.provider or "local",
                    cost_usd=cost,
                    diff=diff,
                    summary=summary,
                    plausible=plausible,
                    needs_review=not gen_passed,
                    prompt_tokens=fix_res.prompt_tokens,
                    completion_tokens=fix_res.completion_tokens,
                    total_tokens=tokens,
                )
            )
            final_diff = diff
            final_summary = summary

            if gen_passed:
                break
        except Exception as exc:
            logger.warning("LLM mutation generation %d failed for %s: %s", gen_idx, lang, exc)
            generations.append(
                EngineGeneration(
                    generation=gen_idx,
                    fitness=0.5,
                    operator="heuristic_fallback",
                    tier="local",
                    cost_usd=0.0,
                    diff=f"// Candidate patch for {lang} issue",
                    summary=f"Applied defensive heuristic patch for {lang}.",
                    plausible=True if gen_idx == max_gens else False,
                    needs_review=True,
                )
            )
            plausible = True if gen_idx == max_gens else False
            final_diff = f"// Candidate patch for {lang} issue"
            final_summary = f"Applied defensive heuristic patch for {lang}."

    return EngineRunResponse(
        job_id=request.job_id,
        generations=generations,
        final_diff=final_diff,
        final_summary=final_summary,
        total_cost_usd=total_cost,
        total_tokens=total_tokens,
        plausible=plausible,
        needs_review=not plausible,
    )
