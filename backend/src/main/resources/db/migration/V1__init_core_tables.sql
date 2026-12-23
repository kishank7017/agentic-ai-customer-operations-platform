-- 1. Businesses (Tenants)
CREATE TABLE businesses (
                            id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                            name VARCHAR(255) NOT NULL,
                            email VARCHAR(255) NOT NULL UNIQUE,
                            phone VARCHAR(50),
                            address TEXT,
                            timezone VARCHAR(100) NOT NULL DEFAULT 'UTC',
                            created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                            updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 2. Users (Dashboard Owners & Staff)
CREATE TABLE users (
                       id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                       email VARCHAR(255) NOT NULL UNIQUE,
                       password_hash VARCHAR(255) NOT NULL,
                       full_name VARCHAR(255) NOT NULL,
                       is_active BOOLEAN NOT NULL DEFAULT TRUE,
                       created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                       updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 3. Business Members (Links Users to Businesses + Roles)
CREATE TABLE business_members (
                                  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                                  business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
                                  user_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                                  role VARCHAR(50) NOT NULL, -- e.g., OWNER, ADMIN, STAFF
                                  created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                  updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                  UNIQUE (business_id, user_id)
);

-- 4. Business Settings (Per-Business Configuration)
CREATE TABLE business_settings (
                                   id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                                   business_id UUID NOT NULL UNIQUE REFERENCES businesses(id) ON DELETE CASCADE,
                                   welcome_message TEXT,
                                   currency VARCHAR(10) NOT NULL DEFAULT 'INR',
                                   ai_enabled BOOLEAN NOT NULL DEFAULT TRUE,
                                   created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                                   updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- 5. Customers (End Users / Hotel Guests)
CREATE TABLE customers (
                           id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                           business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
                           full_name VARCHAR(255),
                           email VARCHAR(255),
                           phone VARCHAR(50),
                           created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                           updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

-- Indexes for fast tenant-isolated queries
CREATE INDEX idx_business_members_business_id ON business_members(business_id);
CREATE INDEX idx_business_members_user_id ON business_members(user_id);
CREATE INDEX idx_customers_business_id ON customers(business_id);
CREATE INDEX idx_customers_email ON customers(business_id, email);