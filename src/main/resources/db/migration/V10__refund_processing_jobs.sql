CREATE TABLE refund_jobs (
    refund_id UUID PRIMARY KEY REFERENCES refund_requests(id),
    state VARCHAR(12) NOT NULL DEFAULT 'PENDING' CHECK (state IN ('PENDING','LEASED','DONE','DEAD')),
    attempts INTEGER NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    lease_token UUID,
    lease_until TIMESTAMPTZ,
    last_error VARCHAR(100),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX refund_jobs_pending_idx ON refund_jobs(next_attempt_at) WHERE state IN ('PENDING','LEASED');
CREATE TABLE refund_job_events (
    id UUID PRIMARY KEY,
    refund_id UUID NOT NULL REFERENCES refund_requests(id),
    outcome VARCHAR(20) NOT NULL,
    detail VARCHAR(100),
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
INSERT INTO refund_jobs(refund_id) SELECT id FROM refund_requests WHERE status='REQUESTED';
