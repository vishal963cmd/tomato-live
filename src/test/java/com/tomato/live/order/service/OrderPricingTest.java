package com.tomato.live.order.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

class OrderPricingTest {
    private final UUID item = UUID.randomUUID();

    @Test
    void calculatesFromStoredPrices() {
        assertEquals(
                new BigDecimal("37.02"),
                OrderPricing.total(
                        List.of(new OrderService.Line(item, 3)),
                        Map.of(item, new BigDecimal("12.34"))));
    }

    @Test
    void acceptsMaximumDatabaseAmount() {
        assertEquals(
                new BigDecimal("9999999999.99"),
                OrderPricing.total(
                        List.of(new OrderService.Line(item, 1)),
                        Map.of(item, new BigDecimal("9999999999.99"))));
    }

    @Test
    void rejectsTotalOutsideDatabasePrecision() {
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        OrderPricing.total(
                                List.of(new OrderService.Line(item, 2)),
                                Map.of(item, new BigDecimal("9999999999.99"))));
    }

    @Test
    void rejectsMissingPrice() {
        assertThrows(
                IllegalArgumentException.class,
                () -> OrderPricing.total(List.of(new OrderService.Line(item, 1)), Map.of()));
    }
}
