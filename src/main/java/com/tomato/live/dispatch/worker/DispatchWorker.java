package com.tomato.live.dispatch.worker;

import com.rabbitmq.client.Channel;
import com.tomato.live.dispatch.service.DispatchService;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class DispatchWorker {
    private static final int MAX_RETRIES = 3;
    private final DispatchService dispatch;
    private final RabbitTemplate rabbit;
    private final Counter offered;
    private final Counter retried;
    private final Counter deadLettered;

    public DispatchWorker(DispatchService dispatch, RabbitTemplate rabbit) {
        this(dispatch, rabbit, new SimpleMeterRegistry());
    }

    @Autowired
    public DispatchWorker(
            DispatchService dispatch, RabbitTemplate rabbit, MeterRegistry metrics) {
        this.dispatch = dispatch;
        this.rabbit = rabbit;
        this.offered = metrics.counter("tomato.dispatch.offered");
        this.retried = metrics.counter("tomato.dispatch.retried");
        this.deadLettered = metrics.counter("tomato.dispatch.dead_lettered");
    }

    @RabbitListener(queues = "tomato.dispatch", containerFactory = "dispatchListenerFactory")
    public void dispatch(Message message, Channel channel) throws IOException {
        long tag = message.getMessageProperties().getDeliveryTag();
        UUID order;
        try {
            order = UUID.fromString(new String(message.getBody(), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException malformed) {
            channel.basicNack(tag, false, false);
            return;
        }

        try {
            if (dispatch.offerNext(order)) {
                offered.increment();
            }
        } catch (RuntimeException failure) {
            retryOrReject(message, channel, tag);
            return;
        }
        // A failed acknowledgement must reach the listener container. Do not publish a retry
        // after a successful dispatch solely because the acknowledgement failed.
        channel.basicAck(tag, false);
    }

    private void retryOrReject(Message message, Channel channel, long tag) throws IOException {
        Object header = message.getMessageProperties().getHeaders().get("x-retry-count");
        int attempts = header instanceof Number number ? Math.max(0, number.intValue()) : 0;
        if (attempts >= MAX_RETRIES) {
            deadLettered.increment();
            channel.basicNack(tag, false, false);
            return;
        }
        retried.increment();
        message.getMessageProperties().setHeader("x-retry-count", attempts + 1);
        message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        boolean confirmed = false;
        try {
            CorrelationData correlation = new CorrelationData(UUID.randomUUID().toString());
            rabbit.send("", "tomato.dispatch.retry", message, correlation);
            var result = correlation.getFuture().get(5, TimeUnit.SECONDS);
            confirmed = result.isAck() && correlation.getReturned() == null;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception publicationFailure) {
            // Requeue the original delivery if the retry could not be confirmed.
        }
        if (confirmed) channel.basicAck(tag, false);
        else channel.basicNack(tag, false, true);
    }
}
