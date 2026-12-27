package com.tomato.live.payment.controller;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.service.OrderService;
import com.tomato.live.order.state.OrderStatus;
import com.tomato.live.payment.service.PaymentGateway;
import com.tomato.live.payment.service.PaymentReconciler;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/orders/{id}/payment")
public class PaymentController {
    private final OrderService orders;
    private final JdbcTemplate jdbc;
    private final ObjectProvider<PaymentGateway> gateway;
    private final ObjectProvider<PaymentReconciler> reconciler;
    private final String defaultCurrency;

    public PaymentController(
            OrderService orders,
            JdbcTemplate jdbc,
            ObjectProvider<PaymentGateway> gateway,
            ObjectProvider<PaymentReconciler> reconciler,
            @Value("${app.payment.currency:INR}") String defaultCurrency) {
        this.orders = orders;
        this.jdbc = jdbc;
        this.gateway = gateway;
        this.reconciler = reconciler;
        this.defaultCurrency = defaultCurrency;
    }

    public record PaymentView(
            String orderId,
            String status,
            BigDecimal amount,
            String currency,
            String gatewayReference) {}

    @GetMapping
    public PaymentView status(@PathVariable UUID id, Authentication authentication) {
        UUID customer = UUID.fromString(authentication.getName());
        orders.findOwned(id, customer);
        var rows =
                jdbc.query(
                        """
                        select status, amount, currency, gateway_reference
                        from payments where order_id=?
                        """,
                        (rs, n) ->
                                new PaymentView(
                                        id.toString(),
                                        rs.getString("status"),
                                        rs.getBigDecimal("amount"),
                                        rs.getString("currency").trim(),
                                        rs.getString("gateway_reference")),
                        id);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment not found");
        }
        return rows.getFirst();
    }

    @PostMapping("/initiate")
    public PaymentGateway.InitiationResult initiate(
            @PathVariable UUID id, Authentication authentication) {
        UUID customer = UUID.fromString(authentication.getName());
        OrderEntity order = orders.findOwned(id, customer);
        if (order.getStatus() != OrderStatus.PENDING_PAYMENT) {
            throw new IllegalArgumentException("Order is not awaiting payment");
        }
        PaymentGateway configured = gateway.getIfAvailable();
        if (configured == null) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "External payment gateway is not configured");
        }
        return configured.initiate(order.getId(), order.getTotal(), defaultCurrency);
    }

    public record SyncResult(String orderId, String status) {}

    @PostMapping("/sync")
    public SyncResult sync(@PathVariable UUID id, Authentication authentication) {
        UUID customer = UUID.fromString(authentication.getName());
        orders.findOwned(id, customer);
        PaymentReconciler configured = reconciler.getIfAvailable();
        if (configured == null) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE, "External payment gateway is not configured");
        }
        return new SyncResult(id.toString(), configured.reconcile(id));
    }
}
