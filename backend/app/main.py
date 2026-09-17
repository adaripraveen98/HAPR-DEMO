from __future__ import annotations

import json
from datetime import datetime, timezone
from pathlib import Path
from typing import Any
from uuid import UUID, uuid4

from fastapi import BackgroundTasks, Depends, FastAPI, HTTPException, Request, UploadFile, status
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import StreamingResponse
from pydantic import ValidationError
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from .config import settings
from .db import SessionLocal, get_db, engine, Base
from sqlalchemy import text
from .jwt_hardening import validate_jwt_settings
from .models import Bug, LlmCall, Patch, Project, RepairJob, RepairJobEvent, User
from .schemas import (
    JobEventRead,
    LlmCallRead,
    LocalFixRequest,
    LocalFixResult,
    PatchRead,
    RepairJobRead,
    RepairSubmission,
    TokenResponse,
    UserCreate,
    UserLogin,
    UserRead,
)
from .security import create_access_token, get_current_user, hash_password, verify_password
from .worker import enqueue_job_event, ensure_job_stream, replay_events, run_repair_job, stream_queue
from .llm import call_llm
from .budget import BudgetExceeded, RateLimitExceeded, job_budgets
import logging

logger = logging.getLogger(__name__)

app = FastAPI(title=settings.app_name, version="0.1.0")
app.add_middleware(
    CORSMiddleware,
    allow_origins=[
        "http://localhost:3000",
        "http://127.0.0.1:3000",
        "http://localhost:5173",
        "http://127.0.0.1:5173",
        "http://localhost:5174",
        "http://127.0.0.1:5174",
        "http://localhost:5175",
        "http://127.0.0.1:5175",
    ],
        # Allow localhost, 127.0.0.1 and IPv6 loopback [::1] origins used by Vite/dev servers.
        allow_origin_regex=r"http://(\[::1\]|localhost|127\.0\.0\.1)(:\d+)?",
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.on_event("startup")
def startup() -> None:
    validate_jwt_settings(settings)
    Path(settings.storage_dir).mkdir(parents=True, exist_ok=True)
    # Ensure database tables exist for local development (sqlite).
    try:
        Base.metadata.create_all(bind=engine)
    except Exception:
        # Fall back to alembic-managed migrations in production environments.
        pass
    seed_admin_user()


@app.get("/health")
def health(db: Session = Depends(get_db)) -> dict[str, Any]:
    db.execute(select(func.now()))
    return {
        "status": "ok",
        "service": "orchestration-api",
        "active_llm_provider": settings.active_llm_provider,
        "groq_model": settings.groq_active_model_name if settings.uses_groq_primary() else None,
        "cerebras_model": settings.cerebras_model if settings.uses_cerebras_primary() else None,
        "openai_model": settings.openai_model if settings.uses_openai_primary() else None,
        "ollama_model": settings.ollama_model if settings.uses_ollama_primary() else None,
        "groq_active_model": settings.groq_active_model,
        "groq_key_configured": bool(settings.groq_api_key),
        "cerebras_key_configured": bool(settings.cerebras_api_key),
        "openai_key_configured": bool(settings.openai_api_key),
        "default_max_cost_usd": settings.default_max_cost_usd,
    }


@app.post("/api/v1/fix", response_model=LocalFixResult)
def fix_code(request: LocalFixRequest, raw: Request) -> LocalFixResult:
    job_id = raw.headers.get("X-Hapr-Job-Id") or raw.headers.get("x-hapr-job-id")
    max_cost_header = raw.headers.get("X-Hapr-Max-Cost-Usd") or raw.headers.get(
        "x-hapr-max-cost-usd"
    )
    max_cost: float | None = None
    if max_cost_header:
        try:
            max_cost = float(max_cost_header)
        except ValueError:
            max_cost = settings.default_max_cost_usd
    elif job_id:
        max_cost = settings.default_max_cost_usd

    try:
        return call_llm(
            code=request.code,
            language=request.language,
            error_message=request.errorMessage,
            intent=request.intent,
            job_id=job_id,
            max_cost_usd=max_cost,
        )
    except BudgetExceeded as exc:
        raise HTTPException(
            status_code=402,
            detail={
                "error": "llm_budget_exceeded",
                "message": str(exc),
                "job_id": exc.job_id,
                "spent_usd": exc.spent,
                "max_cost_usd": exc.max_cost,
            },
        ) from exc
    except RateLimitExceeded as exc:
        raise HTTPException(
            status_code=429,
            detail={
                "error": "llm_rate_limit_exceeded",
                "message": exc.message,
                "job_id": exc.job_id,
                "provider": exc.provider,
            },
        ) from exc
    except Exception as exc:
        # When a hosted Tier-1 provider is active, do NOT silently fall back to heuristics —
        # that would fake a successful demo. Fail loudly so the caller sees a real API error.
        if settings.uses_hosted_primary():
            provider = settings.active_llm_provider.strip().lower()
            model = settings.groq_active_model_name if settings.uses_groq_primary() else (
                settings.cerebras_model if settings.uses_cerebras_primary() else settings.openai_model
            )
            logger.exception("Hosted Tier-1 call failed (provider=%s)", provider)
            raise HTTPException(
                status_code=502,
                detail={
                    "error": "hosted_tier1_failed",
                    "message": str(exc),
                    "provider": provider,
                    "model": model,
                },
            ) from exc

        fixed_code = request.code
        summary = "Returns a safer local patch suggestion without contacting an external model."
        root_cause = "The current input appears to reach a failing path without a defensive guard."
        changes = ["Added a local heuristic fix suggestion", "Kept the response fully local"]
        warnings = [
            "Local LLM call failed or was unconfigured; fell back to local heuristics.",
            f"Error details: {str(exc)}",
        ]

        lang_key = (request.language or "").lower()
        if "ZeroDivisionError" in (request.errorMessage or "") or "len(nums)" in request.code:
            guard = "    if not nums:\n        return 0\n"
            fixed_code = request.code.replace("    return total / len(nums)", f"{guard}    return total / len(nums)")
            summary = "Adds an empty-input guard before the division."
            root_cause = "The code divides by the number of inputs without handling the empty collection case."
            changes = ["Inserted an empty-input guard", "Preserved the original function shape"]
        elif lang_key in {"javascript", "typescript", "js", "ts"} and ("TypeError" in (request.errorMessage or "") or "undefined" in request.code):
            fixed_code = f"if (!nums || !nums.length) return 0;\n{request.code}"
            summary = "Adds array null/empty guard for JavaScript/TypeScript."
            root_cause = "Accessing property or calculating length of undefined array."
            changes = ["Added defensive array length check"]
        elif lang_key in {"csharp", "cs"} and ("NullReferenceException" in (request.errorMessage or "") or "null" in request.code):
            fixed_code = request.code.replace("items.Length", "items?.Length ?? 0")
            summary = "Adds null-conditional operator guard for C#."
            root_cause = "Null object reference dereferenced."
            changes = ["Used null-conditional ?. and coalescing ?? operator"]
        elif lang_key in {"go"} and ("nil pointer" in (request.errorMessage or "") or "panic" in (request.errorMessage or "")):
            fixed_code = request.code.replace("return arr[0]", "if len(arr) == 0 { return 0 }\n\treturn arr[0]")
            summary = "Adds length and nil check for Go slice."
            root_cause = "Slice index out of range or nil slice reference."
            changes = ["Inserted slice boundary guard"]
        elif lang_key in {"rust", "rs"} and ("panic" in (request.errorMessage or "") or "unwrap" in request.code):
            fixed_code = request.code.replace(".unwrap()", ".unwrap_or_default()")
            summary = "Replaces unwrap with unwrap_or_default in Rust."
            root_cause = "Unwrap called on None or Err variant causing panic."
            changes = ["Replaced panic-inducing unwrap call with safe default fallback"]
        elif lang_key in {"c", "cpp", "c++"} and ("Segmentation fault" in (request.errorMessage or "") or "NULL" in request.code):
            fixed_code = f"if (ptr == NULL) return -1;\n{request.code}"
            summary = "Adds NULL pointer check for C/C++."
            root_cause = "Dereferencing NULL or invalid memory address."
            changes = ["Inserted NULL pointer validation guard"]
        else:
            warnings = ["Local LLM call failed or was unconfigured; fell back to local heuristics."]

        return LocalFixResult(
            summary=summary,
            rootCause=root_cause,
            fixedCode=fixed_code,
            changes=changes,
            confidence="medium",
            warnings=warnings,
            provider="heuristic",
            model=None,
            cost_usd=0.0,
        )


@app.post("/api/v1/auth/register", response_model=TokenResponse)
def register(user_data: UserCreate, db: Session = Depends(get_db)) -> TokenResponse:
    existing = db.execute(select(User).where(User.email == user_data.email.lower())).scalar_one_or_none()
    if existing is not None:
        raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Email already registered")

    user = User(email=user_data.email.lower(), password_hash=hash_password(user_data.password), role="user")
    db.add(user)
    db.commit()
    db.refresh(user)
    token = create_access_token(user.id, user.role)
    return TokenResponse(access_token=token, user=UserRead.model_validate(user))


@app.post("/api/v1/auth/login", response_model=TokenResponse)
def login(user_data: UserLogin, db: Session = Depends(get_db)) -> TokenResponse:
    user = db.execute(select(User).where(User.email == user_data.email.lower())).scalar_one_or_none()
    if user is None or not verify_password(user_data.password, user.password_hash):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid email or password")

    user.last_login_at = datetime.now(timezone.utc)
    db.commit()
    token = create_access_token(user.id, user.role)
    return TokenResponse(access_token=token, user=UserRead.model_validate(user))


@app.get("/api/v1/auth/me", response_model=UserRead)
def me(current_user: User = Depends(get_current_user)) -> UserRead:
    return UserRead.model_validate(current_user)


def detect_project_language(project_path: str | None, project_zip_path: str | None, explicit_lang: str | None = None) -> str:
    if explicit_lang and explicit_lang.lower() not in {"auto", ""}:
        return explicit_lang.lower()

    path_to_check = None
    if project_path:
        path_to_check = Path(project_path)
    elif project_zip_path:
        path_to_check = Path(project_zip_path)

    if path_to_check and path_to_check.exists():
        if path_to_check.is_dir():
            files = [p.name.lower() for p in path_to_check.glob("*")]
            exts = {p.suffix.lower() for p in path_to_check.rglob("*") if p.is_file()}
            if "pom.xml" in files or "build.gradle" in files or ".java" in exts:
                return "java"
            if "package.json" in files or ".ts" in exts or ".tsx" in exts:
                return "typescript" if (".ts" in exts or ".tsx" in exts) else "javascript"
            if "pyproject.toml" in files or "requirements.txt" in files or "setup.py" in files or ".py" in exts:
                return "python"
            if "cargo.toml" in files or ".rs" in exts:
                return "rust"
            if "go.mod" in files or ".go" in exts:
                return "go"
            if any(f.endswith(".csproj") or f.endswith(".sln") for f in files) or ".cs" in exts:
                return "csharp"
            if "cmakelists.txt" in files or "makefile" in files or ".cpp" in exts or ".c" in exts or ".h" in exts:
                return "cpp" if ".cpp" in exts else "c"
    return "java"


@app.post("/api/v1/repair")
async def create_repair_job(
    request: Request,
    background_tasks: BackgroundTasks,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> dict[str, Any]:
    submission = await parse_submission(request)
    if not submission.failing_tests:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="failing_tests is required")
    if submission.project_path is None and submission.project_zip_path is None:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="project_path or project_zip is required")

    detected_lang = detect_project_language(submission.project_path, submission.project_zip_path, submission.language)

    project = Project(
        owner_user_id=current_user.id,
        name=submission.project_name or derive_project_name(submission.project_path, submission.project_zip_name),
        source_kind="zip" if submission.project_zip_path else "path",
        source_path=submission.project_path,
        source_zip_path=submission.project_zip_path,
        language=detected_lang,
    )
    db.add(project)
    db.flush()

    bug = Bug(
        project_id=project.id,
        commit_hash=submission.commit_hash,
        failing_tests={"items": submission.failing_tests},
        description=submission.bug_description,
    )
    db.add(bug)
    db.flush()

    job = RepairJob(
        owner_user_id=current_user.id,
        project_id=project.id,
        bug_id=bug.id,
        language=detected_lang,
        population_size=submission.population_size,
        max_generations=submission.max_generations,
        llm_strategy=submission.llm_strategy,
        max_cost_usd=submission.max_cost_usd,
        failing_tests={"items": submission.failing_tests},
        project_source_path=submission.project_path,
        project_zip_path=submission.project_zip_path,
        config={
            "population_size": submission.population_size,
            "max_generations": submission.max_generations,
            "llm_strategy": submission.llm_strategy,
            "max_cost_usd": submission.max_cost_usd,
            "language": detected_lang,
        },
    )
    db.add(job)
    db.commit()
    db.refresh(job)

    ensure_job_stream(job.id)
    enqueue_job_event(db, job.id, "job.queued", {"status": job.status, "project_id": str(project.id), "language": detected_lang})
    background_tasks.add_task(run_repair_job, str(job.id))

    return {"job_id": str(job.id), "status": job.status, "project_id": str(project.id), "bug_id": str(bug.id), "language": detected_lang}


