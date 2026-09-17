# Tier 1 temporarily running on Groq (hosted) due to the Cerebras account issue and pending
# cloud GPU quota; local fine-tuned model integration is complete and will resume as the default
# once available (set ACTIVE_LLM_PROVIDER=ollama).
from functools import lru_cache

from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    app_name: str = "HAPR Orchestration API"
    api_prefix: str = "/api/v1"
    database_url: str = "postgresql+psycopg://hapr:hapr@postgres:5432/hapr"
    hapr_env: str = "dev"
    jwt_secret: str = "change-me-in-compose"
    jwt_algorithm: str = "HS256"
    jwt_issuer: str = "hapr"
    access_token_minutes: int = 60
    allow_insecure_jwt: bool = False
    storage_dir: str = "/app/storage"

    engine_mode: str = "java"
    engine_base_url: str = "http://engine:8081"
    engine_timeout_seconds: int = 3600
    allow_engine_stub_fallback: bool = False
    hapr_cli_jar: str = "/opt/hapr/hapr-cli.jar"
    java_bin: str = "java"
    hapr_mvn: str | None = None
    engine_sandbox: str = "LOCAL"
    fix_api_base_for_engine: str = "http://api:8080"
    localization_mode: str = "gzoltar"

    # Tier-1 LLM: "groq" | "cerebras" | "openai" | "ollama"
    active_llm_provider: str = "groq"
    ollama_base_url: str = "http://ollama:11434"
    ollama_model: str = "hapr-repair-model"

    # Groq — OpenAI-compatible hosted Tier 1, with a fast toggle between standard and reasoning models.
    groq_api_key: str | None = None
    groq_base_url: str = "https://api.groq.com/openai/v1"
    groq_model: str = "llama-3.3-70b-versatile"
    groq_reasoning_model: str = "deepseek-r1-distill-llama-70b"
    groq_active_model: str = "standard"
    groq_max_retries: int = 4
    groq_standard_max_tokens: int = 2048
    groq_reasoning_max_tokens: int = 4096

    # Cerebras — OpenAI-compatible hosted Tier 1 (legacy fallback while GPU quota pending)
    cerebras_api_key: str | None = None
    cerebras_base_url: str = "https://api.cerebras.ai/v1"
    cerebras_model: str = "gemma-4-31b"
    cerebras_max_retries: int = 4
    # Virtual USD per call so max_cost_usd still caps job length on free tier (no $ billing).
    cerebras_virtual_cost_per_call: float = 0.05

    # OpenAI — optional alternate hosted provider (same SDK / response shape)
    enable_openai_fallback: bool = False
    openai_api_key: str | None = None
    openai_base_url: str = "https://api.openai.com/v1"
    openai_model: str = "gpt-4o-mini"

    default_max_cost_usd: float = 2.5
    admin_email: str = "admin@local.hapr"
    admin_password: str = "admin1234"
    admin_role: str = "admin"

    def _provider(self) -> str:
        return self.active_llm_provider.strip().lower()

    @property
    def groq_active_model_name(self) -> str:
        return (
            self.groq_reasoning_model
            if self.groq_active_model.strip().lower() == "reasoning"
            else self.groq_model
        )

    def uses_groq_primary(self) -> bool:
        return self._provider() == "groq"

    def uses_cerebras_primary(self) -> bool:
        return self._provider() == "cerebras"

    def uses_openai_primary(self) -> bool:
        return self._provider() == "openai"

    def uses_ollama_primary(self) -> bool:
        return self._provider() == "ollama"

    def uses_hosted_primary(self) -> bool:
        """Hosted API Tier 1 (Groq, Cerebras, or OpenAI) — never silent heuristic fallback."""
        return self.uses_groq_primary() or self.uses_cerebras_primary() or self.uses_openai_primary()


@lru_cache(maxsize=1)
def get_settings() -> Settings:
    return Settings()


settings = get_settings()
