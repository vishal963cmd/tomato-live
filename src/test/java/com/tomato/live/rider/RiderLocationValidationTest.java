package com.tomato.live.rider;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.rider.controller.RiderLocationController.LocationRequest;
import com.tomato.live.rider.service.RiderLocationService;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

class RiderLocationValidationTest {
    @Test
    void requiresFiniteBoundedCoordinates() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertTrue(
                    validator
                            .validate(new LocationRequest(-85.05112878, 180.0, 0, 0, Instant.now()))
                            .isEmpty());
            assertFalse(
                    validator
                            .validate(new LocationRequest(null, 0.0, 0, 0, Instant.now()))
                            .isEmpty());
            assertFalse(
                    validator
                            .validate(new LocationRequest(0.0, null, 0, 0, Instant.now()))
                            .isEmpty());
            assertFalse(
                    validator
                            .validate(new LocationRequest(90.1, 0.0, 0, 0, Instant.now()))
                            .isEmpty());
            assertFalse(
                    validator
                            .validate(new LocationRequest(0.0, -180.1, 0, 0, Instant.now()))
                            .isEmpty());
        }
        var service = new RiderLocationService(null, null);
        assertThrows(
                IllegalArgumentException.class,
                () -> service.update(UUID.randomUUID(), Double.NaN, 0, 0, 0, Instant.now()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.update(
                                UUID.randomUUID(),
                                0,
                                Double.POSITIVE_INFINITY,
                                0,
                                0,
                                Instant.now()));
    }
}
