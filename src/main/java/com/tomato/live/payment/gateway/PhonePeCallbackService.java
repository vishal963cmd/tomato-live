package com.tomato.live.payment.gateway;

import com.phonepe.sdk.pg.common.models.response.CallbackData;
import com.phonepe.sdk.pg.common.models.response.CallbackResponse;
import com.phonepe.sdk.pg.common.models.response.OrderStatusResponse;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import com.tomato.live.payment.service.PaymentReconciler;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@ConditionalOnProperty(prefix = "app.phonepe", name = "enabled", havingValue = "true")
public class PhonePeCallbackService implements PaymentReconciler {

    private final StandardCheckoutClient client;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final Counter processed;
    private final Counter duplicate;
    private final Counter failed;

    public PhonePeCallbackService(
            StandardCheckoutClient client,
            JdbcTemplate jdbc) {
        this(client, jdbc, new SimpleMeterRegistry(), (TransactionTemplate) null);
    }

    public PhonePeCallbackService(
            StandardCheckoutClient client,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager) {
        this(
                client,
                jdbc,
                new SimpleMeterRegistry(),
                transactionManager == null ? null : new TransactionTemplate(transactionManager));
    }

    @Autowired
    public PhonePeCallbackService(
            StandardCheckoutClient client,
            JdbcTemplate jdbc,
            MeterRegistry metrics,
            PlatformTransactionManager transactionManager) {
        this(
                client,
                jdbc,
                metrics,
                transactionManager == null ? null : new TransactionTemplate(transactionManager));
    }

    private PhonePeCallbackService(
            StandardCheckoutClient client,
            JdbcTemplate jdbc,
            MeterRegistry metrics,
            TransactionTemplate transactions) {
        this.client = client;
        this.jdbc = jdbc;
        this.transactions = transactions;
        this.processed = metrics.counter("tomato.payments.processed");
        this.duplicate = metrics.counter("tomato.payments.duplicate");
        this.failed = metrics.counter("tomato.payments.failed");
    }

    public String process(CallbackResponse callback) {
        CallbackData payload = callback == null ? null : callback.getPayload();
        String merchantOrderId =
                payload == null
                        ? null
                        : (payload.getMerchantOrderId() != null
                                        && !payload.getMerchantOrderId().isBlank()
                                ? payload.getMerchantOrderId()
                                : payload.getOrderId());

        UUID orderId;
        try {
            if (merchantOrderId == null || merchantOrderId.isBlank()) {
                throw new IllegalArgumentException("Missing PhonePe merchant order ID");
            }
            orderId = UUID.fromString(merchantOrderId);
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid PhonePe merchant order ID");
        }

        // Never trust the browser redirect as proof of payment.
        return reconcile(orderId);
    }

    @Override
    public String reconcile(UUID orderId) {
        String merchantOrderId = orderId.toString();
        // External HTTP status check runs outside any database transaction or row lock.
        OrderStatusResponse statusResponse = client.getOrderStatus(merchantOrderId);
        String state = statusResponse == null ? null : statusResponse.getState();

        if (!"COMPLETED".equalsIgnoreCase(state)
                && !"FAILED".equalsIgnoreCase(state)) {
            return "PENDING";
        }

        return inTransaction(() -> applyPaymentOutcome(orderId, merchantOrderId, statusResponse));
    }

    private String applyPaymentOutcome(
            UUID orderId, String merchantOrderId, OrderStatusResponse statusResponse) {
        String state = statusResponse.getState();
        boolean completed = "COMPLETED".equalsIgnoreCase(state);

        var order = jdbc.query(
                """
                SELECT o.status, o.total, p.id AS payment_id, p.status AS payment_status
                FROM orders o
                LEFT JOIN payments p ON p.order_id = o.id
                WHERE o.id = ?
                FOR UPDATE OF o
                """,
                rs -> rs.next()
                        ? new OrderData(
                        rs.getString("status"),
                        rs.getBigDecimal("total"),
                        (UUID) rs.getObject("payment_id"),
                        rs.getString("payment_status"))
                        : null,
                orderId
        );

        if (order == null) {
            throw new IllegalArgumentException("Order not found");
        }

        String eventId = "PHONEPE:" + merchantOrderId + ":" + state.toUpperCase();

        Integer existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM webhook_events WHERE event_id = ?",
                Integer.class,
                eventId
        );

        if (existing != null && existing > 0) {
            duplicate.increment();
            return "DUPLICATE";
        }

        if (!"PENDING_PAYMENT".equals(order.status())) {
            throw new IllegalArgumentException("Order is not awaiting payment");
        }

        long expectedPaise =
                order.total()
                        .setScale(2, RoundingMode.UNNECESSARY)
                        .movePointRight(2)
                        .longValueExact();
        if (statusResponse.getAmount() != expectedPaise) {
            throw new IllegalArgumentException("Payment amount mismatch");
        }

        if (order.paymentId() != null && !"FAILED".equals(order.paymentStatus())) {
            throw new IllegalArgumentException("Payment is not eligible for another result");
        }

        UUID paymentId = order.paymentId() == null ? UUID.randomUUID() : order.paymentId();
        String paymentStatus = completed ? "SUCCEEDED" : "FAILED";
        String eventType = completed ? "payment.succeeded" : "payment.failed";
        String gatewayRef =
                statusResponse.getOrderId() != null && !statusResponse.getOrderId().isBlank()
                        ? statusResponse.getOrderId()
                        : merchantOrderId;

        jdbc.update(
                "INSERT INTO webhook_events(event_id) VALUES (?)",
                eventId
        );

        if (order.paymentId() == null) {
            jdbc.update(
                    """
                    INSERT INTO payments
                        (id, order_id, amount, status, currency, gateway_reference)
                    VALUES (?, ?, ?, ?, 'INR', ?)
                    """,
                    paymentId,
                    orderId,
                    order.total(),
                    paymentStatus,
                    gatewayRef
            );
        } else {
            jdbc.update(
                    """
                    UPDATE payments
                    SET status = ?, gateway_reference = ?
                    WHERE id = ? AND status = 'FAILED'
                    """,
                    paymentStatus,
                    gatewayRef,
                    paymentId
            );
        }

        jdbc.update(
                """
                INSERT INTO payment_events
                    (event_id, payment_id, event_type, amount, currency,
                     gateway_reference, failure_code)
                VALUES (?, ?, ?, ?, 'INR', ?, ?)
                """,
                eventId,
                paymentId,
                eventType,
                order.total(),
                gatewayRef,
                completed ? null : "PHONEPE_PAYMENT_FAILED"
        );

        if (completed) {
            int changed = jdbc.update(
                    """
                    UPDATE orders
                    SET status = 'PLACED',
                        version = version + 1,
                        updated_at = now()
                    WHERE id = ?
                      AND status = 'PENDING_PAYMENT'
                    """,
                    orderId
            );

            if (changed != 1) {
                throw new IllegalStateException("Could not update order status");
            }

            jdbc.update(
                    """
                    INSERT INTO order_status_history(id, order_id, status)
                    VALUES (?, ?, 'PLACED')
                    """,
                    UUID.randomUUID(),
                    orderId
            );
            processed.increment();
        } else {
            failed.increment();
        }

        return paymentStatus;
    }

    private <T> T inTransaction(Supplier<T> work) {
        if (transactions == null) {
            return work.get();
        }
        return transactions.execute(status -> work.get());
    }

    private record OrderData(
            String status, BigDecimal total, UUID paymentId, String paymentStatus) {}
}
