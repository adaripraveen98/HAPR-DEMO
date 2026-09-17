from __future__ import annotations

import os
from collections.abc import Generator

import pytest
from fastapi.testclient import TestClient
from sqlalchemy import create_engine, text
from sqlalchemy.orm import Session, sessionmaker

test_db_file = os.path.join(os.path.dirname(__file__), "test_hapr.db")

os.environ["HAPR_ENV"] = "dev"
os.environ["JWT_SECRET"] = "a-very-strong-secret-key-for-hapr-testing-32chars!"
os.environ["ALLOW_INSECURE_JWT"] = "true"
os.environ["ACTIVE_LLM_PROVIDER"] = "ollama"
os.environ["ENGINE_MODE"] = "stub"
os.environ["ALLOW_ENGINE_STUB_FALLBACK"] = "true"
os.environ["JWT_ISSUER"] = "hapr"
os.environ["ADMIN_EMAIL"] = "admin@test.hapr"
os.environ["ADMIN_PASSWORD"] = "admin1234"

import socket

def _is_postgres_up() -> bool:
    try:
        s = socket.create_connection(("127.0.0.1", 5432), timeout=0.5)
        s.close()
        return True
    except Exception:
        return False

if _is_postgres_up():
    os.environ["DATABASE_URL"] = "postgresql+psycopg://hapr:hapr@127.0.0.1:5432/hapr"
else:
    os.environ["DATABASE_URL"] = f"sqlite:///{test_db_file}"

from app.config import get_settings  # noqa: E402

get_settings.cache_clear()
st = get_settings()
st.hapr_env = "dev"
st.jwt_secret = "test-secret-not-for-prod-use-32chars!!"
st.allow_insecure_jwt = True
st.active_llm_provider = "ollama"

import app.db as db_module  # noqa: E402
from app.db import Base, get_db  # noqa: E402
from app.main import app  # noqa: E402
from app import config as config_module  # noqa: E402

config_module.settings = st
db_module.settings = st


@pytest.fixture(scope="session", autouse=True)
def engine():
    url = os.environ["DATABASE_URL"]
    eng = create_engine(url, connect_args={"check_same_thread": False} if "sqlite" in url else {}, pool_pre_ping=True)
    Base.metadata.drop_all(bind=eng)
    Base.metadata.create_all(bind=eng)
    db_module.engine = eng
    db_module.SessionLocal = sessionmaker(bind=eng, autoflush=False, autocommit=False)
    yield eng
    Base.metadata.drop_all(bind=eng)
    eng.dispose()
    if os.path.exists(test_db_file):
        try:
            os.remove(test_db_file)
        except Exception:
            pass



@pytest.fixture()
def db(engine) -> Generator[Session, None, None]:
    SessionLocal = sessionmaker(bind=engine, autoflush=False, autocommit=False)
    session = SessionLocal()
    try:
        yield session
    finally:
        session.rollback()
        session.close()


@pytest.fixture()
def client(engine, db: Session) -> Generator[TestClient, None, None]:
    SessionLocal = sessionmaker(bind=engine, autoflush=False, autocommit=False)

    def override_get_db():
        session = SessionLocal()
        try:
            yield session
        finally:
            session.close()

    app.dependency_overrides[get_db] = override_get_db
    with TestClient(app) as test_client:
        yield test_client
    app.dependency_overrides.clear()
