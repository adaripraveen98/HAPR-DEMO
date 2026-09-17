from app.jwt_hardening import is_weak_jwt_secret, suggest_jwt_secret, validate_jwt_settings
from app import config as config_module


def test_weak_secret_detection():
    assert is_weak_jwt_secret("short")
    assert is_weak_jwt_secret("change-me-in-compose")
    assert is_weak_jwt_secret("local-dev-only")
    assert not is_weak_jwt_secret(suggest_jwt_secret())


def test_validate_allows_insecure_in_dev(monkeypatch):
    monkeypatch.setenv("HAPR_ENV", "dev")
    monkeypatch.setenv("JWT_SECRET", "local-dev-only")
    monkeypatch.setenv("ALLOW_INSECURE_JWT", "true")
    config_module.get_settings.cache_clear()
    config_module.settings = config_module.get_settings()
    validate_jwt_settings()


def test_validate_blocks_prod_weak(monkeypatch):
    monkeypatch.setenv("HAPR_ENV", "prod")
    monkeypatch.setenv("JWT_SECRET", "local-dev-only")
    monkeypatch.setenv("ALLOW_INSECURE_JWT", "false")
    config_module.get_settings.cache_clear()
    config_module.settings = config_module.get_settings()
    try:
        validate_jwt_settings()
        assert False, "expected RuntimeError"
    except RuntimeError as exc:
        assert "JWT_SECRET" in str(exc)
