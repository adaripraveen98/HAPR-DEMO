from __future__ import annotations

import logging
from pathlib import Path

import httpx

from .config import settings
from .java_engine import run_java_repair
from .schemas import EngineRunRequest, EngineRunResponse
from .simulator import build_mock_engine_run

from .multilang_engine import run_multilang_repair

logger = logging.getLogger(__name__)


def run_engine_job(request: EngineRunRequest) -> EngineRunResponse:
    lang = (request.language or "java").strip().lower()
    
    # Non-java projects use the multi-language repair engine directly
    if lang != "java":
        try:
            return run_multilang_repair(request)
        except Exception as exc:
            logger.exception("Multi-language engine failed for %s", lang)
            return build_mock_engine_run(request)

    mode = (settings.engine_mode or "java").strip().lower()

    if mode == "stub":
        return _run_stub(request)

    jar = Path(settings.hapr_cli_jar)
    errors: list[str] = []

    if jar.is_file():
        try:
            return run_java_repair(request)
        except Exception as exc:
            logger.exception("Inline Java engine failed")
            errors.append(f"inline: {exc}")
    else:
        errors.append(f"inline: jar missing at {jar}")

    try:
        return _run_remote_java(request)
    except Exception as exc:
        logger.exception("Remote Java engine failed")
        errors.append(f"remote: {exc}")

    if settings.allow_engine_stub_fallback:
        logger.warning("Falling back to stub simulator (%s)", "; ".join(errors))
        return build_mock_engine_run(request)

    return run_multilang_repair(request)


def _run_remote_java(request: EngineRunRequest) -> EngineRunResponse:
    payload = request.model_dump(mode="json")
    with httpx.Client(timeout=settings.engine_timeout_seconds) as client:
        response = client.post(f"{settings.engine_base_url}/api/v1/engine/run", json=payload)
        response.raise_for_status()
        return EngineRunResponse.model_validate(response.json())


def _run_stub(request: EngineRunRequest) -> EngineRunResponse:
    payload = request.model_dump(mode="json")
    try:
        with httpx.Client(timeout=60.0) as client:
            response = client.post(
                f"{settings.engine_base_url}/api/v1/engine/simulate", json=payload
            )
            response.raise_for_status()
            return EngineRunResponse.model_validate(response.json())
    except Exception:
        return build_mock_engine_run(request)
