package com.tomato.live.tracking.service;

import com.tomato.live.operations.BoundedRetry;
import com.tomato.live.order.state.OrderStatus;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.UUID;

@Service
public class EtaService {
    private final JdbcTemplate jdbc;
    private final double speedKmh;
    private final int bufferMinutes;

    public EtaService(
            JdbcTemplate jdbc,
            @Value("${app.eta.average-speed-kmh:20}") double speedKmh,
            @Value("${app.eta.buffer-minutes:5}") int bufferMinutes) {
        if (!Double.isFinite(speedKmh) || speedKmh <= 0 || bufferMinutes < 0) {
            throw new IllegalArgumentException("Invalid ETA configuration");
        }
        this.jdbc = jdbc;
        this.speedKmh = speedKmh;
        this.bufferMinutes = bufferMinutes;
    }

    public record Estimate(boolean available, Integer etaMinutes, String basis) {}

    public Estimate estimate(UUID order) {
        var points =
                BoundedRetry.once(
                        () ->
                                jdbc.query(
                                        """
                                        select ST_Y(r.location::geometry) rider_lat, ST_X(r.location::geometry) rider_lng,
                                               ST_Y(s.location::geometry) rest_lat, ST_X(s.location::geometry) rest_lng, o.status,
                                               coalesce(o.delivery_latitude,d.latitude) destination_lat,
                                               coalesce(o.delivery_longitude,d.longitude) destination_lng,
                                               (o.delivery_latitude is not null) customer_destination
                                        from orders o join rider_assignments a on a.order_id=o.id
                                        join riders r on r.id=a.rider_id join restaurants s on s.id=o.restaurant_id
                                        left join verified_delivery_destinations d on d.order_id=o.id
                                          and d.verified_at<=now() and d.verified_at>=now()-interval '24 hours'
                                        where o.id=? and r.last_seen_at>now()-interval '60 seconds'
                                          and r.location is not null
                                        """,
                                        (rs, row) ->
                                                new PickupPoint(
                                                        rs.getDouble(1),
                                                        rs.getDouble(2),
                                                        rs.getObject(3, Double.class),
                                                        rs.getObject(4, Double.class),
                                                        OrderStatus.valueOf(rs.getString(5)),
                                                        rs.getObject(6, Double.class),
                                                        rs.getObject(7, Double.class),
                                                        rs.getBoolean(8)),
                                        order),
                        failure ->
                                !TransactionSynchronizationManager.isActualTransactionActive()
                                        && (failure instanceof CannotGetJdbcConnectionException
                                                || failure instanceof QueryTimeoutException));
        if (points.isEmpty()) {
            return new Estimate(false, null, "Fresh rider and restaurant coordinates unavailable");
        }
        PickupPoint point = points.getFirst();
        if (point.status() == OrderStatus.PICKED_UP) {
            if (!coordinatesValid(point.riderLat(), point.riderLng())
                    || point.destinationLat() == null
                    || point.destinationLng() == null
                    || !coordinatesValid(point.destinationLat(), point.destinationLng())) {
                return new Estimate(
                        false,
                        null,
                        "Verified delivery destination or rider coordinates unavailable");
            }
            String destinationBasis =
                    point.customerDestination()
                            ? "customer-provided delivery coordinates"
                            : "legacy verified destination coordinates";
            return estimateBetween(
                    point.riderLat(),
                    point.riderLng(),
                    point.destinationLat(),
                    point.destinationLng(),
                    0,
                    "Estimated delivery time using "
                            + destinationBasis
                            + " and straight-line distance");
        }
        if (point.status() != OrderStatus.PLACED
                        && point.status() != OrderStatus.ACCEPTED
                        && point.status() != OrderStatus.READY
                || point.restaurantLat() == null
                || point.restaurantLng() == null
                || !coordinatesValid(point.riderLat(), point.riderLng())
                || !coordinatesValid(point.restaurantLat(), point.restaurantLng())) {
            return new Estimate(
                    false,
                    null,
                    "Delivery destination unavailable or order no longer awaiting pickup");
        }
        int prep = point.status() == OrderStatus.READY ? 0 : 10;
        return estimateBetween(
                point.riderLat(),
                point.riderLng(),
                point.restaurantLat(),
                point.restaurantLng(),
                prep,
                "Estimated time to pickup at restaurant, using straight-line distance and a buffer;"
                    + " not delivery time");
    }

    private Estimate estimateBetween(
            double lat, double lng, double targetLat, double targetLng, int prep, String basis) {
        double minutes =
                Math.ceil(distance(lat, lng, targetLat, targetLng) / speedKmh * 60)
                        + prep
                        + (double) bufferMinutes;
        if (!Double.isFinite(minutes) || minutes > Integer.MAX_VALUE) {
            return new Estimate(false, null, "Travel estimate exceeds supported range");
        }
        return new Estimate(true, Math.max(1, (int) minutes), basis);
    }

    private boolean coordinatesValid(double lat, double lng) {
        return Double.isFinite(lat)
                && Double.isFinite(lng)
                && lat >= -90
                && lat <= 90
                && lng >= -180
                && lng <= 180;
    }

    private record PickupPoint(
            double riderLat,
            double riderLng,
            Double restaurantLat,
            Double restaurantLng,
            OrderStatus status,
            Double destinationLat,
            Double destinationLng,
            boolean customerDestination) {}

    public static double distance(double a, double b, double c, double d) {
        double lat1 = Math.toRadians(a), lat2 = Math.toRadians(c);
        double dl = Math.toRadians(c - a), dn = Math.toRadians(d - b);
        double x =
                Math.sin(dl / 2) * Math.sin(dl / 2)
                        + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dn / 2) * Math.sin(dn / 2);
        x = Math.max(0, Math.min(1, x));
        return 6371 * 2 * Math.atan2(Math.sqrt(x), Math.sqrt(1 - x));
    }
}
