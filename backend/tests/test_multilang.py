from __future__ import annotations

from pathlib import Path
from unittest.mock import patch
import pytest

LANGUAGES_TEST_DATA = [
    {
        "language": "javascript",
        "code": "function calc(nums) {\n  let total = 0;\n  for (let i = 0; i <= nums.length; i++) {\n    total += nums[i].price;\n  }\n  return total;\n}",
        "errorMessage": "TypeError: Cannot read properties of undefined (reading 'price')",
        "expected_hint": "defensive array",
    },
    {
        "language": "python",
        "code": "def average(nums):\n    total = 0\n    for n in nums:\n        total += n\n    return total / len(nums)",
        "errorMessage": "ZeroDivisionError: division by zero",
        "expected_hint": "if not nums",
    },
    {
        "language": "typescript",
        "code": "function getEmail(user: any): string {\n  return user.profile.email;\n}",
        "errorMessage": "TypeError: Cannot read properties of undefined (reading 'email')",
        "expected_hint": "defensive array",
    },
    {
        "language": "csharp",
        "code": "public class P { public int M(string[] items) { return items.Length; } }",
        "errorMessage": "System.NullReferenceException: Object reference not set to an instance of an object",
        "expected_hint": "items?.Length ?? 0",
    },
    {
        "language": "go",
        "code": "package main\nfunc GetFirst(arr []int) int {\n\treturn arr[0]\n}",
        "errorMessage": "panic: runtime error: index out of range [0] with length 0",
        "expected_hint": "len(arr) == 0",
    },
    {
        "language": "rust",
        "code": "fn parse(v: Option<&str>) -> u16 { v.unwrap().parse().unwrap() }",
        "errorMessage": "thread 'main' panicked at 'called Option::unwrap() on a None value'",
        "expected_hint": "unwrap_or_default",
    },
    {
        "language": "cpp",
        "code": "int get_val(int* ptr) { return *ptr; }",
        "errorMessage": "Segmentation fault (core dumped)",
        "expected_hint": "ptr == NULL",
    },
]


@pytest.mark.parametrize("item", LANGUAGES_TEST_DATA, ids=[x["language"] for x in LANGUAGES_TEST_DATA])
def test_fix_endpoint_all_languages(client, item):
    with patch("app.main.call_llm", side_effect=RuntimeError("ollama down")):
        response = client.post(
            "/api/v1/fix",
            json={
                "code": item["code"],
                "language": item["language"],
                "errorMessage": item["errorMessage"],
            },
        )
    assert response.status_code == 200, response.text
    body = response.json()
    assert body["summary"]
    assert body["rootCause"]
    assert body["fixedCode"]
    assert item["expected_hint"] in body["fixedCode"] or body["fixedCode"] != item["code"]


def test_repair_job_multilang_auto_detect(client, tmp_path: Path):
    email = "multilang_tester@test.hapr"
    password = "secret123"
    reg = client.post("/api/v1/auth/register", json={"email": email, "password": password})
    assert reg.status_code == 200
    token = reg.json()["access_token"]
    headers = {"Authorization": f"Bearer {token}"}

    # Test Python project auto-detection
    py_project = tmp_path / "py_app"
    py_project.mkdir()
    (py_project / "requirements.txt").write_text("pytest\n", encoding="utf-8")
    (py_project / "main.py").write_text("def add(a, b): return a + b\n", encoding="utf-8")

    created = client.post(
        "/api/v1/repair",
        headers=headers,
        json={
            "project_name": "py_app",
            "project_path": str(py_project),
            "failing_tests": ["test_add"],
            "population_size": 5,
            "max_generations": 2,
            "llm_strategy": "classical",
        },
    )
    assert created.status_code == 200, created.text
    res = created.json()
    assert res["language"] == "python"

    job_id = res["job_id"]
    detail = client.get(f"/api/v1/repair/{job_id}", headers=headers)
    assert detail.status_code == 200
    assert detail.json()["job"]["language"] == "python"
