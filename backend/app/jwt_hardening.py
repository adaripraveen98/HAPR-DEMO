"""JWT hardening helpers and settings validation."""

from __future__ import annotations

import logging
import secrets

from .config import Settings, get_settings

logger = logging.getLogger(__name__)

_WEAK_EXACT = {
    "change-me",
    "change-me-in-compose",
    "change-me-in-production",
    "change-me-in-production-local-dev-only",
    "local-dev-only",
    "secret",
    "jwt-secret",
    "password",
    "admin1234",
}


def is_weak_jwt_secret(secret: str) -> bool:
    s = (secret or "").strip()
    if len(s) < 32:
        return True
    lowered = s.lower()
    if lowered in _WEAK_EXACT:
        return True
    if any(w in lowered for w in ("change-me", "local-dev-only", "not-for-prod")):
        return True
    return False


def validate_jwt_settings(settings: Settings | None = None) -> None:
    """Fail closed in production; require explicit opt-in for weak local secrets."""
    settings = settings or get_settings()
    secret = settings.jwt_secret or ""
    env = (settings.hapr_env or "dev").strip().lower()
    weak = is_weak_jwt_secret(secret)
    algo = (settings.jwt_algorithm or "").upper()

    if algo not in {"HS256", "HS384", "HS512"}:
        raise RuntimeError(
            f"Unsupported JWT_ALGORITHM={settings.jwt_algorithm!r}; use HS256/384/512"
        )

    if env in {"prod", "production"}:
        if weak:
            raise RuntimeError(
                "JWT_SECRET is missing, too short (<32), or a known weak default. "
                "Set a strong secret before running with HAPR_ENV=prod."
            )
        if settings.allow_insecure_jwt:
            raise RuntimeError("ALLOW_INSECURE_JWT cannot be true when HAPR_ENV=prod")
        return

    if weak and not settings.allow_insecure_jwt:
        raise RuntimeError(
            "JWT_SECRET looks insecure. Set a >=32-char random secret, or set "
            "ALLOW_INSECURE_JWT=true for local development only. "
            f"Example: {suggest_jwt_secret()}"
        )
    if weak:
        logger.warning(
            "Using an insecure JWT_SECRET (ALLOW_INSECURE_JWT=true). Local/dev only."
        )


def suggest_jwt_secret() -> str:
    return secrets.token_urlsafe(48)
