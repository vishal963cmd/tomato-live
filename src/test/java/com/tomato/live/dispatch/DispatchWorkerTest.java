package com.tomato.live.dispatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.rabbitmq.client.Channel;
import com.tomato.live.dispatch.service.DispatchService;
import com.tomato.live.dispatch.worker.DispatchWorker;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

class DispatchWorkerTest {
    @Test
    void successfulDispatchAcknowledgesOnce() throws Exception {
        UUID order = UUID.randomUUID();
        RecordingChannel channel = new RecordingChannel();
        RecordingRabbit rabbit = new RecordingRabbit(true);
        var service =
                new DispatchService(null) {
                    @Override
                    public boolean offerNext(UUID id) {
                        assertEquals(order, id);
                        return true;
                    }
                };

        new DispatchWorker(service, rabbit).dispatch(message(order.toString(), 0), channel.proxy());

        assertEquals(List.of("ack"), channel.calls);
        assertEquals(0, rabbit.sends);
    }

    @Test
    void failedDispatchAcknowledgesOnlyAfterRetryPublicationIsConfirmed() throws Exception {
        RecordingChannel channel = new RecordingChannel();
        RecordingRabbit rabbit = new RecordingRabbit(true);
        Message message = message(UUID.randomUUID().toString(), 1);

        new DispatchWorker(failingService(), rabbit).dispatch(message, channel.proxy());

        assertEquals(1, rabbit.sends);
        assertEquals(
                Integer.valueOf(2),
                (Integer) message.getMessageProperties().getHeader("x-retry-count"));
        assertEquals(List.of("ack"), channel.calls);
    }

    @Test
    void unconfirmedRetryRequeuesAndExhaustedOrMalformedMessagesAreRejected() throws Exception {
        RecordingChannel channel = new RecordingChannel();
        RecordingRabbit rabbit = new RecordingRabbit(false);
        var worker = new DispatchWorker(failingService(), rabbit);

        worker.dispatch(message(UUID.randomUUID().toString(), 0), channel.proxy());
        worker.dispatch(message(UUID.randomUUID().toString(), 3), channel.proxy());
        worker.dispatch(message("invalid-order-id", 0), channel.proxy());

        assertEquals(List.of("requeue", "reject", "reject"), channel.calls);
        assertEquals(1, rabbit.sends);
    }

    @Test
    void acknowledgementFailureDoesNotPublishAnotherMessage() {
        RecordingRabbit rabbit = new RecordingRabbit(true);
        Channel channel =
                (Channel)
                        Proxy.newProxyInstance(
                                Channel.class.getClassLoader(),
                                new Class<?>[] {Channel.class},
                                (proxy, method, args) -> {
                                    if (method.getName().equals("basicAck"))
                                        throw new IOException("channel closed");
                                    throw new AssertionError(method.getName());
                                });
        var service =
                new DispatchService(null) {
                    @Override
                    public boolean offerNext(UUID id) {
                        return true;
                    }
                };

        assertThrows(
                IOException.class,
                () ->
                        new DispatchWorker(service, rabbit)
                                .dispatch(message(UUID.randomUUID().toString(), 0), channel));
        assertEquals(0, rabbit.sends);
    }

    @Test
    void transportFailureRequeuesOriginalDelivery() throws Exception {
        RecordingChannel channel = new RecordingChannel();
        RabbitTemplate unavailable =
                new RabbitTemplate() {
                    @Override
                    public void send(
                            String exchange,
                            String routingKey,
                            Message message,
                            CorrelationData correlation) {
                        throw new IllegalStateException("broker unavailable");
                    }
                };

        new DispatchWorker(failingService(), unavailable)
                .dispatch(message(UUID.randomUUID().toString(), 0), channel.proxy());

        assertEquals(List.of("requeue"), channel.calls);
    }

    private DispatchService failingService() {
        return new DispatchService(null) {
            @Override
            public boolean offerNext(UUID id) {
                throw new IllegalStateException("temporary failure");
            }
        };
    }

    private Message message(String body, int retries) {
        var properties = new MessageProperties();
        properties.setDeliveryTag(42);
        properties.setHeader("x-retry-count", retries);
        return new Message(body.getBytes(StandardCharsets.UTF_8), properties);
    }

    private static class RecordingChannel {
        private final List<String> calls = new ArrayList<>();

        Channel proxy() {
            return (Channel)
                    Proxy.newProxyInstance(
                            Channel.class.getClassLoader(),
                            new Class<?>[] {Channel.class},
                            (proxy, method, args) -> {
                                if (method.getName().equals("basicAck")) calls.add("ack");
                                else if (method.getName().equals("basicNack"))
                                    calls.add((boolean) args[2] ? "requeue" : "reject");
                                else throw new AssertionError(method.getName());
                                return null;
                            });
        }
    }

    private static class RecordingRabbit extends RabbitTemplate {
        private final boolean confirmed;
        private int sends;

        RecordingRabbit(boolean confirmed) {
            this.confirmed = confirmed;
        }

        @Override
        public void send(
                String exchange, String routingKey, Message message, CorrelationData correlation) {
            assertEquals("", exchange);
            assertEquals("tomato.dispatch.retry", routingKey);
            sends++;
            correlation
                    .getFuture()
                    .complete(new CorrelationData.Confirm(confirmed, confirmed ? null : "nack"));
        }
    }
}
