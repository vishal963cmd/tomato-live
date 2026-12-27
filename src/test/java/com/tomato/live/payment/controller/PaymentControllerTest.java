package com.tomato.live.payment.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.service.OrderService;
import com.tomato.live.order.state.OrderStatus;
import com.tomato.live.payment.service.PaymentGateway;
import com.tomato.live.payment.service.PaymentReconciler;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

class PaymentControllerTest {
    @Test
    void enforcesOrderOwnershipForStatusInitiateAndSync() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        OrderEntity order =
                new OrderEntity(orderId, owner, UUID.randomUUID(), new BigDecimal("199.00"));
        OrderService orderService = ownedOrderService(owner, order);

        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("gateway", (PaymentGateway) (id, amt, cur) -> null);
        beans.addBean("reconciler", (PaymentReconciler) id -> "SUCCEEDED");
        PaymentController controller =
                new PaymentController(
                        orderService,
                        new JdbcTemplate(),
                        beans.getBeanProvider(PaymentGateway.class),
                        beans.getBeanProvider(PaymentReconciler.class),
                        "INR");

        Authentication strangerAuth = new UsernamePasswordAuthenticationToken(stranger.toString(), null);
        assertThrows(IllegalArgumentException.class, () -> controller.status(orderId, strangerAuth));
        assertThrows(
                IllegalArgumentException.class, () -> controller.initiate(orderId, strangerAuth));
        assertThrows(IllegalArgumentException.class, () -> controller.sync(orderId, strangerAuth));
    }

    @Test
    void returns503WhenGatewayOrReconcilerUnconfiguredAndDelegatesWhenConfigured() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        OrderEntity order =
                new OrderEntity(orderId, owner, UUID.randomUUID(), new BigDecimal("250.00"));
        OrderService orderService = ownedOrderService(owner, order);
        Authentication ownerAuth = new UsernamePasswordAuthenticationToken(owner.toString(), null);

        StaticListableBeanFactory emptyBeans = new StaticListableBeanFactory();
        PaymentController unconfigured =
                new PaymentController(
                        orderService,
                        new JdbcTemplate(),
                        emptyBeans.getBeanProvider(PaymentGateway.class),
                        emptyBeans.getBeanProvider(PaymentReconciler.class),
                        "INR");

        ResponseStatusException initEx =
                assertThrows(
                        ResponseStatusException.class,
                        () -> unconfigured.initiate(orderId, ownerAuth));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, initEx.getStatusCode());
        ResponseStatusException syncEx =
                assertThrows(
                        ResponseStatusException.class, () -> unconfigured.sync(orderId, ownerAuth));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, syncEx.getStatusCode());

        StaticListableBeanFactory wiredBeans = new StaticListableBeanFactory();
        wiredBeans.addBean(
                "gateway",
                (PaymentGateway)
                        (id, amount, currency) ->
                                new PaymentGateway.InitiationResult(
                                        "PHONEPE",
                                        id.toString(),
                                        "https://sandbox.phonepe.test/" + currency));
        wiredBeans.addBean("reconciler", (PaymentReconciler) id -> "SUCCEEDED");
        JdbcTemplate jdbc =
                new JdbcTemplate() {
                    @Override
                    @SuppressWarnings("unchecked")
                    public <T> List<T> query(
                            String sql, RowMapper<T> rowMapper, Object... args) {
                        return List.of(
                                (T)
                                        new PaymentController.PaymentView(
                                                orderId.toString(),
                                                "SUCCEEDED",
                                                new BigDecimal("250.00"),
                                                "INR",
                                                "OMO-1"));
                    }
                };
        PaymentController wired =
                new PaymentController(
                        orderService,
                        jdbc,
                        wiredBeans.getBeanProvider(PaymentGateway.class),
                        wiredBeans.getBeanProvider(PaymentReconciler.class),
                        "INR");

        var init = wired.initiate(orderId, ownerAuth);
        assertEquals("PHONEPE", init.provider());
        assertEquals("https://sandbox.phonepe.test/INR", init.checkoutUrl());

        var sync = wired.sync(orderId, ownerAuth);
        assertEquals(orderId.toString(), sync.orderId());
        assertEquals("SUCCEEDED", sync.status());

        var view = wired.status(orderId, ownerAuth);
        assertEquals("SUCCEEDED", view.status());
        assertEquals("INR", view.currency());

        order.transition(OrderStatus.PLACED);
        assertThrows(IllegalArgumentException.class, () -> wired.initiate(orderId, ownerAuth));
    }

    private static OrderService ownedOrderService(UUID owner, OrderEntity order) {
        return new OrderService(null, null, null) {
            @Override
            public OrderEntity findOwned(UUID id, UUID user) {
                if (!order.getId().equals(id) || !owner.equals(user)) {
                    throw new IllegalArgumentException("Order not found");
                }
                return order;
            }
        };
    }
}
