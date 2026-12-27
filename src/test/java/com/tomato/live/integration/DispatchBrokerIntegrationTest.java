package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;
import com.tomato.live.dispatch.service.DispatchService;
import com.tomato.live.dispatch.worker.DispatchWorker;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.support.DefaultMessagePropertiesConverter;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

class DispatchBrokerIntegrationTest {
    @Test
    void retriesThenDeadLettersAndRecoversUnacknowledgedDelivery() throws Exception {
        assumeTrue(
                "1".equals(System.getenv("TOMATO_TEST_ISOLATED_BROKER")),
                "Requires a disposable isolated broker");
        var factory =
                new CachingConnectionFactory(
                        System.getenv("TOMATO_TEST_RABBIT_HOST"),
                        Integer.parseInt(System.getenv("TOMATO_TEST_RABBIT_PORT")));
        factory.setUsername(System.getenv("TOMATO_TEST_RABBIT_USER"));
        factory.setPassword(System.getenv("TOMATO_TEST_RABBIT_PASSWORD"));
        factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        factory.setPublisherReturns(true);
        try {
            var admin = new RabbitAdmin(factory);
            var exchange = new DirectExchange("tomato.dispatch.exchange", true, false);
            var deadExchange = new DirectExchange("tomato.dispatch.dlx", true, false);
            var main =
                    QueueBuilder.durable("tomato.dispatch")
                            .deadLetterExchange(deadExchange.getName())
                            .deadLetterRoutingKey("dispatch.dead")
                            .build();
            var retry =
                    QueueBuilder.durable("tomato.dispatch.retry")
                            .ttl(5000)
                            .deadLetterExchange(exchange.getName())
                            .deadLetterRoutingKey("dispatch")
                            .build();
            var dead = QueueBuilder.durable("tomato.dispatch.dead").build();
            admin.declareExchange(exchange);
            admin.declareExchange(deadExchange);
            admin.declareQueue(main);
            admin.declareQueue(retry);
            admin.declareQueue(dead);
            admin.declareBinding(BindingBuilder.bind(main).to(exchange).with("dispatch"));
            admin.declareBinding(BindingBuilder.bind(dead).to(deadExchange).with("dispatch.dead"));
            var rabbit = new RabbitTemplate(factory);
            rabbit.setMandatory(true);
            var failing =
                    new DispatchService(null) {
                        @Override
                        public boolean offerNext(UUID order) {
                            throw new IllegalStateException("fixture failure");
                        }
                    };
            var worker = new DispatchWorker(failing, rabbit);
            var nativeFactory = new com.rabbitmq.client.ConnectionFactory();
            nativeFactory.setHost(System.getenv("TOMATO_TEST_RABBIT_HOST"));
            nativeFactory.setPort(Integer.parseInt(System.getenv("TOMATO_TEST_RABBIT_PORT")));
            nativeFactory.setUsername(System.getenv("TOMATO_TEST_RABBIT_USER"));
            nativeFactory.setPassword(System.getenv("TOMATO_TEST_RABBIT_PASSWORD"));
            try (var connection = nativeFactory.newConnection()) {
                Channel channel = connection.createChannel();
                String order = UUID.randomUUID().toString();
                rabbit.convertAndSend(exchange.getName(), "dispatch", order);
                GetResponse unacked = await(channel, main.getName());
                assertNotNull(unacked);
                channel.close();
                channel = connection.createChannel();
                try {
                    GetResponse redelivered = await(channel, main.getName());
                    assertTrue(redelivered.getEnvelope().isRedeliver());
                    for (int attempt = 0; attempt <= 3; attempt++) {
                        if (attempt > 0) redelivered = await(channel, main.getName());
                        assertEquals(
                                order, new String(redelivered.getBody(), StandardCharsets.UTF_8));
                        worker.dispatch(toMessage(redelivered), channel);
                    }
                    GetResponse rejected = await(channel, dead.getName());
                    assertEquals(order, new String(rejected.getBody(), StandardCharsets.UTF_8));
                    channel.basicAck(rejected.getEnvelope().getDeliveryTag(), false);
                    rabbit.convertAndSend(exchange.getName(), "dispatch", "malformed");
                    worker.dispatch(toMessage(await(channel, main.getName())), channel);
                    GetResponse poison = await(channel, dead.getName());
                    assertEquals("malformed", new String(poison.getBody(), StandardCharsets.UTF_8));
                    channel.basicAck(poison.getEnvelope().getDeliveryTag(), false);
                } finally {
                    channel.close();
                }
            }
        } finally {
            factory.destroy();
        }
    }

    private static Message toMessage(GetResponse response) {
        var properties =
                new DefaultMessagePropertiesConverter()
                        .toMessageProperties(
                                response.getProps(),
                                response.getEnvelope(),
                                StandardCharsets.UTF_8.name());
        return new Message(response.getBody(), properties);
    }

    private static GetResponse await(Channel channel, String queue) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
        while (System.nanoTime() < deadline) {
            GetResponse result = channel.basicGet(queue, false);
            if (result != null) return result;
            Thread.sleep(100);
        }
        throw new AssertionError("Timed out waiting for " + queue);
    }
}
