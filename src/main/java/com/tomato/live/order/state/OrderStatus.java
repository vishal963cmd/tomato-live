package com.tomato.live.order.state;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

public enum OrderStatus {
    PENDING_PAYMENT,
    PLACED,
    ACCEPTED,
    READY,
    PICKED_UP,
    DELIVERED,
    CANCELLED;

    private static final Map<OrderStatus, Set<OrderStatus>> TRANSITIONS =
            Map.of(
                    PENDING_PAYMENT, EnumSet.of(PLACED, CANCELLED),
                    PLACED, EnumSet.of(ACCEPTED, CANCELLED),
                    ACCEPTED, EnumSet.of(READY, CANCELLED),
                    READY, EnumSet.of(PICKED_UP, CANCELLED),
                    PICKED_UP, EnumSet.of(DELIVERED),
                    DELIVERED, EnumSet.noneOf(OrderStatus.class),
                    CANCELLED, EnumSet.noneOf(OrderStatus.class));

    public boolean canTransitionTo(OrderStatus next) {
        return next != null && TRANSITIONS.get(this).contains(next);
    }

    public void requireTransitionTo(OrderStatus next) {
        if (!canTransitionTo(next)) {
            throw new InvalidTransition(this, next);
        }
    }

    public static final class InvalidTransition extends IllegalStateException {
        public InvalidTransition(OrderStatus current, OrderStatus next) {
            super("Illegal order transition: " + current + " -> " + next);
        }
    }
}
