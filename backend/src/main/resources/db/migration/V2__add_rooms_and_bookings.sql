-- 1. Rooms (Room Types & Inventory per Business)
CREATE TABLE rooms (
                       id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                       business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
                       name VARCHAR(150) NOT NULL,                 -- e.g., "Deluxe Room", "Executive Suite"
                       description TEXT,
                       price_per_night NUMERIC(10, 2) NOT NULL CHECK (price_per_night >= 0),
                       max_guests INT NOT NULL CHECK (max_guests > 0),
                       total_rooms INT NOT NULL CHECK (total_rooms > 0),
                       is_active BOOLEAN NOT NULL DEFAULT TRUE,
                       version BIGINT NOT NULL DEFAULT 0,          -- Optimistic locking version
                       created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                       updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                       UNIQUE (business_id, name)
);

-- 2. Bookings (Reservations)
CREATE TABLE bookings (
                          id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                          business_id UUID NOT NULL REFERENCES businesses(id) ON DELETE CASCADE,
                          room_id UUID NOT NULL REFERENCES rooms(id) ON DELETE RESTRICT,
                          customer_id UUID NOT NULL REFERENCES customers(id) ON DELETE RESTRICT,
                          check_in_date DATE NOT NULL,
                          check_out_date DATE NOT NULL,
                          guest_count INT NOT NULL CHECK (guest_count > 0),
                          rooms_booked INT NOT NULL DEFAULT 1 CHECK (rooms_booked > 0),
                          total_price NUMERIC(10, 2) NOT NULL CHECK (total_price >= 0),
                          status VARCHAR(30) NOT NULL DEFAULT 'CONFIRMED', -- CONFIRMED, CANCELLED
                          cancellation_reason TEXT,
                          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                          updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
                          CHECK (check_out_date > check_in_date)
);

-- Indexes for fast tenant-isolated & date-overlap queries
CREATE INDEX idx_rooms_business_id ON rooms(business_id);
CREATE INDEX idx_bookings_business_id ON bookings(business_id);
CREATE INDEX idx_bookings_room_dates ON bookings(room_id, status, check_in_date, check_out_date);
CREATE INDEX idx_bookings_customer_id ON bookings(business_id, customer_id);