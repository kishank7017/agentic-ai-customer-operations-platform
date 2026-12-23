# Agentic AI Customer Operations Platform — Architecture

## 1. System Architecture

In a professional SaaS system, you never let the AI talk directly to the database or the user's browser. Instead, your **Spring Boot backend** acts as the central gatekeeper (the "brain" of your business rules), and your **FastAPI AI service** acts as a specialized worker that only handles reasoning, RAG, and LangGraph workflows.

### High-Level Architecture

```text
+-------------------------------------------------------------------+
|                        REACT + TYPESCRIPT                         |
|            (Business Dashboard  &  Website Chat Widget)           |
+---------------------------------+---------------------------------+
                                  | HTTPS (JWT Auth / Widget API Key)
                                  v
+-------------------------------------------------------------------+
|                   SPRING BOOT BACKEND (Java 21)                   |
|  - Auth & RBAC       - Business Rules      - DB Transactions      |
|  - Tenant Isolation  - Booking Engine      - Audit Logging        |
+----------------+----------------+----------------+----------------+
                 |                |                |
        SQL/JPA  |    Cache/Rate  |   Private Net  |  File Uploads
                 |    Limiting    |  (Service Auth)|
                 v                v                v
          +------------+   +------------+   +--------------+
          | PostgreSQL |   |   Redis    |   | S3-Compatible|
          | + pgvector |   | (Cache &   |   |    Object    |
          |            |   |  Job Queue)|   |   Storage    |
          +------------+   +------------+   +--------------+
                 ^                ^                ^
                 | Vector Search  | Worker Queue   | Read Raw PDFs
                 |                |                |
+----------------+----------------+----------------+----------------+
|                 PYTHON AI SERVICE (FastAPI + LangGraph)           |
|  - Agent API           - LangGraph Router    - RAG Service        |
|  - Tool Registry       - Gemini LLM Calls    - Doc Ingestion      |
+-------------------------------------------------------------------+
         |
         | Authenticated HTTP Tool Calls (e.g., Check Availability, Create Booking)
         +------> Calls back into SPRING BOOT BACKEND APIs
```

### How a Single Customer Message Flows (Request Lifecycle)

1. A customer types a message in the **React Chat Widget** (e.g., *"I need a room for two tomorrow"*).
2. **Spring Boot** receives the request, identifies the `business_id` and `conversation_id`, and validates access.
3. **Spring Boot** forwards the validated request to **FastAPI** over a private internal network.
4. **FastAPI** loads the conversation state and passes it to **LangGraph**.
5. **LangGraph** classifies the intent (`knowledge`, `booking`, `support`, or `escalation`) and routes it to the right node.
6. If the node needs live data (like room availability), it executes a **Tool Call** back to an authenticated **Spring Boot API**.
7. **Spring Boot** validates permissions, runs the business logic/database query, and returns the result to **FastAPI**.
8. **LangGraph** generates the final natural-language response (e.g., summarizing the room price and asking for confirmation).
9. **Spring Boot** saves the interaction to PostgreSQL and sends the reply back to the **React Widget**.

> **Golden Rule:** The LLM must **never** decide whether a customer is allowed to book, cancel, or view data. Spring Boot always enforces permissions and business rules.

---

## 2. Service Responsibilities

Do not build two separate business backends in Java and Python. Keep a strict boundary between what each component owns:

| Component | Technology | Primary Responsibilities |
| --- | --- | --- |
| **Frontend** | React + TypeScript | Business admin dashboard, embeddable website chat widget, document uploads, booking management, and analytics views. |
| **Main Backend** | Java 21 + Spring Boot | Authentication, authorization (RBAC), tenant isolation, businesses, users, customers, bookings, support tickets, database transactions, and exposing business APIs. |
| **AI Service** | Python + FastAPI | Internal Agent API, LangGraph workflow orchestration, RAG retrieval service, tool registry (calling Spring Boot), and Gemini LLM integration. |
| **Database & Vectors** | PostgreSQL + `pgvector` | Source of truth for all relational business data (bookings, users, logs) and vector embeddings for knowledge search. |
| **Cache & Queue** | Redis | Fast caching, API rate limiting, and background job queues for asynchronous document ingestion. |
| **File Storage** | S3-Compatible Storage | Storing raw uploaded files (PDFs, policy docs, FAQs) before the background worker chunks and embeds them. |
| **Observability** | OpenTelemetry + LangSmith | Distributed tracing across Java/Python, debugging LangGraph runs, and tracking LLM token costs. |

