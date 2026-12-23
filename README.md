# Agentic AI Customer Operations Platform

A production-oriented, multi-tenant **Agentic AI Customer Operations Platform** built for hotels and service businesses. It combines a transactional **Spring Boot 4 (Java 21)** backend, a **FastAPI + LangGraph** AI microservice with hybrid **RAG (`pgvector` + PostgreSQL FTS)**, a **Redis-backed ingestion worker**, a **React + TypeScript** operations dashboard, and a standalone **Shadow-DOM embeddable website widget**.

## Key Capabilities

- **Multi-Tenant Business Backend (Spring Boot 4, Java 21, Flyway V1–V6):**
  - JWT auth, BCrypt passwords, RBAC (`OWNER`, `ADMIN`, `STAFF`), strict tenant isolation.
  - Hotel booking engine with `PESSIMISTIC_WRITE` row locking (zero double-booking under concurrency), customer ownership verification, and booking `idempotency_key` deduplication.
  - Support tickets, conversations with human takeover, immutable audit logs, team management, chatbot configuration, and analytics overview API.
- **Agentic AI Microservice (FastAPI + LangGraph + Pydantic v2):**
  - Provider-agnostic LLM abstraction (**Gemini**, **OpenAI**, and deterministic offline fallback for zero-key CI/dev).
  - Schema-validated intent classification (`KNOWLEDGE`, `BOOKING`, `SUPPORT`, `ESCALATION`), rolling conversation summarization, streaming SSE, bounded retries, timeouts, and token/cost telemetry (`/metrics`).
  - Persistent **Human-in-the-Loop (HITL)** approval workflow (`agent_checkpoints` + `agent_approvals`) pausing before booking/cancellation actions and resuming idempotently.
  - Deterministic prompt-injection guardrails and `<untrusted_business_documents>` delimiters.
- **Hybrid RAG & Async Document Worker:**
  - Validated PDF, DOCX, and TXT uploads (10 MB limit, filename sanitization, magic-byte inspection).
  - Redis-backed worker (`LPUSH`/`BRPOP`) with exponential-backoff retries and DLQ.
  - Four chunking strategies (`fixed`, `recursive`, `overlapping`, `heading`) + hybrid vector (`pgvector` when available, NumPy cosine fallback otherwise) & `tsvector` GIN full-text search + reranking.
- **React Dashboard & Embeddable Widget:**
  - Full management dashboard for analytics, conversations + live tool/citation telemetry + HITL approvals + human takeover, rooms/bookings, support tickets, knowledge base, chatbot settings, team roles, and audit logs.
  - Zero-dependency Shadow-DOM widget (`frontend/public/widget.js`) + standalone test site (`frontend/demo-hotel-site.html`).
- **Production Infrastructure & CI/CD:**
  - Dockerfiles for all 4 services, dev & prod `docker-compose` (private network isolation), Nginx reverse proxy with rate limiting and security headers, Prometheus config, PostgreSQL backup/restore scripts, and GitHub Actions pipeline.

## Architecture

```mermaid
flowchart LR
    Widget["Embeddable Widget (widget.js)"] --> Nginx["Nginx"]
    UI["React Dashboard"] --> Nginx
    Nginx --> Backend["Spring Boot 4 (Java 21)"]
    Backend <-->|"HMAC-SHA256"| AI["FastAPI + LangGraph (Internal)"]
    Backend --> PG["PostgreSQL 16 + pgvector"]
    AI --> PG
    Backend --> Redis["Redis 7"]
    Redis --> Worker["Python Ingestion Worker"]
    Worker --> PG
```

## Measured Evaluation Results

- **RAG (60 hotel policy QA pairs):** `heading` + `hybrid` + rerank achieved **Recall@1 = 0.90**, **Recall@3 = 0.9833**, **Recall@5 = 1.00**, **MRR = 0.9394** (p95: 3.01 ms).
- **Agent (105 scenarios):** **100% routing accuracy**, **100% task completion**, **100% HITL approval compliance**, **100% prompt-injection block rate**, **0 cross-tenant leaks**, and **3× idempotency replay pass** (p50: 2.04 ms, p95: 2.65 ms).
- Full details & failure analysis: [docs/EVALUATION.md](docs/EVALUATION.md)

## Quickstart

### Local Development
```bash
# 1. Start PostgreSQL (with pgvector) & Redis
docker compose up -d postgres redis

# 2. Run Spring Boot backend (applies Flyway V1-V6 automatically)
cd backend && ./mvnw spring-boot:run

# 3. Run FastAPI AI service
cd ai-service && uvicorn app.main:app --reload --port 8000

# 4. Run Redis ingestion worker
python3 worker/ingestion/worker.py

# 5. Run React dashboard
cd frontend && npm install && npm run dev
```

### Full Docker Stack
```bash
cp .env.example .env
docker compose up --build
```

## Running Tests & Evaluations

```bash
# Backend unit + security + concurrency integration tests (10/10)
cd backend && ./mvnw test

# FastAPI + LangGraph + RAG + security tests (22/22)
python3 -m unittest discover -s ai-service/tests -v

# React TypeScript check + production build
cd frontend && npm run build

# RAG (60 QA) & Agent (105 scenario) evaluation benchmarks
python3 evaluation/rag/evaluate_rag.py
python3 evaluation/agents/evaluate_agents.py
```

## Documentation Index

- [PRD](docs/PRD.md)
- [Architecture & Agent Graph](docs/ARCHITECTURE.md)
- [Database Schema & ER Diagram](docs/DATABASE.md)
- [API Contracts](docs/API_CONTRACTS.md)
- [Security & Threat Controls](docs/SECURITY.md)
- [Evaluation & Performance Report](docs/EVALUATION.md)
- [ADR-0001 Architecture Decisions](docs/ADR/0001-architecture-decisions.md)
- [Postman Collection](docs/postman_collection.json)
