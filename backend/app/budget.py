from __future__ import annotations

import threading
from dataclasses import dataclass, field


class BudgetExceeded(Exception):
    """Raised when a job would exceed its max_cost_usd LLM budget."""

    def __init__(self, job_id: str, spent: float, max_cost: float):
        self.job_id = job_id
        self.spent = spent
        self.max_cost = max_cost
        super().__init__(
            f"LLM budget exhausted for job {job_id}: spent=${spent:.4f} max=${max_cost:.4f}"
        )


class RateLimitExceeded(Exception):
    """Raised when hosted Tier-1 API rate limits persist after retries."""

    def __init__(self, job_id: str | None, provider: str, message: str):
        self.job_id = job_id
        self.provider = provider
        self.message = message
        super().__init__(message)


@dataclass
class _JobSpend:
    spent_usd: float = 0.0
    calls: int = 0


@dataclass
class JobBudgetLedger:
    """In-process per-job LLM spend tracker. Halts further paid calls once max is hit."""

    _lock: threading.Lock = field(default_factory=threading.Lock)
    _jobs: dict[str, _JobSpend] = field(default_factory=dict)

    def spent(self, job_id: str) -> float:
        with self._lock:
            return self._jobs.get(job_id, _JobSpend()).spent_usd

    def ensure_within_budget(self, job_id: str | None, max_cost_usd: float | None) -> None:
        if not job_id or max_cost_usd is None:
            return
        with self._lock:
            current = self._jobs.get(job_id, _JobSpend()).spent_usd
            if current >= max_cost_usd:
                raise BudgetExceeded(job_id, current, max_cost_usd)

    def charge(self, job_id: str | None, amount_usd: float, max_cost_usd: float | None) -> float:
        """Record spend. Raises BudgetExceeded if already at/over cap before charging."""
        if not job_id:
            return 0.0
        amount = max(0.0, float(amount_usd))
        with self._lock:
            entry = self._jobs.setdefault(job_id, _JobSpend())
            if max_cost_usd is not None and entry.spent_usd >= max_cost_usd:
                raise BudgetExceeded(job_id, entry.spent_usd, max_cost_usd)
            entry.spent_usd += amount
            entry.calls += 1
            return entry.spent_usd

    def reset(self, job_id: str) -> None:
        with self._lock:
            self._jobs.pop(job_id, None)


# Process-wide ledger shared by /api/v1/fix calls for a repair job.
job_budgets = JobBudgetLedger()
