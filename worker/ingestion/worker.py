"""Redis-backed document ingestion worker with bounded retries, exponential backoff, and DLQ."""

import asyncio
import json
import logging
import os
import signal
import socket
import sys
import time
from pathlib import Path

# Reuse ai-service RAG pipeline cleanly
ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "ai-service"))

from app.rag.service import RAGService  # noqa: E402

logging.basicConfig(
    level=os.getenv("LOG_LEVEL", "INFO"),
    format='{"timestamp":"%(asctime)s","level":"%(levelname)s","logger":"%(name)s","message":"%(message)s"}',
)
logger = logging.getLogger("ingestion-worker")

REDIS_HOST = os.getenv("REDIS_HOST", "localhost")
REDIS_PORT = int(os.getenv("REDIS_PORT", "6379"))
REDIS_PASSWORD = os.getenv("REDIS_PASSWORD", "")
QUEUE_NAME = os.getenv("REDIS_INGESTION_QUEUE", "knowledge:ingestion:jobs")
DLQ_NAME = os.getenv("REDIS_INGESTION_DLQ", "knowledge:ingestion:dlq")
MAX_RETRIES = int(os.getenv("WORKER_MAX_RETRIES", "3"))

_RUNNING = True


def _stop_handler(_sig, _frame):
    global _RUNNING
    logger.info("Shutdown signal received; stopping worker gracefully")
    _RUNNING = False


def _encode_resp(*args: str) -> bytes:
    parts = [f"*{len(args)}\r\n".encode("utf-8")]
    for a in args:
        b = a.encode("utf-8")
        parts.append(f"${len(b)}\r\n".encode("utf-8") + b + b"\r\n")
    return b"".join(parts)


def _read_resp_line(sock_file) -> str:
    line = sock_file.readline()
    if not line:
        raise ConnectionError("Redis connection closed")
    return line.decode("utf-8").rstrip("\r\n")


def _redis_brpop(queue: str, timeout_sec: int = 2) -> str | None:
    """Zero-dependency RESP BRPOP implementation (works even without redis-py installed)."""
    with socket.create_connection((REDIS_HOST, REDIS_PORT), timeout=timeout_sec + 3) as sock:
        sock.settimeout(timeout_sec + 3)
        sf = sock.makefile("rb")
        if REDIS_PASSWORD:
            sock.sendall(_encode_resp("AUTH", REDIS_PASSWORD))
            resp = _read_resp_line(sf)
            if resp.startswith("-"):
                raise PermissionError(f"Redis AUTH failed: {resp}")
        sock.sendall(_encode_resp("BRPOP", queue, str(timeout_sec)))
        header = _read_resp_line(sf)
        if header.startswith("*-1"):
            return None
        if header.startswith("*2"):
            # key bulk string
            k_hdr = _read_resp_line(sf)
            k_len = int(k_hdr[1:])
            sf.read(k_len + 2)
            # value bulk string
            v_hdr = _read_resp_line(sf)
            v_len = int(v_hdr[1:])
            value = sf.read(v_len).decode("utf-8")
            sf.read(2)
            return value
        return None


def _redis_lpush(queue: str, payload: str) -> None:
    with socket.create_connection((REDIS_HOST, REDIS_PORT), timeout=3) as sock:
        sf = sock.makefile("rb")
        if REDIS_PASSWORD:
            sock.sendall(_encode_resp("AUTH", REDIS_PASSWORD))
            _read_resp_line(sf)
        sock.sendall(_encode_resp("LPUSH", queue, payload))
        _read_resp_line(sf)


async def process_job(rag: RAGService, job: dict) -> int:
    doc_id = job["document_id"]
    biz_id = job["business_id"]
    file_path = job["file_path"]
    content_type = job.get("content_type", "text/plain")
    strategy = job.get("chunking_strategy", "recursive")

    return await rag.ingest_document(
        document_id=doc_id,
        business_id=biz_id,
        file_path=file_path,
        content_type=content_type,
        chunking_strategy=strategy,
    )


async def process_with_retries(rag: RAGService, raw_payload: str) -> bool:
    job = json.loads(raw_payload)
    attempt = int(job.get("_attempt", 0))
    try:
        chunks = await process_job(rag, job)
        logger.info("Completed ingestion doc=%s business=%s chunks=%d", job["document_id"], job["business_id"], chunks)
        return True
    except Exception as exc:
        logger.error("Failed ingestion doc=%s attempt=%d err=%s", job.get("document_id"), attempt + 1, exc)
        if attempt + 1 < MAX_RETRIES:
            job["_attempt"] = attempt + 1
            await asyncio.sleep(min(4.0, 0.5 * (2**attempt)))
            try:
                _redis_lpush(QUEUE_NAME, json.dumps(job))
            except Exception as re_err:
                logger.error("Failed to re-enqueue job: %s", re_err)
        else:
            job["_error"] = str(exc)[:300]
            try:
                _redis_lpush(DLQ_NAME, json.dumps(job))
                logger.warning("Moved job doc=%s to DLQ %s", job.get("document_id"), DLQ_NAME)
            except Exception:
                pass
        return False


def main():
    signal.signal(signal.SIGTERM, _stop_handler)
    signal.signal(signal.SIGINT, _stop_handler)
    rag = RAGService()
    logger.info("Worker listening on redis://%s:%d queue=%s dlq=%s", REDIS_HOST, REDIS_PORT, QUEUE_NAME, DLQ_NAME)

    backoff = 1.0
    while _RUNNING:
        try:
            raw = _redis_brpop(QUEUE_NAME, timeout_sec=2)
            backoff = 1.0
            if raw:
                asyncio.run(process_with_retries(rag, raw))
        except Exception as exc:
            logger.warning("Redis poll error (%s); retrying in %.1fs", exc, backoff)
            time.sleep(backoff)
            backoff = min(15.0, backoff * 1.5)


if __name__ == "__main__":
    main()