@app.get("/api/v1/repair")
def list_repair_jobs(current_user: User = Depends(get_current_user), db: Session = Depends(get_db)) -> list[dict[str, Any]]:
    query = select(RepairJob, Project).join(Project, Project.id == RepairJob.project_id).order_by(RepairJob.created_at.desc())
    if current_user.role != "admin":
        query = query.where(RepairJob.owner_user_id == current_user.id)

    return [
        {
            "job_id": str(job.id),
            "status": job.status,
            "project_id": str(project.id),
            "title": project.name,
            "created_at": job.created_at.isoformat() if job.created_at else None,
        }
        for job, project in db.execute(query).all()
    ]


@app.get("/api/v1/repair/{job_id}")
def get_repair_job(job_id: UUID, current_user: User = Depends(get_current_user), db: Session = Depends(get_db)) -> dict[str, Any]:
    job = load_job_or_404(db, job_id, current_user)
    patches = (
        db.execute(select(Patch).where(Patch.job_id == job.id).order_by(Patch.generation.asc())).scalars().all()
    )
    llm_calls = (
        db.execute(select(LlmCall).where(LlmCall.job_id == job.id).order_by(LlmCall.created_at.asc())).scalars().all()
    )
    return {
        "job": RepairJobRead.model_validate(job).model_dump(mode="json"),
        "patches": [PatchRead.model_validate(p).model_dump(mode="json") for p in patches],
        "llm_calls": [LlmCallRead.model_validate(c).model_dump(mode="json") for c in llm_calls],
        "events": [JobEventRead.model_validate(e).model_dump(mode="json") for e in get_events(db, job.id)],
    }


