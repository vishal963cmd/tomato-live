package com.tomato.live.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

class OrderRequestFingerprintTest {
    @Test
    void lineOrderDoesNotChangeTheCanonicalFingerprint() {
        UUID restaurant = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        String original =
                OrderRequestFingerprint.create(
                        restaurant,
                        List.of(new OrderService.Line(first, 2), new OrderService.Line(second, 1)));
        String reordered =
                OrderRequestFingerprint.create(
                        restaurant,
                        List.of(new OrderService.Line(second, 1), new OrderService.Line(first, 2)));

        assertEquals(original, reordered);
        assertEquals(
                original,
                OrderRequestFingerprint.create(
                        restaurant,
                        List.of(new OrderService.Line(first, 2), new OrderService.Line(second, 1)),
                        null,
                        null),
                "omitting destination must preserve fingerprints used before V12");
        assertEquals(64, original.length());
    }

    @Test
    void restaurantItemAndQuantityChangesChangeTheFingerprint() {
        UUID restaurant = UUID.randomUUID();
        UUID otherRestaurant = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        String original =
                OrderRequestFingerprint.create(restaurant, List.of(new OrderService.Line(item, 1)));

        assertNotEquals(
                original,
                OrderRequestFingerprint.create(
                        otherRestaurant, List.of(new OrderService.Line(item, 1))));
        assertNotEquals(
                original,
                OrderRequestFingerprint.create(
                        restaurant, List.of(new OrderService.Line(item, 2))));
        assertNotEquals(
                original,
                OrderRequestFingerprint.create(
                        restaurant, List.of(new OrderService.Line(item, 1)), 0.0, 0.0));
        assertNotEquals(
                OrderRequestFingerprint.create(
                        restaurant, List.of(new OrderService.Line(item, 1)), 0.0, 1.0),
                OrderRequestFingerprint.create(
                        restaurant, List.of(new OrderService.Line(item, 1)), 0.0, 2.0));
    }

    @Test
    void missingOrInvalidLinesAreRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> OrderRequestFingerprint.create(UUID.randomUUID(), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        OrderRequestFingerprint.create(
                                UUID.randomUUID(),
                                java.util.Arrays.asList((OrderService.Line) null)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        OrderRequestFingerprint.create(
                                UUID.randomUUID(),
                                List.of(new OrderService.Line(UUID.randomUUID(), 0))));
    }

    @Test
    void invalidCoordinatePairsAreRejected() {
        UUID restaurant = UUID.randomUUID();
        var line = List.of(new OrderService.Line(UUID.randomUUID(), 1));
        assertThrows(
                IllegalArgumentException.class,
                () -> OrderRequestFingerprint.create(restaurant, line, 1.0, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> OrderRequestFingerprint.create(restaurant, line, 91.0, 1.0));
        assertThrows(
                IllegalArgumentException.class,
                () -> OrderRequestFingerprint.create(restaurant, line, 0.0, Double.NaN));
    }
}
