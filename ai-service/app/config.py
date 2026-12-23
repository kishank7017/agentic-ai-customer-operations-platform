"""Application configuration loaded from environment variables."""

from functools import lru_cache
from pathlib import Path
from pydantic import AliasChoices, Field
from pydantic_settings import BaseSettings, SettingsConfigDict

_ROOT_ENV = Path(__file__).resolve().parents[2] / ".env"
_SERVICE_ENV = Path(__file__).resolve().parents[1] / ".env"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=(str(_ROOT_ENV), str(_SERVICE_ENV), ".env"),
        env_file_encoding="utf-8",
        extra="ignore",
    )

    app_name: str = "agentic-ops-ai-service"
    environment: str = "dev"
    port: int = 8000
    log_level: str = "INFO"

    # Internal service-to-service auth
    internal_service_secret: str = "dev-internal-hmac-secret-change-in-production-32ch"
    internal_auth_enabled: bool = True
    allowed_skew_seconds: int = 300
    backend_base_url: str = "http://localhost:8080"
    backend_timeout_seconds: float = 8.0
    backend_max_retries: int = 2

    # Database & Redis
    database_url: str = "postgresql://postgres@localhost:5432/postgres"
    redis_url: str = "redis://localhost:6379/0"
    redis_enabled: bool = True

    # LLM providers (optional — falls back to deterministic offline provider when unset)
    default_llm_provider: str = Field(
        default="gemini",
        validation_alias=AliasChoices("DEFAULT_LLM_PROVIDER", "LLM_PROVIDER"),
    )
    default_llm_model: str = Field(
        default="gemini-3.5-flash-lite",
        validation_alias=AliasChoices("DEFAULT_LLM_MODEL", "GEMINI_MODEL"),
    )
    gemini_api_key: str = ""
    openai_api_key: str = ""
    llm_timeout_seconds: float = 20.0
    llm_max_retries: int = 2
    max_context_tokens: int = 3500
    summarize_after_messages: int = 10

    # RAG settings
    embedding_dimension: int = 1536
    rag_top_k: int = 5
    rag_min_score: float = 0.08
    rag_hybrid_alpha: float = 0.6  # weight for vector vs lexical score


# USD per 1M tokens (approximate list prices for cost tracking/comparison)
MODEL_PRICING_PER_1M: dict[str, tuple[float, float]] = {
    "gemini-3.5-flash-lite": (0.10, 0.40),
    "gemini-2.5-flash": (0.15, 0.60),
    "gemini-2.5-pro": (1.25, 10.00),
    "gpt-4o-mini": (0.15, 0.60),
    "gpt-4o": (2.50, 10.00),
    "mock-deterministic": (0.0, 0.0),
}


def estimate_cost_usd(model: str, prompt_tokens: int, completion_tokens: int) -> float:
    in_price, out_price = MODEL_PRICING_PER_1M.get(model, (0.20, 0.80))
    return round((prompt_tokens * in_price + completion_tokens * out_price) / 1_000_000.0, 8)


@lru_cache
def get_settings() -> Settings:
    return Settings()
