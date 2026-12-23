"""LLM provider abstraction allowing seamless switching between Gemini, OpenAI, and offline fallback."""

from abc import ABC, abstractmethod
from collections.abc import AsyncIterator
from dataclasses import dataclass, field
from typing import Any, TypeVar
from pydantic import BaseModel

T = TypeVar("T", bound=BaseModel)


@dataclass
class TokenUsage:
    prompt_tokens: int = 0
    completion_tokens: int = 0
    total_tokens: int = 0
    estimated_cost_usd: float = 0.0


@dataclass
class LLMResponse:
    content: str
    provider: str
    model: str
    usage: TokenUsage = field(default_factory=TokenUsage)
    raw: Any = None


class LLMError(Exception):
    def __init__(self, message: str, retryable: bool = False):
        super().__init__(message)
        self.retryable = retryable


class LLMProvider(ABC):
    """Unified interface for chat completion, structured outputs, streaming, and embeddings."""

    provider_name: str
    model_name: str

    @abstractmethod
    async def chat_completion(
        self,
        messages: list[dict[str, str]],
        temperature: float = 0.2,
        timeout: float = 20.0,
    ) -> LLMResponse:
        ...

    @abstractmethod
    async def structured_output(
        self,
        messages: list[dict[str, str]],
        schema: type[T],
        temperature: float = 0.0,
        timeout: float = 20.0,
    ) -> tuple[T, TokenUsage]:
        ...

    @abstractmethod
    async def stream_chat(
        self,
        messages: list[dict[str, str]],
        temperature: float = 0.2,
        timeout: float = 20.0,
    ) -> AsyncIterator[str]:
        ...

    @abstractmethod
    async def embed_texts(self, texts: list[str], timeout: float = 20.0) -> list[list[float]]:
        ...