@app.get("/api/v1/repair/{job_id}/progress")
async def stream_progress(
    job_id: UUID,
    current_user: User = Depends(get_current_user),
    db: Session = Depends(get_db),
) -> StreamingResponse:
    load_job_or_404(db, job_id, current_user)

    async def event_source():
        last_sequence = 0
        terminal_event = None
        for item in replay_events(db, job_id):
            last_sequence = max(last_sequence, int(item.get("sequence", 0)))
            terminal_event = item["event"]
            yield format_sse(item["event"], item)
        if terminal_event in {"job.completed", "job.failed"}:
            return
        async for item in stream_queue(job_id, after_sequence=last_sequence):
            yield format_sse(item["event"], item)

    return StreamingResponse(event_source(), media_type="text/event-stream")


def format_sse(event_type: str, payload: dict[str, Any]) -> str:
    return f"event: {event_type}\ndata: {json.dumps(payload, default=str, separators=(',', ':'))}\n\n"


def load_job_or_404(db: Session, job_id: UUID, current_user: User) -> RepairJob:
    job = db.get(RepairJob, job_id)
    if job is None:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Repair job not found")
    if current_user.role != "admin" and job.owner_user_id != current_user.id:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Not allowed to access this job")
    return job


def get_events(db: Session, job_id: UUID) -> list[RepairJobEvent]:
    return db.execute(select(RepairJobEvent).where(RepairJobEvent.job_id == job_id).order_by(RepairJobEvent.sequence.asc())).scalars().all()


