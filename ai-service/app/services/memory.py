"""Conversation memory: context-window trimming and rolling summarization."""

from app.config import get_settings
from app.schemas.models import HistoryMessage


def approx_tokens(text: str) -> int:
    return max(1, len(text) // 4)


def build_context_window(
    history: list[HistoryMessage],
    existing_summary: str = "",
    max_tokens: int | None = None,
) -> tuple[list[dict[str, str]], str]:
    """Keeps the most recent messages within the token budget and summarizes older turns."""
    settings = get_settings()
    budget = max_tokens or settings.max_context_tokens
    if not history:
        return [], existing_summary

    recent: list[dict[str, str]] = []
    used = approx_tokens(existing_summary) if existing_summary else 0
    cutoff = len(history)

    for i in range(len(history) - 1, -1, -1):
        m = history[i]
        cost = approx_tokens(m.content) + 4
        if used + cost > budget and recent:
            break
        recent.append({"role": "assistant" if m.role in ("assistant", "staff") else "user", "content": m.content})
        used += cost
        cutoff = i

    recent.reverse()

    new_summary = existing_summary
    if cutoff > 0 or len(history) >= settings.summarize_after_messages:
        older = history[:cutoff] if cutoff > 0 else history[:-4]
        if older:
            highlights = [f"{m.role}: {m.content[:120]}" for m in older[-6:]]
            merged = (existing_summary + " | " if existing_summary else "") + " | ".join(highlights)
            new_summary = merged[-1200:]

    return recent, new_summary
