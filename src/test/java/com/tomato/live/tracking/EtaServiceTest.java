package com.tomato.live.tracking;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.tracking.service.EtaService;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

class EtaServiceTest {
    private final FixtureJdbc jdbc = new FixtureJdbc();
    private final EtaService eta = new EtaService(jdbc, 20, 5);

    @Test
    void distanceHandlesIdenticalAndAntipodalPoints() {
        assertEquals(0, EtaService.distance(0, 0, 0, 0), 0.001);
        assertEquals(20015.1, EtaService.distance(0, 0, 0, 180), 0.1);
        assertTrue(EtaService.distance(12.9, 77.5, 13, 77.6) > 10);
    }

    @Test
    void noFreshCoordinatesMeansNoEstimate() {
        var result = eta.estimate(UUID.randomUUID());
        assertFalse(result.available());
        assertNull(result.etaMinutes());
    }

    @Test
    void readyOrderEstimatesPickupOnly() throws Exception {
        jdbc.status = "READY";
        var result = eta.estimate(UUID.randomUUID());
        assertTrue(result.available());
        assertEquals(5, result.etaMinutes());
        assertTrue(result.basis().contains("pickup"));
    }

    @Test
    void pickedUpOrderHasNoDeliveryEstimateWithoutDestination() throws Exception {
        jdbc.status = "PICKED_UP";
        var result = eta.estimate(UUID.randomUUID());
        assertFalse(result.available());
        assertNull(result.etaMinutes());
    }

    @Test
    void pickedUpOrderUsesVerifiedDestination() {
        jdbc.status = "PICKED_UP";
        jdbc.destinationLat = 0.0;
        jdbc.destinationLng = 0.01;
        var result = eta.estimate(UUID.randomUUID());
        assertTrue(result.available());
        assertEquals(9, result.etaMinutes());
        assertTrue(result.basis().contains("delivery"));
    }

    @Test
    void pickedUpOrderUsesCustomerProvidedCoordinates() {
        jdbc.status = "PICKED_UP";
        jdbc.destinationLat = 0.0;
        jdbc.destinationLng = 0.01;
        jdbc.customerDestination = true;
        var result = eta.estimate(UUID.randomUUID());
        assertTrue(result.available());
        assertTrue(result.basis().contains("customer-provided"));
    }

    @Test
    void invalidDestinationDoesNotProduceEstimate() {
        jdbc.status = "PICKED_UP";
        jdbc.destinationLat = Double.NaN;
        jdbc.destinationLng = 10.0;
        var result = eta.estimate(UUID.randomUUID());
        assertFalse(result.available());
        assertNull(result.etaMinutes());
    }

    @Test
    void rejectsNonFiniteConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> new EtaService(jdbc, Double.NaN, 5));
    }

    private static final class FixtureJdbc extends JdbcTemplate {
        private String status;
        private Double destinationLat;
        private Double destinationLng;
        private boolean customerDestination;

        @Override
        public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
            if (status == null) return List.of();
            ResultSet rs =
                    (ResultSet)
                            Proxy.newProxyInstance(
                                    ResultSet.class.getClassLoader(),
                                    new Class<?>[] {ResultSet.class},
                                    (proxy, method, arguments) ->
                                            switch (method.getName()) {
                                                case "getDouble" -> 0.0;
                                                case "getString" -> status;
                                                case "getBoolean" -> customerDestination;
                                                case "getObject" ->
                                                        switch ((Integer) arguments[0]) {
                                                            case 3, 4 -> 0.0;
                                                            case 6 -> destinationLat;
                                                            case 7 -> destinationLng;
                                                            default ->
                                                                    throw new UnsupportedOperationException();
                                                        };
                                                default ->
                                                        throw new UnsupportedOperationException(
                                                                method.getName());
                                            });
            try {
                return List.of(mapper.mapRow(rs, 0));
            } catch (SQLException failure) {
                throw new IllegalStateException(failure);
            }
        }
    }
}
