-- Support the scheduled recovery scan without changing existing records.
CREATE INDEX orders_ready_dispatch_idx ON orders(id) WHERE status='READY';
CREATE INDEX outbox_ready_published_aggregate_idx ON outbox_events(aggregate_id,published_at)
    WHERE event_type='ORDER_READY' AND status='PUBLISHED';
CREATE INDEX dispatch_offers_unaccepted_expiry_idx ON dispatch_offers(order_id,expires_at)
    WHERE accepted_at IS NULL;
