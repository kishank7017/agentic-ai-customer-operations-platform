# API Contracts

## Authentication Headers

- **Dashboard / Business APIs (`/api/v1/**`):** `Authorization: Bearer <JWT>`
- **Public Widget APIs (`/api/public/v1/widget/{publicId}/**`):** No JWT; scoped strictly by `publicId` (routing only) + `(conversationId, customerId)` ownership verification.
- **Internal Service APIs (`/api/internal/v1/**`, `/internal/v1/**`):**
  - `X-Service-Name: spring-backend | fastapi-agent`
  - `X-Service-Timestamp: <unix_epoch_seconds>`
  - `X-Service-Signature: hex(HMAC_SHA256(secret, "<ts>.<service>.<METHOD>.<path>.<sha256(body)>"))`
  - `X-Request-Id: <correlation_id>`

## Public & Dashboard Endpoints (Spring Boot `:8080`)

| Area | Method | Path | Auth | Notes |
|------|--------|------|------|-------|
| Health | GET | `/actuator/health`, `/actuator/info` | Public | Liveness & metadata |
| Auth | POST | `/api/v1/auth/register` | Public (RL) | Returns JWT |
| Auth | POST | `/api/v1/auth/login` | Public (RL) | Returns JWT |
| Business | GET/POST | `/api/v1/businesses` | JWT | List / create (auto-creates settings + OWNER) |
| Business | GET/PUT/DELETE | `/api/v1/businesses/{id}` | JWT + Role | Tenant-isolated CRUD |
| Settings | GET/PUT | `/api/v1/businesses/{id}/settings` | JWT + Role | Chatbot config, LLM provider/model, widget `publicId` |
| Team | GET/POST | `/api/v1/businesses/{id}/members` | JWT + Role | List / invite member |
| Team | PATCH/DELETE | `/api/v1/businesses/{id}/members/{memberId}` | JWT + Role | Role update / removal |
| Customers | GET/POST | `/api/v1/customers` | JWT | Tenant-isolated guest directory |
| Rooms | GET/POST | `/api/v1/businesses/{id}/rooms` | JWT | Inventory CRUD |
| Rooms | PUT/DELETE | `/api/v1/businesses/{id}/rooms/{roomId}` | JWT + Role | Update / soft delete |
| Bookings | POST | `/api/v1/bookings/availability` | JWT | Date-overlap & guest-capacity filter |
| Bookings | GET/POST | `/api/v1/bookings` | JWT | List / create (`idempotencyKey`, `PESSIMISTIC_WRITE`) |
| Bookings | GET/POST | `/api/v1/bookings/{id}`, `/{id}/cancel` | JWT | Ownership check on cancel |
| Tickets | GET/POST/PATCH | `/api/v1/tickets`, `/{id}` | JWT | Status, priority, staff assignment |
| Conversations | GET/POST | `/api/v1/conversations` | JWT | List / start conversation |
| Conversations | GET | `/api/v1/conversations/{id}?businessId=...` | JWT | Full message history |
| Conversations | POST | `/api/v1/conversations/{id}/messages` | JWT | Staff / customer message |
| Conversations | PATCH | `/api/v1/conversations/{id}/status` | JWT | `OPEN`, `ESCALATED`, `HUMAN_TAKEOVER`, `CLOSED` |
| Agent Chat | POST | `/api/v1/conversations/{id}/ai-reply` | JWT | Calls FastAPI LangGraph agent |
| Executions | GET | `/api/v1/conversations/{id}/executions` | JWT | Tokens, latency, tool calls, citations |
| Approvals | GET/POST | `/api/v1/approvals`, `/{id}/decide` | JWT | List & approve/reject HITL actions |
| Knowledge | POST/GET/DELETE | `/api/v1/businesses/{id}/documents` | JWT | Upload PDF/DOCX/TXT, list, re-ingest, delete |
| Knowledge | POST | `/api/v1/businesses/{id}/documents/search` | JWT | Proxies hybrid RAG search |
| Analytics | GET | `/api/v1/analytics/overview?businessId=...` | JWT | Ops + AI cost/usage metrics |
| Audit | GET | `/api/v1/audit-logs?businessId=...` | JWT | Immutable audit trail |

## Embeddable Website Widget (`/api/public/v1/widget/{publicId}`)

| Method | Path | Description |
|--------|------|-------------|
| GET | `/config` | Public bot name, welcome message, business name, `aiEnabled` |
| POST | `/sessions` | Creates/reuses customer by email + creates `WIDGET` conversation |
| POST | `/messages` | Ownership-checked customer chat turn through AI orchestrator |
| GET | `/sessions/{conversationId}/messages?customerId=...` | Reloads session history |
| POST | `/approvals/{approvalId}/decide` | Customer confirms or declines a pending booking/cancellation |

## Internal Service Endpoints

- **Spring Boot (`/api/internal/v1/**`):** `POST /bookings/availability`, `POST /bookings`, `GET /bookings/{id}`, `POST /bookings/{id}/cancel`, `GET /customers/{id}`, `POST /tickets`, `GET /conversations/{id}/messages`, `POST /checkpoints`, `GET /checkpoints/{executionId}`.
- **FastAPI (`:8000`):** `GET /health`, `GET /ready`, `GET /metrics`, `POST /internal/v1/agent/chat`, `POST /internal/v1/agent/chat/stream` (SSE), `POST /internal/v1/agent/resume`, `POST /internal/v1/rag/search`, `POST /internal/v1/rag/ingest`.
