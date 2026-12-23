"""Tenant-isolated Hybrid Vector + Full-Text Search store backed by PostgreSQL.

Automatically detects native pgvector extension when running on pgvector/pgvector:pg16
(Docker/production), and seamlessly falls back to exact NumPy cosine similarity over
the stored `embedding_values` column when running on vanilla PostgreSQL 16.

SECURITY INVARIANT: Every SQL query strictly scopes by `business_id` to prevent cross-tenant leakage.
"""

import json
import logging
import re
from dataclasses import dataclass
from typing import Any

import numpy as np
import psycopg2
import psycopg2.extras

from app.config import get_settings
from app.rag.chunking import TextChunk

logger = logging.getLogger(__name__)


@dataclass
class RetrievedChunk:
    chunk_id: str
    document_id: str
    file_name: str
    chunk_index: int
    heading: str | None
    content: str
    metadata: dict[str, Any]
    vector_score: float = 0.0
    keyword_score: float = 0.0
    combined_score: float = 0.0


def _cosine_similarity(a: list[float], b: list[float]) -> float:
    if not a or not b or len(a) != len(b):
        return 0.0
    va = np.asarray(a, dtype=np.float32)
    vb = np.asarray(b, dtype=np.float32)
    denom = float(np.linalg.norm(va) * np.linalg.norm(vb))
    if denom == 0.0:
        return 0.0
    return float(np.dot(va, vb) / denom)


def _lexical_overlap_rerank(query: str, chunks: list[RetrievedChunk]) -> list[RetrievedChunk]:
    """Lightweight cross-feature reranker combining token overlap, bigram hits, and heading boost."""
    q_tokens = set(re.findall(r"[a-z0-9]+", query.lower()))
    if not q_tokens:
        return chunks
    q_bigrams = set()
    q_list = re.findall(r"[a-z0-9]+", query.lower())
    for i in range(len(q_list) - 1):
        q_bigrams.add(f"{q_list[i]} {q_list[i+1]}")

    for c in chunks:
        text_lower = c.content.lower()
        c_tokens = set(re.findall(r"[a-z0-9]+", text_lower))
        token_cov = len(q_tokens & c_tokens) / max(1, len(q_tokens))
        heading_cov = 0.0
        if c.heading:
            h_tokens = set(re.findall(r"[a-z0-9]+", c.heading.lower()))
            heading_cov = len(q_tokens & h_tokens) / max(1, len(q_tokens))
        bigram_hits = sum(1 for bg in q_bigrams if bg in text_lower) / max(1, len(q_bigrams))
        rerank_boost = 0.25 * token_cov + 0.15 * heading_cov + 0.10 * bigram_hits
        c.combined_score = round(c.combined_score + rerank_boost, 4)

    return sorted(chunks, key=lambda x: x.combined_score, reverse=True)


