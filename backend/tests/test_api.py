from __future__ import annotations

from pathlib import Path
from unittest.mock import patch


def test_register_login_me(client):
    email = "user1@test.hapr"
    password = "secret123"
    reg = client.post("/api/v1/auth/register", json={"email": email, "password": password})
    assert reg.status_code == 200, reg.text
    token = reg.json()["access_token"]
    assert token

    login = client.post("/api/v1/auth/login", json={"email": email, "password": password})
    assert login.status_code == 200
    assert login.json()["user"]["email"] == email

    me = client.get("/api/v1/auth/me", headers={"Authorization": f"Bearer {token}"})
    assert me.status_code == 200
    assert me.json()["email"] == email


def test_fix_endpoint_heuristic_fallback(client):
    with patch("app.main.call_llm", side_effect=RuntimeError("ollama down")):
        response = client.post(
            "/api/v1/fix",
            json={
                "code": "def average(nums):\n    total = 0\n    for n in nums:\n        total += n\n    return total / len(nums)\n",
                "language": "python",
                "errorMessage": "ZeroDivisionError: division by zero",
            },
        )
    assert response.status_code == 200, response.text
    body = response.json()
    assert "if not nums" in body["fixedCode"]
    assert body["confidence"] in {"low", "medium", "high"}


def test_repair_job_stub_engine(client, tmp_path: Path):
    email = "repairer@test.hapr"
    password = "secret123"
    reg = client.post("/api/v1/auth/register", json={"email": email, "password": password})
    assert reg.status_code == 200
    token = reg.json()["access_token"]
    headers = {"Authorization": f"Bearer {token}"}

    project = tmp_path / "toy"
    project.mkdir()
    (project / "pom.xml").write_text("<project></project>", encoding="utf-8")

    created = client.post(
        "/api/v1/repair",
        headers=headers,
        json={
            "project_name": "toy",
            "project_path": str(project),
            "failing_tests": ["com.example.FooTest#bar"],
            "population_size": 5,
            "max_generations": 2,
            "llm_strategy": "classical",
        },
    )
    assert created.status_code == 200, created.text
    job_id = created.json()["job_id"]

    detail = client.get(f"/api/v1/repair/{job_id}", headers=headers)
    assert detail.status_code == 200
    assert detail.json()["job"]["status"] in {
        "queued",
        "running",
        "completed",
        "needs_review",
        "failed",
    }
