-- 1. Conversations (Chat Sessions)
CREATE TABLE conversations (
                               id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                               business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
                               customer_id UUID NOT NULL REFERENCES customers(id) ON DELETE RESTRICT,
                               status VARCHAR(30) NOT NULL DEFAULT 'OPEN', -- OPEN, ESCALATED, HUMAN_TAKEOVER, CLOSED
                               assigned_staff_id UUID REFERENCES users(id) ON DELETE SET NULL,
                               created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                               updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. Messages (Individual Chat Turns)
CREATE TABLE messages (
                          id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                          conversation_id UUID NOT NULL REFERENCES conversations(id) ON DELETE CASCADE,
                          business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
                          sender_type VARCHAR(20) NOT NULL, -- CUSTOMER, AI, STAFF
                          sender_id UUID,                   -- customer_id for CUSTOMER, user_id for STAFF, null for AI
                          content TEXT NOT NULL,
                          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Indexes for fast tenant-isolated lookups and chronological message history
CREATE INDEX idx_conversations_business_id ON conversations(business_id);
CREATE INDEX idx_conversations_customer_id ON conversations(business_id, customer_id);
CREATE INDEX idx_conversations_status ON conversations(business_id, status);
CREATE INDEX idx_messages_conversation_id ON messages(conversation_id, created_at ASC);
CREATE INDEX idx_messages_business_id ON messages(business_id);