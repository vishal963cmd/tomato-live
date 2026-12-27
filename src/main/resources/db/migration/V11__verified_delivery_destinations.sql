-- Populated only by a trusted destination verification integration.
CREATE TABLE verified_delivery_destinations (
    order_id UUID PRIMARY KEY REFERENCES orders(id),
    latitude DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    verification_source VARCHAR(200) NOT NULL CHECK (length(trim(verification_source)) > 0),
    verified_at TIMESTAMPTZ NOT NULL
);
