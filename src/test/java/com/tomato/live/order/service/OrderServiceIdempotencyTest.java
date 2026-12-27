package com.tomato.live.order.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.restaurant.repository.MenuItemRepository;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

class OrderServiceIdempotencyTest {
    @Test
    void matchingRetryReturnsTheOriginalOrderAfterTakingTheTransactionLock() {
        UUID customer = UUID.randomUUID();
        UUID restaurant = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        UUID existingOrderId = UUID.randomUUID();
        var line = new OrderService.Line(item, 2);
        String fingerprint = OrderRequestFingerprint.create(restaurant, List.of(line));
        RecordingJdbcTemplate jdbc = new RecordingJdbcTemplate(existingOrderId, fingerprint);
        OrderEntity existing =
                new OrderEntity(
                        existingOrderId, customer, restaurant, new java.math.BigDecimal("12.00"));
        AtomicInteger repositoryReads = new AtomicInteger();
        OrderRepository orders =
                proxy(
                        OrderRepository.class,
                        (method, args) -> {
                            if (method.getName().equals("findById")) {
                                repositoryReads.incrementAndGet();
                                return Optional.of(existing);
                            }
                            throw new AssertionError(
                                    "Unexpected repository call: " + method.getName());
                        });
        MenuItemRepository menu =
                proxy(
                        MenuItemRepository.class,
                        (method, args) -> {
                            throw new AssertionError("Menu should not be read for a replay");
                        });

        OrderEntity replay =
                new OrderService(orders, menu, jdbc)
                        .create(customer, restaurant, List.of(line), "same-key");

        assertEquals(existingOrderId, replay.getId());
        assertEquals(1, repositoryReads.get());
        assertEquals(1, jdbc.advisoryLockCalls.get());
    }

    @Test
    void reusingAKeyWithDifferentNewPayloadIsRejected() {
        UUID customer = UUID.randomUUID();
        UUID restaurant = UUID.randomUUID();
        UUID item = UUID.randomUUID();
        String priorFingerprint =
                OrderRequestFingerprint.create(restaurant, List.of(new OrderService.Line(item, 1)));
        RecordingJdbcTemplate jdbc = new RecordingJdbcTemplate(UUID.randomUUID(), priorFingerprint);
        OrderRepository orders =
                proxy(
                        OrderRepository.class,
                        (method, args) -> {
                            throw new AssertionError("Mismatched retry must not load an order");
                        });
        MenuItemRepository menu =
                proxy(
                        MenuItemRepository.class,
                        (method, args) -> {
                            throw new AssertionError("Mismatched retry must not read menu items");
                        });

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        new OrderService(orders, menu, jdbc)
                                .create(
                                        customer,
                                        restaurant,
                                        List.of(new OrderService.Line(item, 2)),
                                        "same-key"));
        assertEquals(1, jdbc.advisoryLockCalls.get());
    }

    private <T> T proxy(
            Class<T> type,
            java.util.function.BiFunction<java.lang.reflect.Method, Object[], Object> action) {
        return type.cast(
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (ignored, method, args) ->
                                action.apply(method, args == null ? new Object[0] : args)));
    }

    private static final class RecordingJdbcTemplate extends JdbcTemplate {
        private final UUID orderId;
        private final String fingerprint;
        private final AtomicInteger advisoryLockCalls = new AtomicInteger();

        private RecordingJdbcTemplate(UUID orderId, String fingerprint) {
            this.orderId = orderId;
            this.fingerprint = fingerprint;
        }

        @Override
        public <T> T query(String sql, ResultSetExtractor<T> extractor, Object... args)
                throws DataAccessException {
            try {
                if (sql.contains("pg_advisory_xact_lock")) {
                    advisoryLockCalls.incrementAndGet();
                    return extractor.extractData(resultSet(false));
                }
                if (sql.contains("request_hash")) {
                    return extractor.extractData(resultSet(true));
                }
                throw new AssertionError("Unexpected SQL query");
            } catch (SQLException error) {
                throw new IllegalStateException(error);
            }
        }

        private ResultSet resultSet(boolean hasPrior) {
            AtomicInteger cursor = new AtomicInteger();
            return (ResultSet)
                    Proxy.newProxyInstance(
                            ResultSet.class.getClassLoader(),
                            new Class<?>[] {ResultSet.class},
                            (ignored, method, args) -> {
                                if (method.getName().equals("next"))
                                    return hasPrior && cursor.getAndIncrement() == 0;
                                if (method.getName().equals("getString")) {
                                    Object column = args[0];
                                    if (Integer.valueOf(1).equals(column)
                                            || "order_id".equals(column)) return orderId.toString();
                                    if (Integer.valueOf(2).equals(column)
                                            || "request_hash".equals(column)) return fingerprint;
                                }
                                if (method.getName().equals("wasNull")) return false;
                                return null;
                            });
        }
    }
}