---

## 3. Database Relationships

Always design your database before writing APIs or LangGraph agents. Your database is organized into **5 core domains**:

### Core Tables by Domain

- **Business & Identity:** `businesses`, `users`, `business_members` (links users to businesses with roles), `business_settings`, `api_credentials`.
- **Customer Communication:** `customers`, `conversations`, `messages`, `conversation_summaries`.
- **Knowledge Management:** `documents`, `document_chunks` (holds text + `pgvector` embeddings), `document_ingestion_jobs` (tracks processing status).
- **Business Operations:** `rooms`, `bookings`, `support_tickets`, `human_escalations`.
- **Agent Operations:** `agent_executions`, `tool_executions`, `approval_requests`, `usage_records` (tokens/costs), `audit_logs`.

### Entity Relationship Diagram (ERD)

```text
USERS (1) --------< (N) BUSINESS_MEMBERS (N) >-------- (1) BUSINESSES
                                                              |
         +-------------------+-----------------+---------------+---------------+
         |                   |                 |                               |
         v (1:N)             v (1:N)           v (1:N)                         v (1:N)
     CUSTOMERS           DOCUMENTS           ROOMS                         BOOKINGS
         |                   |                                                 ^
         | (1:N)             | (1:N)                                           | (1:N)
         v                   v                                                 |
   CONVERSATIONS      DOCUMENT_CHUNKS                     (Customer makes) ----+
        |
         +---------------------------+
         | (1:N)                     | (1:N)
         v                           v
      MESSAGES                AGENT_EXECUTIONS
                                    |
                        +------------+------------+
                        | (1:N)                   | (1:N)
                        v                         v
                 TOOL_EXECUTIONS          APPROVAL_REQUESTS
```

### Mandatory Database Engineering Rules

Implement these rules from day one:

1. **Multi-Tenancy:** Every business-owned table must have a `business_id` column. Enforce tenant filtering in your service and repository layers so Hotel A can never read Hotel B's data.
2. **Identifiers:** Use `UUID` for all externally exposed IDs (never expose auto-incrementing integers like `1, 2, 3`).
3. **Money & Time:** Always store money using `NUMERIC` (never `FLOAT` or `DOUBLE` to avoid rounding errors), and store all timestamps in **UTC** with consistent `created_at` and `updated_at` columns.
4. **Concurrency Control:** Use database transactions and locking (e.g., optimistic locking or row-level locks) for bookings and cancellations. If two customers try to book the last room at the exact same millisecond, PostgreSQL must guarantee only one succeeds—never rely on the AI to prevent double-bookings.
5. **Indexing & Auditing:** Add database indexes to all foreign keys and frequently queried columns (especially `business_id`), and log all sensitive actions in `audit_logs`.

---

## 4. Internal Service-to-Service Authentication

Your FastAPI service should **never** be exposed to the public internet. Only Spring Boot should be able to talk to FastAPI, and only FastAPI should be able to call Spring Boot's internal tool endpoints.

### How to Secure Communication Between Services

1. **Private Network Isolation:** Run Spring Boot, FastAPI, PostgreSQL, and Redis inside the same private Docker network (and later a private VPC in the cloud). Only expose Spring Boot's port (e.g., `8080`) to the outside world; keep FastAPI's port (e.g., `8000`) internal-only.

2. **Short-Lived Service Tokens (or HMAC Signatures):**
   - **Recommended for V1 (Simple & Strong):** Use a **Service-to-Service JWT** signed with a shared secret (or asymmetric public/private keys) that expires in **60–300 seconds**, or sign every request using an **HMAC-SHA256 signature** header (`X-Service-Signature` + `X-Timestamp`) to prevent replay attacks.
   - Include a `service_name` (e.g., `spring-backend` or `fastapi-agent`) and strict **authorization scopes** (e.g., `scope: ["booking:read", "booking:write"]`) inside the token.

3. **Never Trust Client-Supplied IDs:** Even when FastAPI calls Spring Boot to execute a booking tool, Spring Boot must validate that the `conversation_id` and `customer_id` actually belong to the authenticated `business_id` in the database.

4. **Defensive Guardrails:** Enforce strict **HTTP timeouts** (e.g., 15–30 seconds for LLM calls, 5 seconds for booking APIs) and **request-size limits** on both services so a hanging LLM call or oversized payload cannot crash your backend.