class KnowledgeStore:
    def __init__(self, database_url: str | None = None):
        self.database_url = database_url or get_settings().database_url
        self._has_pgvector: bool | None = None

    def _connect(self):
        return psycopg2.connect(self.database_url)

    def has_pgvector(self) -> bool:
        if self._has_pgvector is not None:
            return self._has_pgvector
        try:
            with self._connect() as conn, conn.cursor() as cur:
                cur.execute(
                    """
                    SELECT EXISTS (
                        SELECT 1 FROM pg_extension WHERE extname = 'vector'
                    ) AND EXISTS (
                        SELECT 1 FROM information_schema.columns
                        WHERE table_name = 'document_chunks' AND column_name = 'embedding'
                    )
                    """
                )
                self._has_pgvector = bool(cur.fetchone()[0])
        except Exception:
            self._has_pgvector = False
        return self._has_pgvector

    def save_document_chunks(
        self,
        document_id: str,
        business_id: str,
        chunks: list[TextChunk],
        embeddings: list[list[float]],
    ) -> int:
        use_pgvector = self.has_pgvector()
        with self._connect() as conn, conn.cursor() as cur:
            cur.execute("DELETE FROM document_chunks WHERE document_id = %s AND business_id = %s", (document_id, business_id))
            for chunk, emb in zip(chunks, embeddings):
                if use_pgvector:
                    vec_literal = "[" + ",".join(f"{x:.6f}" for x in emb) + "]"
                    cur.execute(
                        """
                        INSERT INTO document_chunks
                            (document_id, business_id, chunk_index, heading, content, token_count, metadata, embedding_values, embedding)
                        VALUES (%s, %s, %s, %s, %s, %s, %s::jsonb, %s, %s::vector)
                        """,
                        (
                            document_id,
                            business_id,
                            chunk.chunk_index,
                            chunk.heading,
                            chunk.content,
                            chunk.token_count,
                            json.dumps(chunk.metadata),
                            emb,
                            vec_literal,
                        ),
                    )
                else:
                    cur.execute(
                        """
                        INSERT INTO document_chunks
                            (document_id, business_id, chunk_index, heading, content, token_count, metadata, embedding_values)
                        VALUES (%s, %s, %s, %s, %s, %s, %s::jsonb, %s)
                        """,
                        (
                            document_id,
                            business_id,
                            chunk.chunk_index,
                            chunk.heading,
                            chunk.content,
                            chunk.token_count,
                            json.dumps(chunk.metadata),
                            emb,
                        ),
                    )
            cur.execute(
                """
                UPDATE knowledge_documents
                SET status = 'COMPLETED', chunk_count = %s, error_message = NULL, updated_at = NOW()
                WHERE id = %s AND business_id = %s
                """,
                (len(chunks), document_id, business_id),
            )
            conn.commit()
        return len(chunks)

    def mark_document_status(self, document_id: str, business_id: str, status: str, error_message: str | None = None) -> None:
        with self._connect() as conn, conn.cursor() as cur:
            cur.execute(
                """
                UPDATE knowledge_documents
                SET status = %s, error_message = %s, updated_at = NOW()
                WHERE id = %s AND business_id = %s
                """,
                (status, error_message, document_id, business_id),
            )
            conn.commit()

    def search(
        self,
        business_id: str,
        query: str,
        query_embedding: list[float],
        top_k: int = 5,
        mode: str = "hybrid",
        alpha: float = 0.6,
        metadata_filter: dict[str, Any] | None = None,
        rerank: bool = True,
    ) -> list[RetrievedChunk]:
        use_pgvector = self.has_pgvector()
        candidates: dict[str, RetrievedChunk] = {}

        filter_clause = ""
        filter_params: list[Any] = []
        if metadata_filter:
            filter_clause = " AND dc.metadata @> %s::jsonb"
            filter_params.append(json.dumps(metadata_filter))

        with self._connect() as conn, conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            # 1. Vector search (strictly scoped by business_id)
            if mode in ("vector", "hybrid"):
                if use_pgvector:
                    vec_literal = "[" + ",".join(f"{x:.6f}" for x in query_embedding) + "]"
                    cur.execute(
                        f"""
                        SELECT dc.id, dc.document_id, kd.file_name, dc.chunk_index, dc.heading, dc.content, dc.metadata,
                               1 - (dc.embedding <=> %s::vector) AS vscore
                        FROM document_chunks dc
                        JOIN knowledge_documents kd ON kd.id = dc.document_id
                        WHERE dc.business_id = %s AND kd.business_id = %s {filter_clause}
                        ORDER BY dc.embedding <=> %s::vector
                        LIMIT %s
                        """,
                        [vec_literal, business_id, business_id, *filter_params, vec_literal, top_k * 3],
                    )
                    for row in cur.fetchall():
                        cid = str(row["id"])
                        candidates[cid] = RetrievedChunk(
                            chunk_id=cid,
                            document_id=str(row["document_id"]),
                            file_name=row["file_name"],
                            chunk_index=row["chunk_index"],
                            heading=row["heading"],
                            content=row["content"],
                            metadata=row["metadata"] or {},
                            vector_score=max(0.0, float(row["vscore"] or 0.0)),
                        )
                else:
                    cur.execute(
                        f"""
                        SELECT dc.id, dc.document_id, kd.file_name, dc.chunk_index, dc.heading, dc.content,
                               dc.metadata, dc.embedding_values
                        FROM document_chunks dc
                        JOIN knowledge_documents kd ON kd.id = dc.document_id
                        WHERE dc.business_id = %s AND kd.business_id = %s {filter_clause}
                        LIMIT 500
                        """,
                        [business_id, business_id, *filter_params],
                    )
                    for row in cur.fetchall():
                        cid = str(row["id"])
                        sim = _cosine_similarity(query_embedding, row["embedding_values"] or [])
                        candidates[cid] = RetrievedChunk(
                            chunk_id=cid,
                            document_id=str(row["document_id"]),
                            file_name=row["file_name"],
                            chunk_index=row["chunk_index"],
                            heading=row["heading"],
                            content=row["content"],
                            metadata=row["metadata"] or {},
                            vector_score=max(0.0, sim),
                        )

            # 2. Keyword / Full-text search (strictly scoped by business_id)
            if mode in ("keyword", "hybrid"):
                cur.execute(
                    f"""
                    SELECT dc.id, dc.document_id, kd.file_name, dc.chunk_index, dc.heading, dc.content, dc.metadata,
                           ts_rank_cd(dc.search_tsv, plainto_tsquery('english', %s)) AS kscore
                    FROM document_chunks dc
                    JOIN knowledge_documents kd ON kd.id = dc.document_id
                    WHERE dc.business_id = %s AND kd.business_id = %s {filter_clause}
                      AND dc.search_tsv @@ plainto_tsquery('english', %s)
                    ORDER BY kscore DESC
                    LIMIT %s
                    """,
                    [query, business_id, business_id, *filter_params, query, top_k * 3],
                )
                rows = cur.fetchall()
                max_k = max((float(r["kscore"] or 0.0) for r in rows), default=1.0) or 1.0
                for row in rows:
                    cid = str(row["id"])
                    norm_k = float(row["kscore"] or 0.0) / max_k
                    if cid in candidates:
                        candidates[cid].keyword_score = norm_k
                    else:
                        candidates[cid] = RetrievedChunk(
                            chunk_id=cid,
                            document_id=str(row["document_id"]),
                            file_name=row["file_name"],
                            chunk_index=row["chunk_index"],
                            heading=row["heading"],
                            content=row["content"],
                            metadata=row["metadata"] or {},
                            keyword_score=norm_k,
                        )

        ranked: list[RetrievedChunk] = []
        for c in candidates.values():
            if mode == "vector":
                c.combined_score = c.vector_score
            elif mode == "keyword":
                c.combined_score = c.keyword_score
            else:
                c.combined_score = alpha * c.vector_score + (1.0 - alpha) * c.keyword_score
            ranked.append(c)

        ranked.sort(key=lambda x: x.combined_score, reverse=True)
        if rerank and ranked:
            ranked = _lexical_overlap_rerank(query, ranked)
        return ranked[:top_k]
