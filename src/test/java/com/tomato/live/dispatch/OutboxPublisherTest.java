package com.tomato.live.dispatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tomato.live.dispatch.outbox.OutboxPublisher;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;

/**
 * Publisher state-machine tests. PostgreSQL locking and broker delivery require the integration
 * suite.
 */
class OutboxPublisherTest {
    @Test
    void replacementPublisherRetriesPendingEventAndDoesNotRepublishConfirmedEvent() {
        EventStore store = new EventStore(0);
        Broker broker = new Broker(Outcome.NACK);

        new OutboxPublisher(store, broker).publishBatch();
        assertEquals("PENDING", store.status);
        assertEquals("publisher nack", store.error);
        assertEquals(1, store.attempts);

        broker.outcome = Outcome.ACK;
        var replacement = new OutboxPublisher(store, broker);
        replacement.publishBatch();
        replacement.publishBatch();
        assertEquals("PUBLISHED", store.status);
        assertEquals(2, store.attempts);
        assertEquals(2, broker.sends);
    }

    @Test
    void returnedMessageAndTransportFailureRemainPending() {
        EventStore store = new EventStore(0);
        Broker broker = new Broker(Outcome.RETURNED);
        new OutboxPublisher(store, broker).publishBatch();
        assertEquals("PENDING", store.status);
        assertEquals("unroutable message", store.error);

        broker.outcome = Outcome.FAILURE;
        new OutboxPublisher(store, broker).publishBatch();
        assertEquals("PENDING", store.status);
        assertEquals("IllegalStateException", store.error);
        assertEquals(2, store.attempts);
    }

    @Test
    void exhaustedAttemptsMoveToDeadState() {
        EventStore store = new EventStore(9);
        new OutboxPublisher(store, new Broker(Outcome.NACK)).publishBatch();
        assertEquals("DEAD", store.status);
        assertEquals(10, store.attempts);
    }

    @Test
    void interruptedPublisherPreservesInterruptAndLeavesEventPending() {
        EventStore store = new EventStore(0);
        try {
            Thread.currentThread().interrupt();
            new OutboxPublisher(store, new Broker(Outcome.NO_CONFIRM)).publishBatch();
            assertTrue(Thread.currentThread().isInterrupted());
            assertEquals("PENDING", store.status);
            assertEquals("InterruptedException", store.error);
        } finally {
            Thread.interrupted();
        }
    }

    private enum Outcome {
        ACK,
        NACK,
        RETURNED,
        FAILURE,
        NO_CONFIRM
    }

    private static class Broker extends RabbitTemplate {
        private Outcome outcome;
        private int sends;

        Broker(Outcome outcome) {
            this.outcome = outcome;
        }

        @Override
        public void convertAndSend(
                String exchange,
                String routingKey,
                Object object,
                MessagePostProcessor processor,
                CorrelationData correlation) {
            sends++;
            switch (outcome) {
                case ACK ->
                        correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
                case NACK ->
                        correlation
                                .getFuture()
                                .complete(new CorrelationData.Confirm(false, "nack"));
                case RETURNED -> {
                    correlation.setReturned(
                            new ReturnedMessage(
                                    new Message(new byte[0], new MessageProperties()),
                                    312,
                                    "NO_ROUTE",
                                    exchange,
                                    routingKey));
                    correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
                }
                case FAILURE -> throw new IllegalStateException("transport unavailable");
                case NO_CONFIRM -> {}
            }
        }
    }

    private static class EventStore extends JdbcTemplate {
        private final UUID id = UUID.randomUUID();
        private final UUID aggregate = UUID.randomUUID();
        private int attempts;
        private String status = "PENDING";
        private String error;

        EventStore(int attempts) {
            this.attempts = attempts;
        }

        @Override
        public <T> List<T> query(String sql, RowMapper<T> mapper) {
            if (!status.equals("PENDING")) return List.of();
            ResultSet row =
                    (ResultSet)
                            Proxy.newProxyInstance(
                                    ResultSet.class.getClassLoader(),
                                    new Class<?>[] {ResultSet.class},
                                    (proxy, method, args) ->
                                            switch (method.getName()) {
                                                case "getObject" ->
                                                        Integer.valueOf(1).equals(args[0])
                                                                ? id
                                                                : aggregate;
                                                case "getInt" -> attempts;
                                                default ->
                                                        throw new AssertionError(method.getName());
                                            });
            try {
                return List.of(mapper.mapRow(row, 0));
            } catch (SQLException failure) {
                throw new IllegalStateException(failure);
            }
        }

        @Override
        public int update(String sql, Object... args) {
            if (sql.contains("status='PUBLISHED'")) {
                status = "PUBLISHED";
                attempts++;
                error = null;
            } else {
                attempts = (int) args[0];
                status = (String) args[1];
                error = (String) args[2];
            }
            return 1;
        }
    }
}
