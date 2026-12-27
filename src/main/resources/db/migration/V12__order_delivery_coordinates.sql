-- Customer-supplied destination coordinates are optional for compatibility with existing clients.
-- Historical V11 destination rows remain readable and no existing coordinates are changed.
ALTER TABLE orders ADD COLUMN delivery_latitude DOUBLE PRECISION;
ALTER TABLE orders ADD COLUMN delivery_longitude DOUBLE PRECISION;
ALTER TABLE orders ADD CONSTRAINT orders_delivery_coordinates_pair
    CHECK ((delivery_latitude IS NULL) = (delivery_longitude IS NULL));
ALTER TABLE orders ADD CONSTRAINT orders_delivery_latitude_range
    CHECK (delivery_latitude IS NULL OR delivery_latitude BETWEEN -90 AND 90);
ALTER TABLE orders ADD CONSTRAINT orders_delivery_longitude_range
    CHECK (delivery_longitude IS NULL OR delivery_longitude BETWEEN -180 AND 180);
