package com.tomato.live.common;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.order.state.OrderStatus;

import org.junit.jupiter.api.Test;

class OrderTransitionErrorTest {
    @Test
    void mapsIllegalTransitionToConflict() {
        var failure =
                assertThrows(
                        OrderStatus.InvalidTransition.class,
                        () -> OrderStatus.PLACED.requireTransitionTo(OrderStatus.DELIVERED));
        var response = new ApiExceptionHandler().invalidTransition(failure);
        assertEquals(409, response.getStatusCode().value());
        assertEquals("INVALID_ORDER_TRANSITION", response.getBody().errorCode());
    }
}
