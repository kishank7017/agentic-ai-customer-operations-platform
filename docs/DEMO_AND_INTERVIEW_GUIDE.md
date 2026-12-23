# Demo Video Script, User Testing Plan & Interview Guide (Week 10)

## 1. 3–5 Minute Portfolio Demo Video Script (Day 67)

| Timestamp | Scene | What to Show & Say |
|-----------|-------|--------------------|
| `0:00–0:30` | Problem & Architecture | Open `README.md` Mermaid diagram. *"Small hotels answer the same questions and lose bookings after hours. I built a multi-tenant Agentic AI Customer Operations Platform with Spring Boot 4, FastAPI + LangGraph, native `pgvector` hybrid RAG, Redis workers, and an embeddable Shadow-DOM widget."* |
| `0:30–1:05` | Business Setup | Register/log in on dashboard → create a hotel → add a `Deluxe King` room → show **Analytics** & **Team & Roles**. |
| `1:05–1:45` | Knowledge Upload & Hybrid RAG | Upload a hotel policy PDF/DOCX/TXT with `heading` chunking → show worker flipping status `PENDING → COMPLETED` → run a test query in **Hybrid RAG Retrieval** showing source scores. |
| `1:45–2:15` | Widget Configuration | Open **Chatbot & Widget** → show Gemini model, `Require HITL Booking Approval` toggle, copyable `<script>` snippet with `public_id` (*"routing identifier only, never an auth secret"*). |
| `2:15–3:20` | Customer Widget Live Flow | Open `demo-hotel-site.html` → ask a policy question (live citation!) → ask for room availability → request a booking → show **HITL Confirm / Decline card** → click **Confirm**. |
| `3:20–4:05` | Owner Operations & Takeover | Return to dashboard → show confirmed booking in **Rooms & Bookings** → open **Conversations** to inspect **Agent Execution Telemetry** (intent, tokens, cost, tool calls, citations) → click **Take Over** and send a human staff reply. |
| `4:05–4:40` | Reliability & Security | Briefly highlight **Audit Logs**, prompt-injection block test, and real eval numbers (`105/105` scenarios, `Recall@5 = 1.00`, `0` cross-tenant leaks, `1/5` concurrent booking race safety). |

---

## 2. Real User Testing Checklist (Days 68–69)

Share your live `https://<YOUR_DOMAIN>` URL with 2–3 friends or small business owners and ask them to complete these tasks **without hints**:

- [ ] Register an account and create a business
- [ ] Add at least 2 room types with prices and inventory
- [ ] Upload a PDF/DOCX/TXT FAQ or policy document and verify status becomes `COMPLETED`
- [ ] Copy the widget snippet and chat as a guest asking: (a) a policy question, (b) room availability, (c) a booking request, (d) a complaint/ticket
- [ ] Confirm a pending booking approval and verify it appears in **Bookings**
- [ ] Take over a conversation in the dashboard and reply as staff

**Capture feedback:**
| Tester | Task | Confusion / Friction | Severity (P0/P1/P2) | Fix Commit |
|--------|------|----------------------|---------------------|------------|
| Friend 1 | | | | |
| Friend 2 | | | | |
| Owner 3 | | | | |

---

## 3. Resume Bullets (Use Only Your Real Verified Numbers)

> **OpsAgent — Multi-Tenant Agentic AI Customer Operations Platform** | *Java 21, Spring Boot 4, Python, FastAPI, LangGraph, PostgreSQL (`pgvector`), Redis, React, TypeScript, Docker*
> - Architected a multi-tenant SaaS operations backend (Spring Boot 4 + Flyway V1–V6) with JWT/RBAC isolation, immutable audit logs, and `PESSIMISTIC_WRITE` row locking + idempotency keys that prevented double-booking across 5-thread concurrent race tests (`1` success, `4` cleanly rejected).
> - Built an internal-only FastAPI + LangGraph AI microservice secured with HMAC-SHA256 replay-protected auth (±300s skew), schema-validated intent routing, rolling conversation summarization, and persistent HITL approval gates (`agent_checkpoints` + `agent_approvals`).
> - Engineered an async Redis (`LPUSH`/`BRPOP` + DLQ) ingestion worker and hybrid RAG pipeline (`pgvector` + PostgreSQL `tsvector` GIN + lexical reranking) achieving **Recall@1 = 0.90**, **Recall@3 = 0.9833**, and **Recall@5 = 1.00** across 60 policy QA pairs (vs. `0.70` Recall@1 vector-only).
> - Implemented deterministic prompt-injection guardrails, untrusted context delimiters, and magic-byte file upload validation; benchmarked **105/105** agent eval scenarios with **0 cross-tenant leaks**, **100% HITL compliance**, and 3× duplicate-replay idempotency safety.
> - Delivered a React + TypeScript management dashboard, zero-dependency Shadow-DOM embeddable widget, CI/CD GitHub Actions pipeline, and Caddy auto-HTTPS Docker Compose deployment.

---

## 4. Key Interview Questions & Strong Answers

1. **How do you guarantee multi-tenant isolation?**
   Defense-in-depth at every layer: JWT derives the user → `TenantAccessService` verifies `business_members` row for every business API → public widget `public_id` is strictly routing-only and verifies `(conversationId, customerId)` ownership → RAG SQL queries always filter `WHERE dc.business_id = %s AND kd.business_id = %s` → internal HMAC endpoints re-validate tenant ownership in PostgreSQL rather than trusting LLM tool arguments.
2. **How do you prevent double-booking under high concurrency?**
   `SELECT ... FOR UPDATE` (`PESSIMISTIC_WRITE`) locks the target `rooms` row inside a database transaction before summing overlapping `CONFIRMED` bookings, serializing concurrent requests for the same room type. Retries are further deduplicated by a partial unique index on `(business_id, idempotency_key)`.
3. **Why HMAC-SHA256 between Spring Boot and FastAPI?**
   Both services run on a private Docker network (`internal: true`), and HMAC-SHA256 over `<timestamp>.<service>.<METHOD>.<path>.<sha256(body)>` gives tamper protection, constant-time signature verification, and a ±300s replay window with zero external auth broker overhead.
4. **How does Human-in-the-Loop (HITL) pause and resume survive restarts?**
   Before executing `CREATE_BOOKING` or `CANCEL_BOOKING`, LangGraph writes the graph state into `agent_checkpoints` and creates a persistent `agent_approvals` row (`PENDING`, 30-min TTL). On confirmation, Spring Boot updates the approval row and calls FastAPI `/internal/v1/agent/resume` with a deterministic SHA-256 `idempotency_key` so repeated clicks never duplicate the booking.
5. **Why hybrid RAG (`pgvector` + `tsvector`) instead of pure vector search?**
   On our 60-pair hotel policy evaluation, pure vector search hit `Recall@1 = 0.70`, while heading-aware chunking + hybrid retrieval (`pgvector` + PostgreSQL GIN full-text search) + lexical reranking lifted `Recall@1` to **`0.90`** and `Recall@5` to **`1.00`**, catching exact policy numbers (`INR 1,500`, `48 hours`, `B1`) that dense embeddings can blur.
