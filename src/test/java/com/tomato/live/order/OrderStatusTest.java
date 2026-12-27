package com.tomato.live.order;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.order.state.OrderStatus;

import org.junit.jupiter.api.Test;

class OrderStatusTest {
    @Test
    void allowsOnlyPrimaryLifecycleTransitions() {
        assertTrue(OrderStatus.PENDING_PAYMENT.canTransitionTo(OrderStatus.PLACED));
        assertTrue(OrderStatus.PLACED.canTransitionTo(OrderStatus.ACCEPTED));
        assertTrue(OrderStatus.ACCEPTED.canTransitionTo(OrderStatus.READY));
        assertTrue(OrderStatus.READY.canTransitionTo(OrderStatus.PICKED_UP));
        assertTrue(OrderStatus.PICKED_UP.canTransitionTo(OrderStatus.DELIVERED));
    }

    @Test
    void rejectsSkippingAndTerminalTransitions() {
        assertFalse(OrderStatus.PENDING_PAYMENT.canTransitionTo(OrderStatus.READY));
        assertFalse(OrderStatus.DELIVERED.canTransitionTo(OrderStatus.CANCELLED));
        assertFalse(OrderStatus.CANCELLED.canTransitionTo(OrderStatus.PLACED));
        assertThrows(
                IllegalStateException.class,
                () -> OrderStatus.PLACED.requireTransitionTo(OrderStatus.DELIVERED));
    }
}
