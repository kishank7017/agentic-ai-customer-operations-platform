# Database Schema & ER Diagram

PostgreSQL 16 with Flyway migrations (`V1` through `V6`) and optional `pgvector` extension (automatically enabled on `pgvector/pgvector:pg16`, with graceful NumPy cosine fallback on vanilla PostgreSQL 16).

## Migrations

| Version | File | Description |
|---------|------|-------------|
| V1 | `V1__init_core_tables.sql` | `businesses`, `users`, `business_members`, `business_settings`, `customers` |
| V2 | `V2__add_rooms_and_bookings.sql` | `rooms` (optimistic locking `version`), `bookings` |
| V3 | `V3__add_support_tickets.sql` | `support_tickets` |
| V4 | `V4__add_conversations_and_messages.sql` | `conversations`, `messages` |
| V5 | `V5__add_audit_logs.sql` | Immutable `audit_logs` |
| V6 | `V6__platform_expansion.sql` | `knowledge_documents`, `document_chunks` (`tsvector` + conditional `vector(1536)`), `agent_executions`, `agent_checkpoints`, `agent_approvals`, booking `idempotency_key`, widget `public_id` & chatbot config |

## Entity-Relationship Diagram

```mermaid
erDiagram
    businesses ||--o{ business_members : has
    users ||--o{ business_members : joins
    businesses ||--|| business_settings : configures
    businesses ||--o{ customers : owns
    businesses ||--o{ rooms : offers
    businesses ||--o{ bookings : tracks
    rooms ||--o{ bookings : reserves
    customers ||--o{ bookings : makes
    businesses ||--o{ support_tickets : manages
    customers ||--o{ support_tickets : files
    businesses ||--o{ conversations : hosts
    customers ||--o{ conversations : starts
    conversations ||--o{ messages : contains
    businesses ||--o{ audit_logs : records
    businesses ||--o{ knowledge_documents : uploads
    knowledge_documents ||--o{ document_chunks : splits_into
    businesses ||--o{ agent_executions : tracks
    conversations ||--o{ agent_executions : runs
    businesses ||--o{ agent_checkpoints : persists
    businesses ||--o{ agent_approvals : awaits
    conversations ||--o{ agent_approvals : pauses
```

## Concurrency & Integrity Guarantees

- **Double-booking prevention:** `BookingService.createBookingCore` acquires a PostgreSQL `PESSIMISTIC_WRITE` row lock (`SELECT ... FOR UPDATE`) on the target `rooms` row before summing overlapping `CONFIRMED` bookings inside the transaction.
- **Idempotency:** Partial unique index `idx_bookings_business_idempotency` on `(business_id, idempotency_key) WHERE idempotency_key IS NOT NULL`.
- **Hybrid RAG indexing:** GIN index on generated `search_tsv` column (`to_tsvector('english', coalesce(heading, '') || ' ' || content)`) plus conditional `vector(1536)` column for native pgvector cosine distance (`<=>`).
- **Tenant scoping:** Every domain table carries a non-null `business_id` foreign key with leading tenant-prefixed indexes.
