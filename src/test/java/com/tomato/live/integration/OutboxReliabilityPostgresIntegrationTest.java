package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tomato.live.dispatch.outbox.OutboxPublisher;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessagePostProcessor;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.DriverManager;
import java.util.UUID;

class OutboxReliabilityPostgresIntegrationTest {
    @Test
    void confirmFailureRecoverySuccessDuplicateAndDeadLetterLimit() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        String host = System.getenv("TOMATO_TEST_RABBIT_HOST");
        String rabbitUser = System.getenv("TOMATO_TEST_RABBIT_USER");
        String rabbitPassword = System.getenv("TOMATO_TEST_RABBIT_PASSWORD");
        assumeTrue(
                url != null
                        && user != null
                        && password != null
                        && host != null
                        && rabbitUser != null
                        && rabbitPassword != null,
                "Temporary PostgreSQL and RabbitMQ integration settings are not configured");
        int port =
                Integer.parseInt(System.getenv().getOrDefault("TOMATO_TEST_RABBIT_PORT", "5672"));
        String schema = "tomato_outbox_test_" + UUID.randomUUID().toString().replace("-", "");
        CachingConnectionFactory good = null;
        try {
            Flyway.configure()
                    .dataSource(url, user, password)
                    .schemas(schema, "public")
                    .defaultSchema(schema)
                    .createSchemas(true)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            JdbcTemplate jdbc =
                    new JdbcTemplate(
                            new DriverManagerDataSource(
                                    url
                                            + (url.contains("?") ? "&" : "?")
                                            + "currentSchema="
                                            + schema
                                            + ",public",
                                    user,
                                    password));

            good = connectionFactory(host, port, rabbitUser, rabbitPassword);
            new RabbitAdmin(good)
                    .declareQueue(
                            org.springframework.amqp.core.QueueBuilder.durable("tomato.dispatch")
                                    .deadLetterExchange("tomato.dispatch.dlx")
                                    .deadLetterRoutingKey("dispatch.dead")
                                    .build());
            RabbitTemplate broker = new RabbitTemplate(good);
            broker.setMandatory(true);

            UUID confirmed = addEvent(jdbc, 0);
            OutboxPublisher livePublisher = new OutboxPublisher(jdbc, broker);
            livePublisher.publishBatch();
            assertEquals("PUBLISHED", status(jdbc, confirmed));
            assertEquals(1, attempts(jdbc, confirmed));
            livePublisher.publishBatch();
            assertEquals(
                    1,
                    attempts(jdbc, confirmed),
                    "published rows must not be republished by a later poll");

            UUID recovered = addEvent(jdbc, 0);
            new OutboxPublisher(jdbc, new NackRabbitTemplate()).publishBatch();
            assertEquals("PENDING", status(jdbc, recovered));
            assertEquals(1, attempts(jdbc, recovered));
            assertEquals("publisher nack", lastError(jdbc, recovered));
            jdbc.update("update outbox_events set next_attempt_at=now() where id=?", recovered);
            // A new publisher instance simulates an application restart. The durable pending row is
            // retried.
            new OutboxPublisher(jdbc, broker).publishBatch();
            assertEquals("PUBLISHED", status(jdbc, recovered));
            assertEquals(2, attempts(jdbc, recovered));

            UUID unroutable = addEvent(jdbc, 0);
            new OutboxPublisher(jdbc, new ReturnedRabbitTemplate()).publishBatch();
            assertEquals("PENDING", status(jdbc, unroutable));
            assertEquals("unroutable message", lastError(jdbc, unroutable));

            UUID dead = addEvent(jdbc, 9);
            new OutboxPublisher(jdbc, new NackRabbitTemplate()).publishBatch();
            assertEquals("DEAD", status(jdbc, dead));
            assertEquals(10, attempts(jdbc, dead));
            assertEquals("publisher nack", lastError(jdbc, dead));

            UUID transportFailure = addEvent(jdbc, 0);
            CachingConnectionFactory unavailable =
                    connectionFactory("127.0.0.1", 1, rabbitUser, rabbitPassword);
            unavailable.setConnectionTimeout(300);
            try {
                new OutboxPublisher(jdbc, new RabbitTemplate(unavailable)).publishBatch();
                assertEquals("PENDING", status(jdbc, transportFailure));
                assertEquals(1, attempts(jdbc, transportFailure));
                assertNotNull(lastError(jdbc, transportFailure));
            } finally {
                unavailable.destroy();
            }
        } finally {
            if (good != null) good.destroy();
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }

    private static CachingConnectionFactory connectionFactory(
            String host, int port, String user, String password) {
        var factory = new CachingConnectionFactory(host, port);
        factory.setUsername(user);
        factory.setPassword(password);
        factory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
        factory.setPublisherReturns(true);
        factory.setConnectionTimeout(1000);
        return factory;
    }

    private static UUID addEvent(JdbcTemplate jdbc, int attempts) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "insert into"
                    + " outbox_events(id,aggregate_id,event_type,payload,attempts,next_attempt_at)"
                    + " values(?,?,?,cast(? as jsonb),?,now())",
                id,
                UUID.randomUUID(),
                "ORDER_READY",
                "{}",
                attempts);
        return id;
    }

    private static String status(JdbcTemplate jdbc, UUID id) {
        return jdbc.queryForObject("select status from outbox_events where id=?", String.class, id);
    }

    private static int attempts(JdbcTemplate jdbc, UUID id) {
        return jdbc.queryForObject(
                "select attempts from outbox_events where id=?", Integer.class, id);
    }

    private static String lastError(JdbcTemplate jdbc, UUID id) {
        return jdbc.queryForObject(
                "select last_error from outbox_events where id=?", String.class, id);
    }

    /** Deterministic confirm NACK without depending on broker fault injection. */
    private static final class NackRabbitTemplate extends RabbitTemplate {
        @Override
        public void convertAndSend(
                String exchange,
                String routingKey,
                Object object,
                MessagePostProcessor processor,
                CorrelationData correlationData) {
            correlationData
                    .getFuture()
                    .complete(new CorrelationData.Confirm(false, "simulated nack"));
        }
    }

    private static final class ReturnedRabbitTemplate extends RabbitTemplate {
        @Override
        public void convertAndSend(
                String exchange,
                String routingKey,
                Object object,
                MessagePostProcessor processor,
                CorrelationData correlationData) {
            correlationData.setReturned(
                    new ReturnedMessage(
                            new Message(new byte[0], new MessageProperties()),
                            312,
                            "NO_ROUTE",
                            exchange,
                            routingKey));
            correlationData
                    .getFuture()
                    .complete(new CorrelationData.Confirm(true, "ack but unroutable"));
        }
    }
}
