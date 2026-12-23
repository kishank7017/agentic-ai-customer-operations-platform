"""Prometheus metrics and structured execution telemetry."""

from prometheus_client import Counter, Histogram, generate_latest, CONTENT_TYPE_LATEST

AGENT_REQUESTS_TOTAL = Counter(
    "agent_requests_total",
    "Total agent chat requests",
    ["intent", "status", "provider"],
)
AGENT_LATENCY_SECONDS = Histogram(
    "agent_latency_seconds",
    "End-to-end agent execution latency in seconds",
    ["intent"],
    buckets=(0.05, 0.1, 0.25, 0.5, 1.0, 2.5, 5.0, 10.0, 30.0),
)
TOOL_CALLS_TOTAL = Counter(
    "agent_tool_calls_total",
    "Total tool invocations by name and result",
    ["tool_name", "status"],
)
LLM_TOKENS_TOTAL = Counter(
    "llm_tokens_total",
    "Cumulative LLM tokens consumed",
    ["provider", "model", "kind"],
)
LLM_COST_USD_TOTAL = Counter(
    "llm_cost_usd_total",
    "Estimated cumulative LLM cost in USD",
    ["provider", "model"],
)
RAG_SEARCHES_TOTAL = Counter(
    "rag_searches_total",
    "Total RAG knowledge searches",
    ["mode"],
)


def metrics_payload() -> tuple[bytes, str]:
    return generate_latest(), CONTENT_TYPE_LATEST
