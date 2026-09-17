from __future__ import annotations

from hashlib import sha256
from pathlib import Path
from uuid import UUID

from .schemas import EngineGeneration, EngineRunRequest, EngineRunResponse


def _project_tag(request: EngineRunRequest) -> str:
    if request.project_name:
        return request.project_name.replace(" ", "_")
    if request.project_path:
        return Path(request.project_path).name or "project"
    return f"job-{str(request.job_id)[:8]}"


def _seed_value(job_id: UUID) -> int:
    digest = sha256(str(job_id).encode("utf-8")).hexdigest()
    return int(digest[:8], 16)


def build_mock_engine_run(request: EngineRunRequest) -> EngineRunResponse:
    seed = _seed_value(request.job_id)
    project_tag = _project_tag(request)
    generations: list[EngineGeneration] = []

    base_fitness = 0.28 + ((seed % 9) * 0.02)
    operator_cycle = ["classical_delete", "classical_replace", "llm_local", "llm_local", "llm_local"]
    tier_cycle = ["classical", "classical", "local", "local", "local"]
    summary_cycle = [
        "Guard null dataset access before iteration.",
        "Tighten the replacement branch to preserve the happy path.",
        "Use a local-model suggestion to reduce the failing branch to one check.",
        "Refine the guard and keep the rest of the method intact.",
        "Patch validated against the mock fitness gate.",
    ]
    diff_cycle = [
        f"--- a/{project_tag}/src/Main.java\n+++ b/{project_tag}/src/Main.java\n@@\n-    return riskyCall();\n+    if (dataset == null) {{\n+        return Collections.emptyList();\n+    }}\n+    return riskyCall();\n",
        f"--- a/{project_tag}/src/Main.java\n+++ b/{project_tag}/src/Main.java\n@@\n-    value = compute(value);\n+    if (value == null) {{\n+        return fallback();\n+    }}\n+    value = compute(value);\n",
        f"--- a/{project_tag}/src/Main.java\n+++ b/{project_tag}/src/Main.java\n@@\n-    handle(event);\n+    if (event != null) {{\n+        handle(event);\n+    }}\n",
    ]

    current_fitness = base_fitness
    for generation in range(1, min(request.config.max_generations, 5) + 1):
        if generation < 3:
            current_fitness = min(0.72, current_fitness + 0.08)
        elif generation == 3:
            current_fitness = current_fitness
        else:
            current_fitness = 1.0 if generation == min(request.config.max_generations, 5) else min(0.95, current_fitness + 0.14)

        operator = operator_cycle[generation - 1]
        tier = tier_cycle[generation - 1]
        diff = diff_cycle[min(generation - 1, len(diff_cycle) - 1)]
        summary = summary_cycle[min(generation - 1, len(summary_cycle) - 1)]
        plausible = generation >= 4 or current_fitness >= 0.95
        needs_review = not plausible or generation < 5
        generations.append(
            EngineGeneration(
                generation=generation,
                fitness=round(current_fitness, 4),
                operator=operator,
                tier=tier,
                cost_usd=0.0,
                diff=diff,
                summary=summary,
                plausible=plausible,
                needs_review=needs_review,
                prompt_tokens=120 + generation * 11,
                completion_tokens=55 + generation * 7,
                total_tokens=175 + generation * 18,
                latency_ms=120 + generation * 15,
            )
        )

    final_generation = generations[-1]
    total_tokens = sum(item.total_tokens for item in generations)

    return EngineRunResponse(
        job_id=request.job_id,
        generations=generations,
        final_diff=final_generation.diff,
        final_summary=final_generation.summary,
        total_cost_usd=0.0,
        total_tokens=total_tokens,
        plausible=final_generation.plausible,
        needs_review=final_generation.needs_review,
    )