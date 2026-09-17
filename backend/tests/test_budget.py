from __future__ import annotations

import pytest

from app.budget import BudgetExceeded, JobBudgetLedger
from app.config import Settings
from app.llm import estimate_openai_cost_usd, strip_reasoning


def test_estimate_openai_cost_positive():
    cost = estimate_openai_cost_usd(1000, 500)
    assert cost > 0
    assert cost < 0.01  # gpt-4o-mini is cheap at this scale


def test_cerebras_virtual_cost_default():
    s = Settings(cerebras_virtual_cost_per_call=0.05)
    assert s.cerebras_virtual_cost_per_call == 0.05


def test_groq_config_and_reasoning_strip():
    s = Settings(
        active_llm_provider="groq",
        groq_active_model="reasoning",
        groq_model="llama-3.3-70b-versatile",
        groq_reasoning_model="deepseek-r1-distill-llama-70b",
    )
    assert s.uses_groq_primary() is True
    assert s.groq_model == "llama-3.3-70b-versatile"
    assert s.groq_reasoning_model == "deepseek-r1-distill-llama-70b"
    assert s.groq_active_model == "reasoning"
    assert s.groq_active_model_name == "deepseek-r1-distill-llama-70b"

    raw = "<think>reasoning</think>{\"ok\": true}"
    assert strip_reasoning(raw) == '{"ok": true}'


def test_budget_halts_before_next_call():
    ledger = JobBudgetLedger()
    job = "job-demo"
    ledger.charge(job, 2.4, max_cost_usd=None)
    # Still under 2.5 — allowed to start another call
    ledger.ensure_within_budget(job, 2.5)
    ledger.charge(job, 0.2, max_cost_usd=None)
    # Now spent=2.6 >= 2.5 — next ensure must raise (hard halt)
    with pytest.raises(BudgetExceeded) as ei:
        ledger.ensure_within_budget(job, 2.5)
    assert ei.value.spent >= 2.5
    assert ei.value.max_cost == 2.5
