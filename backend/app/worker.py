from __future__ import annotations

import asyncio
import json
import queue
from datetime import datetime, timezone
from typing import Any
from uuid import UUID

from sqlalchemy import select

from .db import SessionLocal
from .engine_client import run_engine_job
from .models import Bug, LlmCall, Patch, Project, RepairJob, RepairJobEvent
from .schemas import EngineRunRequest

job_streams: dict[str, queue.Queue[dict[str, Any]]] = {}


def ensure_job_stream(job_id: UUID) -> queue.Queue[dict[str, Any]]:
    key = str(job_id)
    if key not in job_streams:
        job_streams[key] = queue.Queue()
    return job_streams[key]


def _now() -> datetime:
    return datetime.now(timezone.utc)


def enqueue_job_event(db, job_id: UUID, event_type: str, payload: dict[str, Any], generation: int | None = None) -> None:
    query = select(RepairJobEvent.sequence).where(RepairJobEvent.job_id == job_id).order_by(RepairJobEvent.sequence.desc())
    next_sequence = (db.execute(query).scalars().first() or 0) + 1
    event = RepairJobEvent(
        job_id=job_id,
        sequence=next_sequence,
        event_type=event_type,
        generation=generation,
        payload=payload,
    )
    db.add(event)
    db.commit()
    db.refresh(event)
    ensure_job_stream(job_id).put(
        {
            "event": event_type,
            "sequence": event.sequence,
            "generation": generation,
            "payload": payload,
        }
    )


def _build_request(db, job: RepairJob) -> tuple[EngineRunRequest, Project, Bug]:
    project = db.get(Project, job.project_id)
    bug = db.get(Bug, job.bug_id)
    if project is None or bug is None:
        raise RuntimeError("Job references missing project or bug")

    request = EngineRunRequest(
        job_id=job.id,
        project_name=project.name,
        project_path=project.source_path,
        project_zip_path=project.source_zip_path,
        failing_tests=bug.failing_tests.get("items", []),
        config={
            "population_size": job.population_size,
            "max_generations": job.max_generations,
            "llm_strategy": job.llm_strategy,
            "max_cost_usd": float(job.max_cost_usd),
            "plateau_generations": 3,
        },
        bug_description=bug.description,
        language=job.language or "auto",
    )
    return request, project, bug


def run_repair_job(job_id: str) -> None:
    db = SessionLocal()
    try:
        job_uuid = UUID(job_id)
        job = db.get(RepairJob, job_uuid)
        if job is None:
            return

        job.status = "running"
        job.started_at = job.started_at or _now()
        db.commit()
        db.refresh(job)
        # Fresh LLM spend ledger for this job so max_cost_usd actually gates paid calls.
        from .budget import job_budgets

        job_budgets.reset(str(job.id))
        enqueue_job_event(db, job.id, "job.started", {"status": job.status})

        request, project, bug = _build_request(db, job)
        engine_result = run_engine_job(request)

        total_cost = 0.0
        total_tokens = 0
        operators: list[str] = []

        for generation in engine_result.generations:
            operators.append(generation.operator)
            total_cost += generation.cost_usd
            total_tokens += generation.total_tokens

            patch = Patch(
                job_id=job.id,
                project_id=project.id,
                bug_id=bug.id,
                generation=generation.generation,
                rank=1,
                fitness=generation.fitness,
                diff=generation.diff,
                plausible=generation.plausible,
                needs_review=generation.needs_review,
                operators_used={"primary": generation.operator},
                cost_usd=generation.cost_usd,
                tier=generation.tier,
                summary=generation.summary,
            )
            db.add(patch)
            db.flush()

            llm_call = LlmCall(
                job_id=job.id,
                patch_id=patch.id,
                tier=generation.tier,
                provider=generation.llm_provider,
                model=generation.llm_model,
                prompt_tokens=generation.prompt_tokens,
                completion_tokens=generation.completion_tokens,
                total_tokens=generation.total_tokens,
                latency_ms=generation.latency_ms,
                cost_usd=generation.cost_usd,
                prompt_text=json.dumps({"job_id": str(job.id), "generation": generation.generation}),
                response_text=json.dumps(generation.model_dump(mode="json")),
                call_metadata={"operator": generation.operator},
            )
            db.add(llm_call)
            db.commit()

            enqueue_job_event(
                db,
                job.id,
                "generation.completed",
                {
                    "generation": generation.generation,
                    "fitness": generation.fitness,
                    "operator": generation.operator,
                    "tier": generation.tier,
                    "summary": generation.summary,
                    "diff": generation.diff,
                    "plausible": generation.plausible,
                    "needs_review": generation.needs_review,
                    "cost_usd": generation.cost_usd,
                    "total_tokens": generation.total_tokens,
                },
                generation=generation.generation,
            )

            job.current_generation = generation.generation
            job.best_fitness = generation.fitness if job.best_fitness is None else max(float(job.best_fitness), generation.fitness)
            job.cost_usd = total_cost
            job.total_tokens = total_tokens
            job.tier = generation.tier
            job.operators_used = {"sequence": operators}
            job.result_diff = engine_result.final_diff
            job.result_summary = engine_result.final_summary
            db.commit()

        job.status = "completed" if engine_result.plausible else "needs_review"
        job.completed_at = _now()
        job.result_diff = engine_result.final_diff
        job.result_summary = engine_result.final_summary
        job.cost_usd = total_cost
        job.total_tokens = total_tokens
        job.operators_used = {"sequence": operators}
        db.commit()
        enqueue_job_event(
            db,
            job.id,
            "job.completed",
            {
                "status": job.status,
                "cost_usd": total_cost,
                "total_tokens": total_tokens,
                "best_fitness": float(job.best_fitness or 0.0),
                "plausible": engine_result.plausible,
                "needs_review": engine_result.needs_review,
                "result_diff": engine_result.final_diff,
                "result_summary": engine_result.final_summary,
            },
        )
    except Exception as exc:  # pragma: no cover - background job safety net
        job = db.get(RepairJob, UUID(job_id))
        if job is not None:
            job.status = "failed"
            job.error_message = str(exc)
            job.completed_at = _now()
            db.commit()
            enqueue_job_event(db, job.id, "job.failed", {"error": str(exc)})
    finally:
        db.close()


def replay_events(db, job_id: UUID) -> list[dict[str, Any]]:
    rows = (
        db.execute(select(RepairJobEvent).where(RepairJobEvent.job_id == job_id).order_by(RepairJobEvent.sequence.asc()))
        .scalars()
        .all()
    )
    return [
        {"event": row.event_type, "sequence": row.sequence, "generation": row.generation, "payload": row.payload}
        for row in rows
    ]


async def stream_queue(job_id: UUID, after_sequence: int = 0):
    job_queue = ensure_job_stream(job_id)
    while True:
        payload = await asyncio.to_thread(job_queue.get)
        if payload.get("sequence", 0) <= after_sequence:
            continue
        yield payload
        if payload["event"] in {"job.completed", "job.failed"}:
            break