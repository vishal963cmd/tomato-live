-- Additive indexes for bounded maintenance and dispatch lookups.
CREATE INDEX outbox_published_retention_idx ON outbox_events(published_at, id)
    WHERE status='PUBLISHED' AND event_type='ORDER_READY';
CREATE INDEX rider_locations_retention_idx ON rider_locations(recorded_at, id);
CREATE INDEX rider_assignments_rider_idx ON rider_assignments(rider_id, order_id);
CREATE INDEX dispatch_offers_rider_pending_idx ON dispatch_offers(rider_id, expires_at)
    WHERE accepted_at IS NULL;
CREATE INDEX orders_restaurant_ready_idx ON orders(restaurant_id, id) WHERE status='READY';
