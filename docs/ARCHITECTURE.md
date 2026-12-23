# System Architecture

## High-Level Architecture

```mermaid
flowchart LR
    Guest["Hotel Website + Embeddable Widget (widget.js)"] -->|"Public routing ID"| Nginx["Nginx Reverse Proxy"]
    Owner["Business Dashboard (React + Vite + TS)"] -->|"JWT Auth"| Nginx
    Nginx --> Spring["Spring Boot 4 API (Java 21)"]
    Spring <-->|"HMAC-SHA256 Internal Auth"| FastAPI["FastAPI + LangGraph AI Service (Internal Only)"]
    Spring --> PG["PostgreSQL 16 (+ pgvector / GIN tsvector)"]
    FastAPI --> PG
    Spring -->|"LPUSH jobs"| Redis["Redis 7 Queue"]
    Redis -->|"BRPOP + retries + DLQ"| Worker["Python Ingestion Worker"]
    Worker --> PG
    FastAPI --> LLM["Gemini / OpenAI / Deterministic Fallback"]
    Prom["Prometheus"] --> FastAPI
    Prom --> Spring
```

## Service Responsibilities

| Service | Technology | Responsibility |
|---------|------------|----------------|
| **Frontend & Widget** | React 18, TypeScript, Vite, Shadow-DOM `widget.js` | Business dashboard, analytics, HITL approval UI, human takeover, standalone embeddable chat widget |
| **Core Backend** | Spring Boot 4.2.1 (Java 21 LTS), JPA, Flyway, Security | Auth/JWT, RBAC, tenant isolation, rooms/bookings (`PESSIMISTIC_WRITE` + idempotency), tickets, conversations, audit logs, document upload/validation, widget public API, analytics, rate limiting |
| **AI Microservice** | Python 3.12+, FastAPI, LangGraph, Pydantic v2 | Provider-agnostic LLM wrapper, memory/summarization, schema-validated intent router, hybrid RAG (`pgvector` + FTS + reranker), LangGraph workflow, prompt-injection guardrails, HMAC tools, Prometheus metrics |
| **Background Worker** | Python, Redis `BRPOP` | Async PDF/DOCX/TXT text extraction, chunking, embedding generation, retries w/ exponential backoff, DLQ |
| **Data Layer** | PostgreSQL 16 + Redis 7 | Relational source of truth, vector/FTS chunks, durable checkpoints, approvals, job queue |

## LangGraph Agent Workflow

```mermaid
flowchart TD
    In["Customer Message"] --> Guard["guardrail_input (Prompt Injection Check)"]
    Guard -->|"Blocked"| Esc["escalation_node"]
    Guard -->|"Clean"| Router["intent_router (Schema-Validated Classifier)"]
    Router -->|"KNOWLEDGE"| RAG["knowledge_node (Hybrid RAG + Citations)"]
    Router -->|"BOOKING"| Book["booking_node (Availability / Lookup / Cancel / Create)"]
    Router -->|"SUPPORT"| Sup["support_node (Create Support Ticket)"]
    Router -->|"ESCALATION"| Esc
    Book -->|"State-changing & approval required"| Gate["approval_gate (Checkpoint + PAUSED_APPROVAL)"]
    Gate -->|"Customer/Staff Approves"| Resume["Resume Idempotent Tool Call"]
    RAG --> Resp["responder"]
    Book --> Resp
    Sup --> Resp
    Esc --> Resp
    Resume --> Resp
```
