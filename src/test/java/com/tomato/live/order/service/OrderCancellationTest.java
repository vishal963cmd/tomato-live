package com.tomato.live.order.service;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.order.state.OrderStatus;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

class OrderCancellationTest {
    @Test
    void pendingOrderCanBeCancelledAndRecorded() {
        UUID customer = UUID.randomUUID();
        var order = new OrderEntity(UUID.randomUUID(), customer, UUID.randomUUID(), BigDecimal.ONE);
        var history = new RecordingJdbc();
        var service = service(order, history);
        assertEquals(
                OrderStatus.CANCELLED,
                service.change(order.getId(), customer, OrderStatus.CANCELLED, "CUSTOMER")
                        .getStatus());
        assertEquals(1, history.writes);
    }

    @Test
    void paidOrderCannotBeCancelledThroughStatusChange() {
        UUID restaurant = UUID.randomUUID();
        var order =
                new OrderEntity(UUID.randomUUID(), UUID.randomUUID(), restaurant, BigDecimal.ONE);
        order.transition(OrderStatus.PLACED);
        var history = new RecordingJdbc();
        var service = service(order, history);
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        service.change(
                                order.getId(), restaurant, OrderStatus.CANCELLED, "RESTAURANT"));
        assertEquals(OrderStatus.PLACED, order.getStatus());
        assertEquals(0, history.writes);
    }

    private static OrderService service(OrderEntity order, JdbcTemplate jdbc) {
        var repository =
                (OrderRepository)
                        Proxy.newProxyInstance(
                                OrderRepository.class.getClassLoader(),
                                new Class<?>[] {OrderRepository.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "findById", "findByIdAndCustomerId" ->
                                                    Optional.of(order);
                                            default ->
                                                    throw new UnsupportedOperationException(
                                                            method.getName());
                                        });
        return new OrderService(repository, null, jdbc);
    }

    private static class RecordingJdbc extends JdbcTemplate {
        int writes;

        @Override
        public int update(String sql, Object... args) {
            writes++;
            return 1;
        }
    }
}
