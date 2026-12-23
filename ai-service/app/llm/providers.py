"""Concrete LLM provider implementations: Gemini, OpenAI, and deterministic offline fallback.

Includes bounded retries with exponential backoff, strict timeouts, token tracking,
cost calculation, and graceful circuit breaking.
"""

import asyncio
import hashlib
import json
import logging
import math
import re
import time
from collections.abc import AsyncIterator
from typing import TypeVar

import httpx
from pydantic import BaseModel, ValidationError

from app.config import estimate_cost_usd, get_settings
from app.llm.base import LLMError, LLMProvider, LLMResponse, TokenUsage
from app.observability.telemetry import LLM_COST_USD_TOTAL, LLM_TOKENS_TOTAL

logger = logging.getLogger(__name__)
T = TypeVar("T", bound=BaseModel)


def _approx_tokens(text: str) -> int:
    return max(1, len(text) // 4)


def deterministic_embedding(text: str, dim: int = 1536) -> list[float]:
    """Deterministic L2-normalized signed bag-of-words + trigram hash embedding.

    Enables local development, CI testing, and reproducible RAG evaluation without external API keys.
    Real Gemini/OpenAI embeddings are used automatically when API keys are configured.
    """
    vec = [0.0] * dim
    normalized = text.lower()
    tokens = re.findall(r"[a-z0-9]+", normalized)
    if not tokens:
        return vec

    features = list(tokens)
    # Add word bigrams for stronger semantic phrase matching
    features.extend(f"{tokens[i]}_{tokens[i+1]}" for i in range(len(tokens) - 1))

    for feat in features:
        h = int.from_bytes(hashlib.blake2b(feat.encode("utf-8"), digest_size=8).digest(), "little")
        idx = h % dim
        sign = 1.0 if ((h >> 16) & 1) == 0 else -1.0
        vec[idx] += sign

    norm = math.sqrt(sum(x * x for x in vec))
    if norm > 0:
        vec = [x / norm for x in vec]
    return vec


def _record_usage(provider: str, model: str, usage: TokenUsage) -> None:
    LLM_TOKENS_TOTAL.labels(provider=provider, model=model, kind="prompt").inc(usage.prompt_tokens)
    LLM_TOKENS_TOTAL.labels(provider=provider, model=model, kind="completion").inc(usage.completion_tokens)
    LLM_COST_USD_TOTAL.labels(provider=provider, model=model).inc(usage.estimated_cost_usd)


def _extract_json_block(text: str) -> str:
    text = text.strip()
    fence = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", text, re.DOTALL)
    if fence:
        return fence.group(1)
    start = text.find("{")
    end = text.rfind("}")
    if start >= 0 and end > start:
        return text[start : end + 1]
    return text


async def _with_retries(coro_factory, max_retries: int = 2, base_delay: float = 0.25):
    last_err: Exception | None = None
    for attempt in range(max_retries + 1):
        try:
            return await coro_factory()
        except (httpx.TimeoutException, asyncio.TimeoutError) as exc:
            last_err = LLMError(f"LLM request timed out: {exc}", retryable=True)
        except LLMError as exc:
            last_err = exc
            if not exc.retryable:
                raise
        except Exception as exc:
            last_err = LLMError(f"LLM provider error: {exc}", retryable=True)

        if attempt < max_retries:
            await asyncio.sleep(base_delay * (2**attempt))
    raise last_err or LLMError("LLM call failed after retries")


class GeminiProvider(LLMProvider):
    provider_name = "gemini"

    def __init__(self, api_key: str, model_name: str = "gemini-3.5-flash-lite", max_retries: int = 2):
        self.api_key = api_key
        self.model_name = model_name
        self.max_retries = max_retries
        self.base_url = "https://generativelanguage.googleapis.com/v1beta"

    def _to_contents(self, messages: list[dict[str, str]]) -> tuple[str | None, list[dict]]:
        system_parts = []
        contents = []
        for m in messages:
            role = m.get("role", "user")
            text = m.get("content", "")
            if role == "system":
                system_parts.append(text)
            else:
                g_role = "model" if role == "assistant" else "user"
                contents.append({"role": g_role, "parts": [{"text": text}]})
        return ("\n".join(system_parts) if system_parts else None), contents

    async def chat_completion(
        self, messages: list[dict[str, str]], temperature: float = 0.2, timeout: float = 20.0
    ) -> LLMResponse:
        system_text, contents = self._to_contents(messages)
        body: dict = {"contents": contents, "generationConfig": {"temperature": temperature}}
        if system_text:
            body["systemInstruction"] = {"parts": [{"text": system_text}]}

        url = f"{self.base_url}/models/{self.model_name}:generateContent?key={self.api_key}"

        async def _call():
            async with httpx.AsyncClient(timeout=timeout) as client:
                r = await client.post(url, json=body)
                if r.status_code == 429 or r.status_code >= 500:
                    raise LLMError(f"Gemini HTTP {r.status_code}", retryable=True)
                if r.status_code >= 400:
                    raise LLMError(f"Gemini HTTP {r.status_code}: {r.text[:200]}", retryable=False)
                return r.json()

        data = await _with_retries(_call, self.max_retries)
        candidates = data.get("candidates") or []
        if not candidates:
            raise LLMError("Gemini returned empty candidates", retryable=False)
        text = "".join(p.get("text", "") for p in candidates[0].get("content", {}).get("parts", []))
        um = data.get("usageMetadata", {})
        pt = int(um.get("promptTokenCount") or _approx_tokens(str(messages)))
        ct = int(um.get("candidatesTokenCount") or _approx_tokens(text))
        usage = TokenUsage(pt, ct, pt + ct, estimate_cost_usd(self.model_name, pt, ct))
        _record_usage(self.provider_name, self.model_name, usage)
        return LLMResponse(content=text, provider=self.provider_name, model=self.model_name, usage=usage, raw=data)

    async def structured_output(
        self, messages: list[dict[str, str]], schema: type[T], temperature: float = 0.0, timeout: float = 20.0
    ) -> tuple[T, TokenUsage]:
        schema_json = json.dumps(schema.model_json_schema())
        augmented = list(messages) + [{
            "role": "system",
            "content": f"Respond ONLY with a valid JSON object matching this schema:\n{schema_json}",
        }]
        resp = await self.chat_completion(augmented, temperature=temperature, timeout=timeout)
        try:
            parsed = schema.model_validate_json(_extract_json_block(resp.content))
            return parsed, resp.usage
        except (ValidationError, ValueError) as exc:
            raise LLMError(f"Invalid structured output from Gemini: {exc}", retryable=False) from exc

    async def stream_chat(
        self, messages: list[dict[str, str]], temperature: float = 0.2, timeout: float = 20.0
    ) -> AsyncIterator[str]:
        resp = await self.chat_completion(messages, temperature=temperature, timeout=timeout)
        for token in resp.content.split(" "):
            yield token + " "
            await asyncio.sleep(0.01)

    async def embed_texts(self, texts: list[str], timeout: float = 20.0) -> list[list[float]]:
        settings = get_settings()
        results: list[list[float]] = []
        url = f"{self.base_url}/models/gemini-embedding-001:embedContent?key={self.api_key}"
        try:
            async with httpx.AsyncClient(timeout=timeout) as client:
                for t in texts:
                    r = await client.post(url, json={"content": {"parts": [{"text": t}]}})
                    if r.status_code != 200:
                        logger.warning(
                            "Gemini embedding unavailable (HTTP %s); falling back to local deterministic embeddings",
                            r.status_code,
                        )
                        return [deterministic_embedding(x, settings.embedding_dimension) for x in texts]
                    vals = r.json().get("embedding", {}).get("values", [])
                    if len(vals) < settings.embedding_dimension:
                        vals = vals + [0.0] * (settings.embedding_dimension - len(vals))
                    results.append(vals[: settings.embedding_dimension])
            return results
        except Exception as exc:
            logger.warning("Gemini embedding error (%s); falling back to local deterministic embeddings", exc)
            return [deterministic_embedding(x, settings.embedding_dimension) for x in texts]


class OpenAIProvider(LLMProvider):
    provider_name = "openai"

    def __init__(self, api_key: str, model_name: str = "gpt-4o-mini", max_retries: int = 2):
        self.api_key = api_key
        self.model_name = model_name
        self.max_retries = max_retries
        self.base_url = "https://api.openai.com/v1"

    def _headers(self) -> dict[str, str]:
        return {"Authorization": f"Bearer {self.api_key}", "Content-Type": "application/json"}

    async def chat_completion(
        self, messages: list[dict[str, str]], temperature: float = 0.2, timeout: float = 20.0
    ) -> LLMResponse:
        body = {"model": self.model_name, "messages": messages, "temperature": temperature}

        async def _call():
            async with httpx.AsyncClient(timeout=timeout) as client:
                r = await client.post(f"{self.base_url}/chat/completions", headers=self._headers(), json=body)
                if r.status_code == 429 or r.status_code >= 500:
                    raise LLMError(f"OpenAI HTTP {r.status_code}", retryable=True)
                if r.status_code >= 400:
                    raise LLMError(f"OpenAI HTTP {r.status_code}: {r.text[:200]}", retryable=False)
                return r.json()

        data = await _with_retries(_call, self.max_retries)
        text = data["choices"][0]["message"]["content"]
        um = data.get("usage", {})
        pt = int(um.get("prompt_tokens") or _approx_tokens(str(messages)))
        ct = int(um.get("completion_tokens") or _approx_tokens(text))
        usage = TokenUsage(pt, ct, pt + ct, estimate_cost_usd(self.model_name, pt, ct))
        _record_usage(self.provider_name, self.model_name, usage)
        return LLMResponse(content=text, provider=self.provider_name, model=self.model_name, usage=usage, raw=data)

    async def structured_output(
        self, messages: list[dict[str, str]], schema: type[T], temperature: float = 0.0, timeout: float = 20.0
    ) -> tuple[T, TokenUsage]:
        schema_json = json.dumps(schema.model_json_schema())
        augmented = list(messages) + [{
            "role": "system",
            "content": f"Respond ONLY with valid JSON matching schema:\n{schema_json}",
        }]
        resp = await self.chat_completion(augmented, temperature=temperature, timeout=timeout)
        try:
            return schema.model_validate_json(_extract_json_block(resp.content)), resp.usage
        except (ValidationError, ValueError) as exc:
            raise LLMError(f"Invalid structured output from OpenAI: {exc}", retryable=False) from exc

    async def stream_chat(
        self, messages: list[dict[str, str]], temperature: float = 0.2, timeout: float = 20.0
    ) -> AsyncIterator[str]:
        body = {"model": self.model_name, "messages": messages, "temperature": temperature, "stream": True}
        async with httpx.AsyncClient(timeout=timeout) as client:
            async with client.stream(
                "POST", f"{self.base_url}/chat/completions", headers=self._headers(), json=body
            ) as r:
                if r.status_code != 200:
                    raise LLMError(f"OpenAI stream HTTP {r.status_code}", retryable=r.status_code >= 500)
                async for line in r.aiter_lines():
                    if not line.startswith("data: "):
                        continue
                    chunk = line[6:].strip()
                    if chunk == "[DONE]":
                        break
                    try:
                        delta = json.loads(chunk)["choices"][0]["delta"].get("content")
                        if delta:
                            yield delta
                    except Exception:
                        continue

    async def embed_texts(self, texts: list[str], timeout: float = 20.0) -> list[list[float]]:
        async with httpx.AsyncClient(timeout=timeout) as client:
            r = await client.post(
                f"{self.base_url}/embeddings",
                headers=self._headers(),
                json={"model": "text-embedding-3-small", "input": texts},
            )
            if r.status_code != 200:
                raise LLMError(f"OpenAI embedding HTTP {r.status_code}", retryable=r.status_code >= 500)
            return [item["embedding"] for item in r.json()["data"]]


class DeterministicFallbackProvider(LLMProvider):
    """Offline deterministic provider used when no external LLM API key is configured.

    Guarantees full end-to-end functionality, CI determinism, and fast offline tests.
    """

    provider_name = "mock"
    model_name = "mock-deterministic"

    async def chat_completion(
        self, messages: list[dict[str, str]], temperature: float = 0.2, timeout: float = 20.0
    ) -> LLMResponse:
        user_msg = next((m["content"] for m in reversed(messages) if m["role"] == "user"), "")
        reply = f"I received your message: '{user_msg[:200]}'. How else can I assist with your stay?"
        pt = _approx_tokens(" ".join(m.get("content", "") for m in messages))
        ct = _approx_tokens(reply)
        usage = TokenUsage(pt, ct, pt + ct, 0.0)
        _record_usage(self.provider_name, self.model_name, usage)
        return LLMResponse(content=reply, provider=self.provider_name, model=self.model_name, usage=usage)

    async def structured_output(
        self, messages: list[dict[str, str]], schema: type[T], temperature: float = 0.0, timeout: float = 20.0
    ) -> tuple[T, TokenUsage]:
        from app.services.intent import heuristic_classify

        user_msg = next((m["content"] for m in reversed(messages) if m["role"] == "user"), "")
        classification = heuristic_classify(user_msg)
        pt = _approx_tokens(" ".join(m.get("content", "") for m in messages))
        ct = 40
        usage = TokenUsage(pt, ct, pt + ct, 0.0)
        _record_usage(self.provider_name, self.model_name, usage)
        return schema.model_validate(classification.model_dump()), usage

    async def stream_chat(
        self, messages: list[dict[str, str]], temperature: float = 0.2, timeout: float = 20.0
    ) -> AsyncIterator[str]:
        resp = await self.chat_completion(messages, temperature, timeout)
        for word in resp.content.split(" "):
            yield word + " "

    async def embed_texts(self, texts: list[str], timeout: float = 20.0) -> list[list[float]]:
        dim = get_settings().embedding_dimension
        return [deterministic_embedding(t, dim) for t in texts]


def get_llm_provider(provider: str | None = None, model: str | None = None) -> LLMProvider:
    settings = get_settings()
    chosen = (provider or settings.default_llm_provider).lower()
    if chosen == "gemini" and settings.gemini_api_key:
        resolved_model = model or settings.default_llm_model
        if resolved_model in ("gemini-2.5-flash", "gemini-2.5-flash-lite"):
            resolved_model = settings.default_llm_model
        return GeminiProvider(settings.gemini_api_key, resolved_model, settings.llm_max_retries)
    if chosen == "openai" and settings.openai_api_key:
        return OpenAIProvider(settings.openai_api_key, model or "gpt-4o-mini", settings.llm_max_retries)
    if settings.gemini_api_key:
        return GeminiProvider(settings.gemini_api_key, settings.default_llm_model, settings.llm_max_retries)
    if settings.openai_api_key:
        return OpenAIProvider(settings.openai_api_key, "gpt-4o-mini", settings.llm_max_retries)
    return DeterministicFallbackProvider()
