# ADR-0001: Core Architecture Decisions

- **Status:** Accepted
- **Date:** 2026-12-24

## Decisions

1. **Spring Boot as System of Record + FastAPI as AI Microservice:** Keeps transactional integrity, RBAC, audit logs, and booking concurrency locking inside a strongly typed Java 21 service while isolating LangGraph, RAG, and LLM SDKs inside Python.
2. **HMAC-SHA256 Internal Service Auth:** Stateless, zero-broker mutual authentication with ±300s timestamp replay window and constant-time comparison, enforcing path+body integrity.
3. **Dual-Mode Hybrid RAG Storage (`pgvector` + `tsvector`):** Uses native `pgvector` cosine distance (`<=>`) in Docker/production (`pgvector/pgvector:pg16`), with automatic fallback to exact NumPy cosine similarity over `embedding_values` when running against vanilla PostgreSQL 16. Combined with PostgreSQL full-text search (`GIN` `tsvector`) and lexical reranking.
4. **Pessimistic Row Locking + Idempotency Keys for Bookings:** `SELECT ... FOR UPDATE` on `rooms` prevents race-condition double-booking across concurrent threads/replicas; partial unique index on `(business_id, idempotency_key)` prevents duplicate bookings on retries or repeated approval clicks.
5. **Persistent HITL Approval Gate:** State-changing agent actions pause with checkpointed state in `agent_checkpoints` and expiring rows in `agent_approvals`, resuming safely only upon explicit confirmation.
6. **Zero-Dependency Redis RESP Queue & Shadow-DOM Widget:** Background ingestion uses Redis `LPUSH`/`BRPOP` with exponential-backoff retries and a DLQ (`knowledge:ingestion:dlq`). The embeddable widget runs inside Shadow DOM so host hotel site CSS never breaks it.