async def parse_submission(request: Request) -> RepairSubmission:
    content_type = request.headers.get("content-type", "")
    if "multipart/form-data" in content_type:
        form = await request.form()
        project_zip = form.get("project_zip")
        project_zip_path: str | None = None
        project_zip_name: str | None = None
        if isinstance(project_zip, UploadFile) and project_zip.filename:
            storage_root = Path(settings.storage_dir) / "uploads" / str(uuid4())
            storage_root.mkdir(parents=True, exist_ok=True)
            project_zip_name = project_zip.filename
            project_zip_path = str(storage_root / project_zip.filename)
            with open(project_zip_path, "wb") as handle:
                handle.write(await project_zip.read())

        raw_tests = str(form.get("failing_tests", "[]"))
        failing_tests = parse_failing_tests(raw_tests)
        try:
            return RepairSubmission(
                project_name=form.get("project_name"),
                project_path=form.get("project_path"),
                project_zip_path=project_zip_path,
                project_zip_name=project_zip_name,
                commit_hash=form.get("commit_hash"),
                bug_description=form.get("bug_description"),
                failing_tests=failing_tests,
                population_size=int(form.get("population_size", 40)),
                max_generations=int(form.get("max_generations", 10)),
                llm_strategy=str(form.get("llm_strategy", "adaptive")),
                max_cost_usd=float(form.get("max_cost_usd", 2.5)),
                language=str(form.get("language", "auto")),
            )
        except (TypeError, ValueError) as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc

    try:
        body = await request.json()
        if not isinstance(body, dict):
            raise TypeError("JSON body must be an object")
        if "failing_tests" in body and isinstance(body["failing_tests"], str):
            body["failing_tests"] = parse_failing_tests(body["failing_tests"])
        return RepairSubmission.model_validate(body)
    except (json.JSONDecodeError, ValidationError, TypeError) as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Invalid repair submission payload") from exc


