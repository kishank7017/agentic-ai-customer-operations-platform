-- Immutable Audit Trail for Business & Security Operations
CREATE TABLE audit_logs (
                            id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                            business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
                            actor_type VARCHAR(30) NOT NULL,          -- USER, CUSTOMER, AI_AGENT, SYSTEM
                            actor_id UUID,                            -- user_id or customer_id (null for SYSTEM)
                            action VARCHAR(100) NOT NULL,             -- e.g., CREATE_BOOKING, CANCEL_BOOKING, UPDATE_BUSINESS
                            resource_type VARCHAR(50),                -- e.g., BOOKING, ROOM, TICKET, BUSINESS
                            resource_id UUID,                         -- ID of the affected record
                            result VARCHAR(20) NOT NULL,              -- SUCCESS, FAILURE, DENIED
                            details TEXT,                             -- Optional context (never store passwords or secrets)
                            created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Indexes for fast tenant-isolated audit queries
CREATE INDEX idx_audit_logs_business_id ON audit_logs(business_id, created_at DESC);
CREATE INDEX idx_audit_logs_actor ON audit_logs(business_id, actor_id);
CREATE INDEX idx_audit_logs_action ON audit_logs(business_id, action);