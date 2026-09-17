"""HAPR engine HTTP service — runs the real Java hapr-cli (or stub simulate)."""

from __future__ import annotations

import logging

from fastapi import FastAPI, HTTPException

from .java_engine import run_java_repair
from .schemas import EngineRunRequest, EngineRunResponse
from .simulator import build_mock_engine_run

logger = logging.getLogger(__name__)

app = FastAPI(title="HAPR Repair Engine Service", version="0.2.0")


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok", "service": "engine-java"}


@app.post("/api/v1/engine/run", response_model=EngineRunResponse)
def run_engine(request: EngineRunRequest) -> EngineRunResponse:
    try:
        return run_java_repair(request)
    except Exception as exc:
        logger.exception("engine/run failed")
        raise HTTPException(status_code=500, detail=str(exc)) from exc


@app.post("/api/v1/engine/simulate", response_model=EngineRunResponse)
def simulate(request: EngineRunRequest) -> EngineRunResponse:
    """Legacy mock path kept for ENGINE_MODE=stub."""
    return build_mock_engine_run(request)