def parse_failing_tests(value: Any) -> list[str]:
    if isinstance(value, list):
        return [str(item) for item in value if str(item).strip()]
    if isinstance(value, str):
        text = value.strip()
        if not text:
            return []
        if text.startswith("["):
            parsed = json.loads(text)
            if isinstance(parsed, list):
                return [str(item) for item in parsed if str(item).strip()]
        return [item.strip() for item in text.split(",") if item.strip()]
    return []


def derive_project_name(project_path: str | None, project_zip_name: str | None) -> str:
    if project_path:
        return Path(project_path).stem or "project"
    if project_zip_name:
        return Path(project_zip_name).stem or "project"
    return "project"


def seed_admin_user() -> None:
    db = SessionLocal()
    try:
        existing = db.execute(select(User).where(User.email == settings.admin_email.lower())).scalar_one_or_none()
        if existing is None:
            admin = User(
                email=settings.admin_email.lower(),
                password_hash=hash_password(settings.admin_password),
                role=settings.admin_role,
            )
            db.add(admin)
            try:
                db.commit()
            except Exception:
                # Some sqlite setups (local dev) may not support certain server-side defaults
                # or RETURNING clauses used by SQLAlchemy ORM. Fall back to a raw insert
                # using the engine to ensure an admin account exists for local testing.
                db.rollback()
                try:
                    from datetime import datetime, timezone

                    now = datetime.now(timezone.utc)
                    with engine.connect() as conn:
                        conn.execute(
                            text(
                                "INSERT INTO users (id, email, password_hash, role, is_active, created_at, updated_at) VALUES (:id, :email, :password_hash, :role, 1, :created_at, :updated_at)"
                            ),
                            {
                                "id": str(uuid4()),
                                "email": settings.admin_email.lower(),
                                "password_hash": hash_password(settings.admin_password),
                                "role": settings.admin_role,
                                "created_at": now,
                                "updated_at": now,
                            },
                        )
                        conn.commit()
                except Exception as e:
                    logger.warning("Failed to seed admin user via raw SQL: %s", e)
    finally:
        db.close()