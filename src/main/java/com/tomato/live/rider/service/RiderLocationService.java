package com.tomato.live.rider.service;

import com.tomato.live.operations.BoundedRetry;

import org.springframework.data.geo.Point;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Service
public class RiderLocationService {
    // Redis GEO cannot encode latitudes beyond this Web Mercator limit.
    private static final double GEO_MAX_LATITUDE = 85.05112878;
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;

    public RiderLocationService(StringRedisTemplate redis, JdbcTemplate jdbc) {
        this.redis = redis;
        this.jdbc = jdbc;
    }

    private record Location(Instant seen, Double lat, Double lng) {}

    @Transactional
    public void update(
            UUID rider, double lat, double lng, double heading, double speed, Instant timestamp) {
        if (!Double.isFinite(lat)
                || !Double.isFinite(lng)
                || lat < -GEO_MAX_LATITUDE
                || lat > GEO_MAX_LATITUDE
                || lng < -180
                || lng > 180) {
            throw new IllegalArgumentException("Coordinates out of range");
        }
        Instant now = Instant.now();
        if (timestamp == null
                || timestamp.isAfter(now.plusSeconds(10))
                || timestamp.isBefore(now.minusSeconds(30))) {
            throw new IllegalArgumentException("Location timestamp is stale or in the future");
        }
        if (!Double.isFinite(heading)
                || !Double.isFinite(speed)
                || speed < 0
                || speed > 160
                || heading < 0
                || heading >= 360) {
            throw new IllegalArgumentException("Invalid heading or speed");
        }
        // PostgreSQL timestamps have microsecond precision. Serialize updates for this rider.
        Instant observed = timestamp.truncatedTo(ChronoUnit.MICROS);
        Location previous =
                jdbc.query(
                        """
                        select last_seen_at, ST_Y(location::geometry), ST_X(location::geometry)
                        from riders where id=? for update
                        """,
                        rs -> {
                            if (!rs.next()) throw new IllegalArgumentException("Rider not found");
                            Timestamp seen = rs.getTimestamp(1);
                            return new Location(
                                    seen == null ? null : seen.toInstant(),
                                    rs.getObject(2, Double.class),
                                    rs.getObject(3, Double.class));
                        },
                        rider);
        if (previous.seen() != null && !observed.isAfter(previous.seen())) {
            if (observed.equals(previous.seen())
                    && java.util.Objects.equals(previous.lat(), lat)
                    && java.util.Objects.equals(previous.lng(), lng)) return;
            throw new IllegalArgumentException(
                    "Location timestamp must be newer than the last update");
        }
        Boolean accepted =
                redis.opsForValue().setIfAbsent("rider:ping:" + rider, "1", Duration.ofSeconds(2));
        if (!Boolean.TRUE.equals(accepted))
            throw new IllegalArgumentException("Location update received too frequently");
        jdbc.update(
                "update riders set"
                    + " last_seen_at=?,location=ST_SetSRID(ST_MakePoint(?,?),4326)::geography where"
                    + " id=?",
                Timestamp.from(observed),
                lng,
                lat,
                rider);
        // Repeating GEOADD with the same member and coordinates is idempotent.
        BoundedRetry.once(
                () ->
                        redis.opsForGeo()
                                .add("riders:locations", new Point(lng, lat), rider.toString()),
                failure -> failure instanceof RedisConnectionFailureException);
    }

    public boolean isOnline(Instant lastSeen, Instant now) {
        return lastSeen != null && lastSeen.isAfter(now.minusSeconds(60));
    }

    public record CurrentLocation(Double lat, Double lng, Instant lastSeenAt, boolean online) {}

    public CurrentLocation current(UUID rider) {
        Instant now = Instant.now();
        return jdbc.query(
                        """
                        select last_seen_at, ST_Y(location::geometry), ST_X(location::geometry)
                        from riders where id=?
                        """,
                        (rs, n) -> {
                            Timestamp ts = rs.getTimestamp(1);
                            Instant seen = ts == null ? null : ts.toInstant();
                            return new CurrentLocation(
                                    rs.getObject(2, Double.class),
                                    rs.getObject(3, Double.class),
                                    seen,
                                    isOnline(seen, now));
                        },
                        rider)
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Rider not found"));
    }
}
