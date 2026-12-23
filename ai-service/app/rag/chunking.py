"""Four chunking strategies for RAG experimentation & evaluation:
1. fixed: fixed character/token windows
2. recursive: splits on paragraph -> sentence -> line -> word boundaries
3. overlapping: sliding window with explicit overlap
4. heading: heading-aware splitting preserving markdown/numbered section headings
"""

import re
from dataclasses import dataclass, field


@dataclass
class TextChunk:
    chunk_index: int
    content: str
    heading: str | None = None
    token_count: int = 0
    metadata: dict = field(default_factory=dict)


def estimate_tokens(text: str) -> int:
    return max(1, len(text.split()) + len(text) // 16)


def clean_text(raw: str) -> str:
    text = raw.replace("\r\n", "\n").replace("\r", "\n")
    text = re.sub(r"[ \t]+", " ", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def chunk_fixed(text: str, chunk_size: int = 450) -> list[TextChunk]:
    cleaned = clean_text(text)
    chunks = []
    for i, start in enumerate(range(0, len(cleaned), chunk_size)):
        part = cleaned[start : start + chunk_size].strip()
        if part:
            chunks.append(TextChunk(i, part, None, estimate_tokens(part), {"strategy": "fixed"}))
    return chunks


def chunk_overlapping(text: str, chunk_size: int = 450, overlap: int = 90) -> list[TextChunk]:
    cleaned = clean_text(text)
    step = max(50, chunk_size - overlap)
    chunks = []
    idx = 0
    for start in range(0, len(cleaned), step):
        part = cleaned[start : start + chunk_size].strip()
        if not part:
            continue
        chunks.append(TextChunk(idx, part, None, estimate_tokens(part), {"strategy": "overlapping", "overlap": overlap}))
        idx += 1
        if start + chunk_size >= len(cleaned):
            break
    return chunks


def chunk_recursive(text: str, max_chars: int = 500, overlap_chars: int = 60) -> list[TextChunk]:
    cleaned = clean_text(text)
    paragraphs = [p.strip() for p in cleaned.split("\n\n") if p.strip()]
    chunks: list[TextChunk] = []
    buffer = ""

    def _flush(buf: str):
        buf = buf.strip()
        if buf:
            chunks.append(TextChunk(len(chunks), buf, None, estimate_tokens(buf), {"strategy": "recursive"}))

    for para in paragraphs:
        if len(para) <= max_chars:
            if len(buffer) + len(para) + 2 <= max_chars:
                buffer = f"{buffer}\n\n{para}".strip()
            else:
                _flush(buffer)
                tail = buffer[-overlap_chars:].strip() if overlap_chars and buffer else ""
                buffer = f"{tail}\n{para}".strip() if tail else para
        else:
            # Split long paragraph by sentence
            sentences = re.split(r"(?<=[.!?])\s+", para)
            for sent in sentences:
                if len(buffer) + len(sent) + 1 <= max_chars:
                    buffer = f"{buffer} {sent}".strip()
                else:
                    _flush(buffer)
                    buffer = sent[:max_chars]
    _flush(buffer)
    return chunks


_HEADING_RE = re.compile(r"^(#{1,4}\s+.+|[A-Z][A-Za-z0-9 &/'-]{2,60}:|\d+\.\s+[A-Z][^\n]{2,60})$")


def chunk_heading_aware(text: str, max_chars: int = 600) -> list[TextChunk]:
    cleaned = clean_text(text)
    lines = cleaned.split("\n")
    sections: list[tuple[str | None, list[str]]] = []
    current_heading: str | None = None
    current_lines: list[str] = []

    for line in lines:
        stripped = line.strip()
        if _HEADING_RE.match(stripped) and len(stripped) <= 90:
            if current_lines:
                sections.append((current_heading, current_lines))
                current_lines = []
            current_heading = stripped.lstrip("#").strip().rstrip(":")
        elif stripped:
            current_lines.append(stripped)
    if current_lines:
        sections.append((current_heading, current_lines))

    chunks: list[TextChunk] = []
    for heading, body_lines in sections:
        body = "\n".join(body_lines)
        if len(body) <= max_chars:
            content = f"{heading}\n{body}" if heading else body
            chunks.append(TextChunk(len(chunks), content, heading, estimate_tokens(content), {"strategy": "heading"}))
        else:
            sub = chunk_recursive(body, max_chars=max_chars, overlap_chars=60)
            for s in sub:
                content = f"{heading}\n{s.content}" if heading else s.content
                chunks.append(TextChunk(len(chunks), content, heading, estimate_tokens(content), {"strategy": "heading"}))
    return chunks


def chunk_text(text: str, strategy: str = "recursive", chunk_size: int = 500) -> list[TextChunk]:
    st = strategy.lower().strip()
    if st == "fixed":
        return chunk_fixed(text, chunk_size)
    if st == "overlapping":
        return chunk_overlapping(text, chunk_size, overlap=max(40, chunk_size // 5))
    if st == "heading":
        return chunk_heading_aware(text, max_chars=max(chunk_size, 550))
    return chunk_recursive(text, max_chars=chunk_size)
