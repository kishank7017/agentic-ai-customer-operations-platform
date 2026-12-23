# Security Architecture & Threat Controls

## 1. Multi-Tenant Isolation

- Every tenant-owned table includes `business_id NOT NULL` referencing `businesses(id)`.
- Every dashboard/API call passes through `TenantAccessService.requireMembership(businessId)` or `requireRole(businessId, Role...)` derived strictly from the authenticated JWT user ID.
- Public widget requests use `business_settings.public_id` **only as a routing identifier**. The widget API never exposes admin endpoints, other customers' bookings, or cross-tenant conversations; every message and approval decision verifies `conversation.customer_id == req.customerId`.
- All RAG vector and full-text SQL queries enforce `WHERE dc.business_id = %s AND kd.business_id = %s`.

## 2. Authentication & Service-to-Service Security

- **User Auth:** BCrypt password hashing + HS256 JWT (`jjwt` 0.12.6) with stateless `SecurityFilterChain`.
- **Internal Service Auth (Spring Boot ↔ FastAPI):** Every request on `/api/internal/v1/**` and `/internal/v1/**` requires HMAC-SHA256 headers:
  - `X-Service-Name`
  - `X-Service-Timestamp` (enforced replay window: ±300 seconds)
  - `X-Service-Signature` over `<timestamp>.<serviceName>.<METHOD>.<path>.<sha256(body)>` verified with constant-time comparison (`MessageDigest.isEqual` / `hmac.compare_digest`).
- **Network Isolation:** In `docker-compose.prod.yml` and `infrastructure/nginx/nginx.conf`, FastAPI (`ai-service:8000`) is attached solely to the internal Docker network and `/api/internal/` is explicitly blocked (`403`) at Nginx.

## 3. Prompt Injection & RAG Defenses

- **Pre-LLM Guardrail (`guardrail_input`):** Deterministic regex & policy rules block instruction overrides, secret extraction, SQL injection probes, approval bypass attempts, and cross-tenant queries **before** invoking any tool or LLM.
- **Untrusted Context Boundaries:** Retrieved document chunks are stripped of control chars and fake `<system>`/`<assistant>`/`<tool_call>` tags, then wrapped inside `<untrusted_business_documents>` data-only delimiters.
- **Zero-Trust Tool Authorization:** Even when the LLM extracts a `booking_id` or `customer_id`, Spring Boot re-validates both `business_id` and `customer_id` ownership in PostgreSQL.

## 4. Human-in-the-Loop (HITL) Approval Mechanisms

- State-changing actions (`CREATE_BOOKING`, `CANCEL_BOOKING`) pause at the `approval_gate` when `require_booking_approval = true`.
- The execution state is checkpointed to `agent_checkpoints`, a persistent expiring `agent_approvals` row (`PENDING`, 30 min TTL) is stored, and execution only resumes after explicit customer or staff confirmation.
- Resumed booking calls carry deterministic SHA-256 `idempotency_key` values so duplicate clicks or retried webhooks never double-book.

## 5. Document Upload Security

- Strict extension allowlist (`.pdf`, `.docx`, `.txt`) and 10 MB size limit.
- **Magic-byte verification:** Rejects executables or spoofed binaries disguised as PDF (`%PDF-`), DOCX (`PK\x03\x04`), or TXT (null-byte scan).
- **Path-traversal protection:** Filenames sanitized (`sanitizeFilename`) and storage paths normalized & checked with `Path.startsWith(tenantDir)`.

## 6. Abuse Prevention, Logging & Privacy

- Sliding-window `RateLimitFilter` enforces per-client limits on `/api/public/**` and `/api/v1/auth/**` (HTTP `429` with `Retry-After`).
- Structured JSON logs in `ai-service` automatically redact `Bearer` tokens, passwords, secrets, `AIza...`, and `sk-...` API keys.
- Immutable `audit_logs` capture actor type, actor ID, action, resource, tenant, timestamp, and outcome (`SUCCESS` / `FAILURE` / `DENIED`).
