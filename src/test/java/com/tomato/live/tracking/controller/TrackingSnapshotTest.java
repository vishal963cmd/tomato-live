package com.tomato.live.tracking.controller;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.tracking.service.EtaService;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class TrackingSnapshotTest {
    private final UUID orderId = UUID.randomUUID();
    private final OrderEntity order =
            new OrderEntity(orderId, UUID.randomUUID(), UUID.randomUUID(), BigDecimal.TEN);

    @Test
    void snapshotUsesTheOrderChangeTimeAcrossPolls() {
        var controller = controller(List.of(), new EtaService.Estimate(false, null, "unavailable"));
        String changedAt = order.getUpdatedAt().toString();
        assertEquals(changedAt, controller.snapshot(order).get("updatedAt"));
        assertEquals(changedAt, controller.snapshot(order).get("updatedAt"));
    }

    private OrderTrackingController controller(
            List<Map<String, Object>> locations, EtaService.Estimate estimate) {
        JdbcTemplate jdbc =
                new JdbcTemplate() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                        assertEquals(orderId, args[0]);
                        return (List<T>) locations;
                    }
                };
        EtaService eta =
                new EtaService(jdbc, 20, 5) {
                    @Override
                    public Estimate estimate(UUID id) {
                        assertEquals(orderId, id);
                        return estimate;
                    }
                };
        return new OrderTrackingController(null, jdbc, null, eta, 900, new SimpleMeterRegistry());
    }

    @Test
    void snapshotIncludesCurrentLocationAndEstimate() {
        var location = Map.<String, Object>of("riderId", "rider", "lat", 12.0, "lng", 77.0);
        var snapshot =
                controller(List.of(location), new EtaService.Estimate(true, 8, "straight-line"))
                        .snapshot(order);
        assertEquals(orderId.toString(), snapshot.get("orderId"));
        assertEquals("PENDING_PAYMENT", snapshot.get("status"));
        assertEquals(location.get("lat"), snapshot.get("lat"));
        assertEquals(location.get("lng"), snapshot.get("lng"));
        assertEquals(true, snapshot.get("etaAvailable"));
        assertEquals(8, snapshot.get("etaMinutes"));
    }

    @Test
    void snapshotDoesNotInventMissingLocationOrEta() {
        var snapshot =
                controller(List.of(), new EtaService.Estimate(false, null, "unavailable"))
                        .snapshot(order);
        assertFalse(snapshot.containsKey("lat"));
        assertFalse(snapshot.containsKey("lng"));
        assertEquals(false, snapshot.get("etaAvailable"));
        assertNull(snapshot.get("etaMinutes"));
        assertEquals("unavailable", snapshot.get("etaBasis"));
    }
}
