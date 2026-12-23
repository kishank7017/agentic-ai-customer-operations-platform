"""Helper job to drain any PENDING documents directly from PostgreSQL if Redis missed a push."""

import asyncio
import logging
import os
import sys
from pathlib import Path

import psycopg2
import psycopg2.extras

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "ai-service"))

from app.rag.service import RAGService  # noqa: E402

logger = logging.getLogger("recovery-job")


async def recover_pending_documents() -> int:
    db_url = os.getenv("DATABASE_URL", "postgresql://postgres@localhost:5432/postgres")
    storage_dir = Path(os.getenv("DOCUMENT_STORAGE_DIR", str(ROOT / "backend" / "data" / "uploads")))
    rag = RAGService()
    processed = 0

    with psycopg2.connect(db_url) as conn, conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
        cur.execute(
            """
            SELECT id, business_id, storage_key, content_type, chunking_strategy
            FROM knowledge_documents
            WHERE status = 'PENDING'
            ORDER BY created_at ASC
            LIMIT 25
            """
        )
        rows = cur.fetchall()

    for row in rows:
        file_path = storage_dir / row["storage_key"]
        try:
            await rag.ingest_document(
                document_id=str(row["id"]),
                business_id=str(row["business_id"]),
                file_path=str(file_path),
                content_type=row["content_type"],
                chunking_strategy=row["chunking_strategy"],
            )
            processed += 1
        except Exception as exc:
            logger.error("Recovery failed for doc=%s: %s", row["id"], exc)
    return processed


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO)
    count = asyncio.run(recover_pending_documents())
    print(f"Recovered {count} pending document(s).")
