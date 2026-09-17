from __future__ import annotations

from datetime import datetime
from typing import Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field


class UserCreate(BaseModel):
    email: str
    password: str


class UserLogin(BaseModel):
    email: str
    password: str


class UserRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: UUID
    email: str
    role: str
    is_active: bool
    created_at: datetime
    updated_at: datetime


class TokenResponse(BaseModel):
    access_token: str
    token_type: Literal["bearer"] = "bearer"
    user: UserRead


class RepairConfig(BaseModel):
    population_size: int = 40
    max_generations: int = 10
    llm_strategy: str = "adaptive"
    max_cost_usd: float = 2.5
    plateau_generations: int = 3


class RepairSubmission(BaseModel):
    project_name: str | None = None
    project_path: str | None = None
    project_zip_path: str | None = None
    project_zip_name: str | None = None
    commit_hash: str | None = None
    bug_description: str | None = None
    failing_tests: list[str] = Field(default_factory=list)
    population_size: int = 40
    max_generations: int = 10
    llm_strategy: str = "adaptive"
    max_cost_usd: float = 2.5
    language: str = "auto"


class LocalFixRequest(BaseModel):
    code: str
    language: str
    errorMessage: str | None = None
    intent: str | None = None


class LocalFixResult(BaseModel):
    summary: str
    rootCause: str
    fixedCode: str
    changes: list[str]
    confidence: str
    warnings: list[str]
    # Provenance — used to verify OpenAI vs Ollama vs heuristic (not silent fallback).
    provider: str | None = None
    model: str | None = None
    cost_usd: float = 0.0
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0


class RepairJobRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: UUID
    status: str
    language: str | None = "auto"
    current_generation: int
    population_size: int
    max_generations: int
    llm_strategy: str
    max_cost_usd: float
    best_fitness: float | None
    cost_usd: float
    total_tokens: int
    tier: str | None
    result_diff: str | None
    result_summary: str | None
    error_message: str | None
    created_at: datetime
    started_at: datetime | None
    completed_at: datetime | None


class PatchRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: UUID
    job_id: UUID
    generation: int
    rank: int
    fitness: float
    diff: str
    plausible: bool
    needs_review: bool
    operators_used: dict
    cost_usd: float
    tier: str
    summary: str | None
    created_at: datetime


class LlmCallRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: UUID
    job_id: UUID
    patch_id: UUID | None
    tier: str
    provider: str
    model: str
    prompt_tokens: int
    completion_tokens: int
    total_tokens: int
    latency_ms: int
    cost_usd: float
    created_at: datetime


class JobEventRead(BaseModel):
    model_config = ConfigDict(from_attributes=True)

    id: UUID
    job_id: UUID
    sequence: int
    event_type: str
    generation: int | None
    payload: dict
    created_at: datetime


class EngineGeneration(BaseModel):
    generation: int
    fitness: float
    operator: str
    tier: str
    cost_usd: float
    diff: str
    summary: str
    plausible: bool = True
    needs_review: bool = False
    llm_provider: str = "ollama"
    llm_model: str = "hapr-repair-model"
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0
    latency_ms: int = 0


class EngineRunRequest(BaseModel):
    job_id: UUID
    project_name: str
    project_path: str | None = None
    project_zip_path: str | None = None
    failing_tests: list[str] = Field(default_factory=list)
    config: RepairConfig
    bug_description: str | None = None
    language: str = "auto"


class EngineRunResponse(BaseModel):
    job_id: UUID
    generations: list[EngineGeneration]
    final_diff: str
    final_summary: str
    total_cost_usd: float
    total_tokens: int
    plausible: bool
    needs_review: bool