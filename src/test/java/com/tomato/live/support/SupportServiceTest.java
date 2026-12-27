package com.tomato.live.support;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.state.OrderStatus;
import com.tomato.live.support.service.SupportOrderReader;
import com.tomato.live.support.service.SupportService;
import com.tomato.live.tracking.service.EtaService;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

class SupportServiceTest {
    @Test
    void answersWithStoredStatusWhenEstimateIsUnavailable() {
        UUID customer = UUID.randomUUID(), id = UUID.randomUUID();
        OrderEntity order =
                new OrderEntity(id, customer, UUID.randomUUID(), new BigDecimal("9.00"));
        order.transition(OrderStatus.PLACED);
        order.transition(OrderStatus.ACCEPTED);
        order.transition(OrderStatus.READY);
        SupportOrderReader reader =
                reader(
                        (requested, owner) -> {
                            assertEquals(id, requested);
                            assertEquals(customer, owner);
                            return order;
                        },
                        owner -> {
                            throw new AssertionError("latest lookup must not happen");
                        });
        EtaService eta = estimateFor(id, new EtaService.Estimate(false, null, "No fresh location"));
        var answer =
                new SupportService(reader, (status, question) -> "RIDER_ASSIGNMENT", eta)
                        .ask(customer, "Where is order " + id + "?");
        assertEquals("READY", answer.status());
        assertNull(answer.eta());
        assertTrue(answer.answer().contains("ETA is unavailable"));
    }

    @Test
    void includesAvailableEstimateAndItsBasis() {
        UUID customer = UUID.randomUUID(), id = UUID.randomUUID();
        var order = new OrderEntity(id, customer, UUID.randomUUID(), BigDecimal.ONE);
        EtaService eta =
                estimateFor(id, new EtaService.Estimate(true, 7, "Estimated time to pickup"));
        var answer =
                new SupportService(
                                reader((requested, owner) -> order, owner -> Optional.empty()),
                                (status, question) -> "UNKNOWN",
                                eta)
                        .ask(customer, "Where is " + id + "?");
        assertEquals("7 min (Estimated time to pickup)", answer.eta());
        assertTrue(answer.answer().contains(answer.eta()));
    }

    @Test
    void asksForIdWhenThereIsNoActiveOrder() {
        EtaService eta =
                new EtaService(null, 20, 5) {
                    @Override
                    public Estimate estimate(UUID order) {
                        throw new AssertionError("estimate must not happen");
                    }
                };
        var answer =
                new SupportService(
                                reader(
                                        (id, customer) -> {
                                            throw new AssertionError(
                                                    "explicit lookup must not happen");
                                        },
                                        customer -> Optional.empty()),
                                (status, question) -> "UNKNOWN",
                                eta)
                        .ask(UUID.randomUUID(), "Where is my order?");
        assertNull(answer.status());
        assertNull(answer.orderId());
        assertTrue(answer.answer().contains("No active order"));
    }

    @Test
    void resolvesAnOrderQuestionWithoutAnId() {
        UUID customer = UUID.randomUUID(), id = UUID.randomUUID();
        var order = new OrderEntity(id, customer, UUID.randomUUID(), BigDecimal.ONE);
        order.transition(OrderStatus.PLACED);
        var reader =
                reader(
                        (requested, owner) -> {
                            throw new AssertionError("explicit lookup must not happen");
                        },
                        owner -> {
                            assertEquals(customer, owner);
                            return Optional.of(order);
                        });
        var answer =
                new SupportService(
                                reader,
                                (status, question) -> "UNKNOWN",
                                estimateFor(
                                        id, new EtaService.Estimate(false, null, "Unavailable")))
                        .ask(customer, "Why is my order late?");
        assertEquals(id.toString(), answer.orderId());
        assertEquals("PLACED", answer.status());
        assertTrue(answer.answer().contains("most recent active order"));
        assertEquals(
                id.toString(),
                new SupportService(
                                reader,
                                (status, question) -> "UNKNOWN",
                                estimateFor(
                                        id, new EtaService.Estimate(false, null, "Unavailable")))
                        .ask(customer, "Why is it late?")
                        .orderId());
    }

    private static SupportOrderReader reader(
            BiFunction<UUID, UUID, OrderEntity> explicit,
            Function<UUID, Optional<OrderEntity>> latest) {
        return new SupportOrderReader() {
            public OrderEntity findOwned(UUID id, UUID customer) {
                return explicit.apply(id, customer);
            }

            public Optional<OrderEntity> latestActive(UUID customer) {
                return latest.apply(customer);
            }
        };
    }

    private static EtaService estimateFor(UUID expected, EtaService.Estimate estimate) {
        return new EtaService(null, 20, 5) {
            @Override
            public Estimate estimate(UUID order) {
                assertEquals(expected, order);
                return estimate;
            }
        };
    }
}
