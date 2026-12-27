package com.tomato.live.order.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

final class OrderRequestFingerprint {
    private OrderRequestFingerprint() {}

    static String create(UUID restaurantId, List<OrderService.Line> lines) {
        return create(restaurantId, lines, null, null);
    }

    static String create(
            UUID restaurantId,
            List<OrderService.Line> lines,
            Double deliveryLat,
            Double deliveryLng) {
        if (restaurantId == null || lines == null || lines.isEmpty()) {
            throw new IllegalArgumentException("Restaurant and order items are required");
        }
        if ((deliveryLat == null) != (deliveryLng == null)
                || deliveryLat != null
                        && (!Double.isFinite(deliveryLat)
                                || deliveryLat < -90
                                || deliveryLat > 90
                                || !Double.isFinite(deliveryLng)
                                || deliveryLng < -180
                                || deliveryLng > 180)) {
            throw new IllegalArgumentException(
                    "Delivery coordinates must be a valid latitude/longitude pair");
        }
        if (lines.stream()
                .anyMatch(
                        line ->
                                line == null
                                        || line.menuItemId() == null
                                        || line.quantity() < 1
                                        || line.quantity() > 50)) {
            throw new IllegalArgumentException("Invalid order item");
        }
        StringBuilder canonical = new StringBuilder(restaurantId.toString());
        if (deliveryLat != null)
            canonical.append("\ndelivery:").append(deliveryLat).append(':').append(deliveryLng);
        lines.stream()
                .sorted(Comparator.comparing(line -> line.menuItemId().toString()))
                .forEach(
                        line -> {
                            canonical
                                    .append('\n')
                                    .append(line.menuItemId())
                                    .append(':')
                                    .append(line.quantity());
                        });
        try {
            byte[] digest =
                    MessageDigest.getInstance("SHA-256")
                            .digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }
}
