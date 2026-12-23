-- V6: Platform Expansion (Knowledge/RAG, Agent Executions, Checkpoints, HITL Approvals, Idempotency, Widget/Chatbot Config)

-- 1. Extend business_settings with chatbot & public widget routing config
ALTER TABLE business_settings
    ADD COLUMN IF NOT EXISTS public_id UUID UNIQUE DEFAULT gen_random_uuid(),
    ADD COLUMN IF NOT EXISTS bot_name VARCHAR(120) NOT NULL DEFAULT 'AI Concierge',
    ADD COLUMN IF NOT EXISTS bot_instructions TEXT,
    ADD COLUMN IF NOT EXISTS llm_provider VARCHAR(40) NOT NULL DEFAULT 'gemini',
    ADD COLUMN IF NOT EXISTS llm_model VARCHAR(100) NOT NULL DEFAULT 'gemini-2.5-flash',
    ADD COLUMN IF NOT EXISTS temperature NUMERIC(3, 2) NOT NULL DEFAULT 0.20,
    ADD COLUMN IF NOT EXISTS escalation_email VARCHAR(255),
    ADD COLUMN IF NOT EXISTS require_booking_approval BOOLEAN NOT NULL DEFAULT TRUE;

UPDATE business_settings SET public_id = gen_random_uuid() WHERE public_id IS NULL;
ALTER TABLE business_settings ALTER COLUMN public_id SET NOT NULL;

CREATE INDEX IF NOT EXISTS idx_business_settings_public_id ON business_settings(public_id);

-- 2. Add idempotency_key to bookings to prevent duplicate bookings on retries
ALTER TABLE bookings
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128);

CREATE UNIQUE INDEX IF NOT EXISTS idx_bookings_business_idempotency
    ON bookings(business_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

-- 3. Extend conversations with memory summary, intent, channel, and latest execution ID
ALTER TABLE conversations
    ADD COLUMN IF NOT EXISTS summary TEXT,
    ADD COLUMN IF NOT EXISTS last_intent VARCHAR(50),
    ADD COLUMN IF NOT EXISTS channel VARCHAR(30) NOT NULL DEFAULT 'DASHBOARD',
    ADD COLUMN IF NOT EXISTS latest_execution_id VARCHAR(128);

-- 4. Knowledge Documents (PDF, DOCX, TXT metadata & ingestion lifecycle)
CREATE TABLE IF NOT EXISTS knowledge_documents (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(150) NOT NULL,
    file_size_bytes BIGINT NOT NULL CHECK (file_size_bytes >= 0),
    storage_key VARCHAR(500) NOT NULL,
    checksum_sha256 VARCHAR(64) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING', -- PENDING, PROCESSING, COMPLETED, FAILED
    chunk_count INT NOT NULL DEFAULT 0,
    chunking_strategy VARCHAR(40) NOT NULL DEFAULT 'recursive',
    error_message TEXT,
    uploaded_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_knowledge_docs_business_id ON knowledge_documents(business_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_knowledge_docs_status ON knowledge_documents(business_id, status);

-- 5. Document Chunks (Hybrid full-text search + vector embedding storage)
CREATE TABLE IF NOT EXISTS document_chunks (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id UUID NOT NULL REFERENCES knowledge_documents(id) ON DELETE CASCADE,
    business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    chunk_index INT NOT NULL,
    heading VARCHAR(255),
    content TEXT NOT NULL,
    token_count INT NOT NULL DEFAULT 0,
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    embedding_values DOUBLE PRECISION[],
    search_tsv tsvector GENERATED ALWAYS AS (
        to_tsvector('english', coalesce(heading, '') || ' ' || content)
    ) STORED,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (document_id, chunk_index)
);

CREATE INDEX IF NOT EXISTS idx_document_chunks_business_id ON document_chunks(business_id);
CREATE INDEX IF NOT EXISTS idx_document_chunks_document_id ON document_chunks(document_id);
CREATE INDEX IF NOT EXISTS idx_document_chunks_search_tsv ON document_chunks USING GIN (search_tsv);

-- Enable native pgvector column when pgvector extension is available (Docker/prod)
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_available_extensions WHERE name = 'vector') THEN
        CREATE EXTENSION IF NOT EXISTS vector;
        ALTER TABLE document_chunks ADD COLUMN IF NOT EXISTS embedding vector(1536);
    END IF;
END
$$;

-- 6. Agent Executions (Observability, token usage, cost, tool telemetry)
CREATE TABLE IF NOT EXISTS agent_executions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    execution_id VARCHAR(128) NOT NULL UNIQUE,
    request_id VARCHAR(128),
    business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    conversation_id UUID REFERENCES conversations(id) ON DELETE SET NULL,
    customer_id UUID REFERENCES customers(id) ON DELETE SET NULL,
    intent VARCHAR(50),
    status VARCHAR(30) NOT NULL DEFAULT 'RUNNING', -- RUNNING, PAUSED_APPROVAL, COMPLETED, FAILED, INTERRUPTED
    provider VARCHAR(40),
    model VARCHAR(100),
    prompt_tokens INT NOT NULL DEFAULT 0,
    completion_tokens INT NOT NULL DEFAULT 0,
    total_tokens INT NOT NULL DEFAULT 0,
    estimated_cost_usd NUMERIC(12, 6) NOT NULL DEFAULT 0.000000,
    latency_ms INT NOT NULL DEFAULT 0,
    tool_calls_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    citations_json JSONB NOT NULL DEFAULT '[]'::jsonb,
    error_reason TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_executions_business_id ON agent_executions(business_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_executions_conversation_id ON agent_executions(conversation_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_executions_status ON agent_executions(business_id, status);

-- 7. Agent Checkpoints (Durable state for recovery & HITL pause/resume)
CREATE TABLE IF NOT EXISTS agent_checkpoints (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    execution_id VARCHAR(128) NOT NULL,
    business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    conversation_id UUID REFERENCES conversations(id) ON DELETE CASCADE,
    node_name VARCHAR(100) NOT NULL,
    state_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_checkpoints_execution_id ON agent_checkpoints(execution_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_checkpoints_business_id ON agent_checkpoints(business_id);

-- 8. Human-in-the-Loop Approvals (Persistent pause/confirm/resume workflow)
CREATE TABLE IF NOT EXISTS agent_approvals (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    execution_id VARCHAR(128) NOT NULL,
    business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
    conversation_id UUID REFERENCES conversations(id) ON DELETE CASCADE,
    customer_id UUID REFERENCES customers(id) ON DELETE SET NULL,
    action_type VARCHAR(60) NOT NULL, -- CREATE_BOOKING, CANCEL_BOOKING
    summary TEXT NOT NULL,
    payload_json JSONB NOT NULL DEFAULT '{}'::jsonb,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING', -- PENDING, APPROVED, REJECTED, EXPIRED
    decision_note TEXT,
    decided_by_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
    decided_by_customer_id UUID REFERENCES customers(id) ON DELETE SET NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_approvals_business_status ON agent_approvals(business_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_agent_approvals_execution_id ON agent_approvals(execution_id);
CREATE INDEX IF NOT EXISTS idx_agent_approvals_conversation_id ON agent_approvals(conversation_id);
