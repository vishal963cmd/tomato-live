ALTER TABLE refund_requests ADD COLUMN gateway_reference VARCHAR(200);
ALTER TABLE refund_requests ADD COLUMN failure_code VARCHAR(100);
ALTER TABLE refund_requests ADD COLUMN gateway_changed_at TIMESTAMPTZ;
CREATE UNIQUE INDEX refund_gateway_reference_idx ON refund_requests(gateway_reference)
    WHERE gateway_reference IS NOT NULL;
CREATE TABLE refund_settlement_events (
    id UUID PRIMARY KEY,
    refund_id UUID NOT NULL REFERENCES refund_requests(id),
    gateway_reference VARCHAR(200) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('REQUESTED', 'SUCCEEDED', 'FAILED')),
    failure_code VARCHAR(100),
    provider_changed_at TIMESTAMPTZ,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX refund_settlement_events_refund_idx ON refund_settlement_events(refund_id, recorded_at);
