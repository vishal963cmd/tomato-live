ALTER TABLE payments ADD COLUMN currency CHAR(3) NOT NULL DEFAULT 'USD';
ALTER TABLE payments ADD COLUMN gateway_reference VARCHAR(200);

CREATE TABLE payment_events (
    event_id VARCHAR(200) PRIMARY KEY REFERENCES webhook_events(event_id),
    payment_id UUID NOT NULL REFERENCES payments(id),
    event_type VARCHAR(40) NOT NULL CHECK (event_type IN ('payment.succeeded', 'payment.failed')),
    amount NUMERIC(12,2) NOT NULL CHECK (amount >= 0),
    currency CHAR(3) NOT NULL,
    gateway_reference VARCHAR(200),
    failure_code VARCHAR(100),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX payment_events_payment_time_idx ON payment_events(payment_id, occurred_at DESC);

CREATE TABLE refund_requests (
    id UUID PRIMARY KEY,
    payment_id UUID NOT NULL REFERENCES payments(id),
    requested_by UUID NOT NULL REFERENCES users(id),
    amount NUMERIC(12,2) NOT NULL CHECK (amount > 0),
    currency CHAR(3) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    idempotency_key VARCHAR(200) NOT NULL UNIQUE,
    status VARCHAR(20) NOT NULL DEFAULT 'REQUESTED'
        CHECK (status IN ('REQUESTED', 'SUCCEEDED', 'FAILED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX refund_requests_payment_idx ON refund_requests(payment_id, created_at);
