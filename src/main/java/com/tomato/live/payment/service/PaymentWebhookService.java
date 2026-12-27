package com.tomato.live.payment.service;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;

@Service
public class PaymentWebhookService {
    public enum Outcome {
        PROCESSED,
        DUPLICATE,
        FAILED
    }

    public record Event(String id, String type, Data data) {}

    public record Data(
            UUID order_id,
            BigDecimal amount,
            String currency,
            String payment_id,
            String failure_code) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public PaymentWebhookService(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public Outcome process(byte[] raw) {
        final Event event;
        try {
            event = json.readValue(raw, Event.class);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Invalid payment event JSON");
        }
        validate(event);
        if (eventExists(event.id())) return Outcome.DUPLICATE;

        PaymentOrder order =
                jdbc.query(
                        """
                        select o.status, o.total, p.id as payment_id, p.status as payment_status,
                               p.amount as payment_amount, p.currency as payment_currency,
                               p.gateway_reference
                        from orders o left join payments p on p.order_id=o.id
                        where o.id=? for update of o
                        """,
                        rs ->
                                rs.next()
                                        ? new PaymentOrder(
                                                rs.getString("status"),
                                                rs.getBigDecimal("total"),
                                                (UUID) rs.getObject("payment_id"),
                                                rs.getString("payment_status"),
                                                rs.getBigDecimal("payment_amount"),
                                                rs.getString("payment_currency"),
                                                rs.getString("gateway_reference"))
                                        : null,
                        event.data().order_id());
        if (order == null) throw new IllegalArgumentException("Order not found");
        // The order lock serializes concurrent deliveries. Recheck after acquiring it.
        if (eventExists(event.id())) return Outcome.DUPLICATE;
        if (!"PENDING_PAYMENT".equals(order.status()))
            throw new IllegalArgumentException("Order is not awaiting payment");
        if (order.total().compareTo(event.data().amount()) != 0)
            throw new IllegalArgumentException("Payment amount mismatch");

        String currency = normalizeCurrency(event.data().currency());
        if (order.paymentId() != null && !currency.equals(order.paymentCurrency().trim()))
            throw new IllegalArgumentException("Payment currency mismatch");
        String reference = normalizeReference(event.data().payment_id());
        if (order.gatewayReference() != null
                && reference != null
                && !order.gatewayReference().equals(reference))
            throw new IllegalArgumentException("Payment reference mismatch");
        if (order.paymentId() != null && !"FAILED".equals(order.paymentStatus()))
            throw new IllegalArgumentException("Payment is not eligible for another result");

        jdbc.update("insert into webhook_events(event_id) values(?)", event.id());
        boolean failed = "payment.failed".equals(event.type());
        UUID paymentId = order.paymentId() == null ? UUID.randomUUID() : order.paymentId();
        String status = failed ? "FAILED" : "SUCCEEDED";
        if (order.paymentId() == null) {
            jdbc.update(
                    """
                    insert into payments(id,order_id,amount,status,currency,gateway_reference)
                    values(?,?,?,?,?,?)
                    """,
                    paymentId,
                    event.data().order_id(),
                    event.data().amount(),
                    status,
                    currency,
                    reference);
        } else {
            jdbc.update(
                    """
                    update payments set status=?, gateway_reference=coalesce(?,gateway_reference)
                    where id=? and status='FAILED'
                    """,
                    status,
                    reference,
                    paymentId);
        }
        jdbc.update(
                """
                insert into payment_events(event_id,payment_id,event_type,amount,currency,gateway_reference,failure_code)
                values(?,?,?,?,?,?,?)
                """,
                event.id(),
                paymentId,
                event.type(),
                event.data().amount(),
                currency,
                reference,
                failed ? boundedFailureCode(event.data().failure_code()) : null);

        if (failed) return Outcome.FAILED;
        int changed =
                jdbc.update(
                        "update orders set status='PLACED',version=version+1,updated_at=now() where"
                            + " id=? and status='PENDING_PAYMENT'",
                        event.data().order_id());
        if (changed != 1) throw new IllegalArgumentException("Order is not awaiting payment");
        jdbc.update(
                "insert into order_status_history(id,order_id,status) values(?,?,'PLACED')",
                UUID.randomUUID(),
                event.data().order_id());
        return Outcome.PROCESSED;
    }

    private boolean eventExists(String id) {
        Integer count =
                jdbc.queryForObject(
                        "select count(*) from webhook_events where event_id=?", Integer.class, id);
        return count != null && count > 0;
    }

    private void validate(Event event) {
        if (event == null
                || event.id() == null
                || event.id().isBlank()
                || event.id().length() > 200
                || event.data() == null
                || event.data().order_id() == null
                || event.data().amount() == null
                || event.data().amount().signum() < 0
                || event.data().amount().scale() > 2)
            throw new IllegalArgumentException("Invalid payment event");
        if (!"payment.succeeded".equals(event.type()) && !"payment.failed".equals(event.type()))
            throw new IllegalArgumentException("Unsupported payment event type");
    }

    private String normalizeCurrency(String currency) {
        String normalized =
                currency == null || currency.isBlank()
                        ? "USD"
                        : currency.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z]{3}"))
            throw new IllegalArgumentException("Invalid payment currency");
        return normalized;
    }

    private String normalizeReference(String reference) {
        if (reference == null || reference.isBlank()) return null;
        String normalized = reference.trim();
        if (normalized.length() > 200)
            throw new IllegalArgumentException("Invalid payment reference");
        return normalized;
    }

    private String boundedFailureCode(String failureCode) {
        if (failureCode == null || failureCode.isBlank()) return null;
        String normalized = failureCode.trim();
        if (!normalized.matches("[A-Za-z0-9_.-]{1,100}"))
            throw new IllegalArgumentException("Invalid failure code");
        return normalized;
    }

    private record PaymentOrder(
            String status,
            BigDecimal total,
            UUID paymentId,
            String paymentStatus,
            BigDecimal paymentAmount,
            String paymentCurrency,
            String gatewayReference) {}
}
