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
from .schemas import EngineGeneration, EngineRunRequest, EngineRunResponse

logger = logging.getLogger(__name__)


def _llm_probability(strategy: str) -> str:
    s = (strategy or "adaptive").strip().lower()
    if s in {"off", "none", "classical", "0"}:
        return "0"
    if s in {"adaptive", "auto", "-1"}:
        return "-1"
    try:
        value = float(s)
        return str(value)
    except ValueError:
        return "-1"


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
            ignore=shutil.ignore_patterns("target", ".git", "node_modules", ".m2", "work*"),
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
        # If zip contains a single top-level dir, use it; else use extract_root.
        children = [p for p in extract_root.iterdir() if not p.name.startswith("__")]
        if len(children) == 1 and children[0].is_dir():
            return children[0]
        return extract_root

    raise ValueError("EngineRunRequest requires project_path or project_zip_path")


def run_java_repair(request: EngineRunRequest) -> EngineRunResponse:
    jar = Path(settings.hapr_cli_jar)
    if not jar.is_file():
        raise FileNotFoundError(
            f"HAPR CLI jar not found at {jar}. Build repair-engine or set HAPR_CLI_JAR."
        )

    project_dir = _prepare_project(request)
    work_dir = Path(settings.storage_dir) / "engine-jobs" / str(request.job_id) / "work"
    work_dir.mkdir(parents=True, exist_ok=True)
    json_out = Path(settings.storage_dir) / "engine-jobs" / str(request.job_id) / "report.json"
    maven_repo = Path(settings.storage_dir) / "engine-m2"
    maven_repo.mkdir(parents=True, exist_ok=True)

    cfg = request.config
    cmd = [
        settings.java_bin,
        "-jar",
        str(jar),
        "--project",
        str(project_dir),
        "--work",
        str(work_dir),
        "--maven-repo",
        str(maven_repo),
        "--population",
        str(cfg.population_size),
        "--generations",
        str(cfg.max_generations),
        "--llm-probability",
        _llm_probability(cfg.llm_strategy),
        "--fix-api",
        settings.fix_api_base_for_engine,
        "--ollama",
        settings.ollama_base_url,
        "--model",
        settings.ollama_model,
        "--sandbox",
        settings.engine_sandbox,
        "--localization",
        settings.localization_mode,
        "--json-out",
        str(json_out),
        "--job-id",
        str(request.job_id),
        "--seed",
        str(_seed_for_job(request.job_id)),
    ]
    if request.failing_tests:
        # Hints for FaultLocalizer (--prefer-classes); baseline failing tests also feed heuristics.
        prefer = ",".join(
            t.split("#", 1)[0].strip() for t in request.failing_tests if t and t.strip()
        )
        if prefer:
            cmd.extend(["--prefer-classes", prefer])

    env = os.environ.copy()
    if settings.hapr_mvn:
        env["HAPR_MVN"] = settings.hapr_mvn
    # Budget + provenance headers for /api/v1/fix (hosted Tier-1 cost guardrail).
    env["HAPR_JOB_ID"] = str(request.job_id)
    env["HAPR_MAX_COST_USD"] = str(float(cfg.max_cost_usd))
    env["ACTIVE_LLM_PROVIDER"] = settings.active_llm_provider

    logger.info("Starting Java repair engine: %s", " ".join(cmd))
    proc = subprocess.run(
        cmd,
        capture_output=True,
        text=True,
        env=env,
        timeout=settings.engine_timeout_seconds,
        check=False,
    )
    stdout_tail = (proc.stdout or "")[-4000:]
    stderr_tail = (proc.stderr or "")[-4000:]
    if not json_out.is_file():
        raise RuntimeError(
            "Java engine did not write JSON report.\n"
            f"exit={proc.returncode}\nstdout:\n{stdout_tail}\nstderr:\n{stderr_tail}"
        )

    raw = json.loads(json_out.read_text(encoding="utf-8"))
    # Ensure job_id is present / correct type
    raw["job_id"] = str(request.job_id)
    generations = [
        EngineGeneration.model_validate(item) for item in raw.get("generations", [])
    ]
    if not generations:
        generations = [
            EngineGeneration(
                generation=0,
                fitness=0.0,
                operator="identity",
                tier="classical",
                cost_usd=0.0,
                diff="",
                summary=raw.get("final_summary") or "no generations",
                plausible=bool(raw.get("plausible", False)),
                needs_review=bool(raw.get("needs_review", True)),
            )
        ]

    return EngineRunResponse(
        job_id=request.job_id if isinstance(request.job_id, UUID) else UUID(str(request.job_id)),
        generations=generations,
        final_diff=str(raw.get("final_diff") or ""),
        final_summary=str(raw.get("final_summary") or ""),
        total_cost_usd=float(raw.get("total_cost_usd") or 0.0),
        total_tokens=int(raw.get("total_tokens") or 0),
        plausible=bool(raw.get("plausible", False)),
        needs_review=bool(raw.get("needs_review", not raw.get("plausible", False))),
    )
