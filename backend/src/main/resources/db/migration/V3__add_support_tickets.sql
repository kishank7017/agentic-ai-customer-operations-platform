-- Support Tickets (Customer Complaints & Issues)
CREATE TABLE support_tickets (
                                 id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                                 business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
                                 customer_id UUID NOT NULL REFERENCES customers(id) ON DELETE RESTRICT,
                                 assigned_to_user_id UUID REFERENCES users(id) ON DELETE SET NULL,
                                 subject VARCHAR(255) NOT NULL,
                                 description TEXT NOT NULL,
                                 status VARCHAR(30) NOT NULL DEFAULT 'OPEN',       -- OPEN, IN_PROGRESS, RESOLVED, CLOSED
                                 priority VARCHAR(20) NOT NULL DEFAULT 'MEDIUM',   -- LOW, MEDIUM, HIGH, URGENT
                                 resolution_notes TEXT,
                                 created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                 updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Indexes for fast tenant-isolated queries, staff assignment, and customer history
CREATE INDEX idx_support_tickets_business_id ON support_tickets(business_id);
CREATE INDEX idx_support_tickets_customer_id ON support_tickets(business_id, customer_id);
CREATE INDEX idx_support_tickets_assigned_to ON support_tickets(business_id, assigned_to_user_id);
CREATE INDEX idx_support_tickets_status ON support_tickets(business_id, status);