package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.payment.service.PaymentWebhookService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.UUID;

/** Exercises webhook idempotency and rollback in a disposable PostgreSQL schema. */
class PaymentWebhookPostgresIntegrationTest {
    @Test
    void paymentIsAtomicAndDuplicateDeliveryDoesNotRepeatTransition() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(
                url != null && !url.isBlank() && user != null && password != null,
                "Isolated PostgreSQL test database is not configured");

        String schema = "tomato_payment_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure()
                    .dataSource(url, user, password)
                    .schemas(schema, "public")
                    .defaultSchema(schema)
                    .createSchemas(true)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            String scopedUrl = url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema;
            DriverManagerDataSource dataSource =
                    new DriverManagerDataSource(scopedUrl, user, password);
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            PaymentWebhookService service = new PaymentWebhookService(jdbc, new ObjectMapper());
            TransactionTemplate transaction =
                    new TransactionTemplate(new DataSourceTransactionManager(dataSource));

            UUID customer = UUID.randomUUID();
            UUID restaurant = UUID.randomUUID();
            UUID order = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'CUSTOMER')",
                    customer,
                    customer + "@example.invalid",
                    "not-a-login-hash");
            jdbc.update("insert into customers(id) values(?)", customer);
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'RESTAURANT')",
                    restaurant,
                    restaurant + "@example.invalid",
                    "not-a-login-hash");
            jdbc.update(
                    "insert into restaurants(id,name) values(?,?)",
                    restaurant,
                    "integration fixture");
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PENDING_PAYMENT',?)",
                    order,
                    customer,
                    restaurant,
                    new BigDecimal("42.50"));

            String validEvent =
                    "{\"id\":\"evt-"
                            + UUID.randomUUID()
                            + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                            + order
                            + "\",\"amount\":42.50}}";
            assertEquals(
                    PaymentWebhookService.Outcome.PROCESSED,
                    transaction.execute(
                            status ->
                                    service.process(
                                            validEvent.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8))));
            assertEquals(
                    PaymentWebhookService.Outcome.DUPLICATE,
                    transaction.execute(
                            status ->
                                    service.process(
                                            validEvent.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8))));
            assertEquals(
                    "PLACED",
                    jdbc.queryForObject(
                            "select status from orders where id=?", String.class, order));
            assertEquals(
                    1,
                    jdbc.queryForObject(
                            "select count(*) from payments where order_id=?",
                            Integer.class,
                            order));
            assertEquals(
                    1,
                    jdbc.queryForObject(
                            "select count(*) from order_status_history where order_id=? and"
                                + " status='PLACED'",
                            Integer.class,
                            order));

            UUID secondOrder = UUID.randomUUID();
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PENDING_PAYMENT',?)",
                    secondOrder,
                    customer,
                    restaurant,
                    new BigDecimal("10.00"));
            String invalidAmount =
                    "{\"id\":\"evt-"
                            + UUID.randomUUID()
                            + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                            + secondOrder
                            + "\",\"amount\":11.00}}";
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            transaction.execute(
                                    status ->
                                            service.process(
                                                    invalidAmount.getBytes(
                                                            java.nio.charset.StandardCharsets
                                                                    .UTF_8))));
            assertEquals(
                    "PENDING_PAYMENT",
                    jdbc.queryForObject(
                            "select status from orders where id=?", String.class, secondOrder));
            assertEquals(
                    1, jdbc.queryForObject("select count(*) from webhook_events", Integer.class));

            UUID failureOrder = UUID.randomUUID();
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PENDING_PAYMENT',?)",
                    failureOrder,
                    customer,
                    restaurant,
                    new BigDecimal("7.00"));
            String failureEventId = "evt-" + UUID.randomUUID();
            String failureEvent =
                    "{\"id\":\""
                            + failureEventId
                            + "\",\"type\":\"payment.failed\",\"data\":{\"order_id\":\""
                            + failureOrder
                            + "\",\"amount\":7.00,\"currency\":\"USD\",\"failure_code\":\"invalid"
                            + " code with spaces\"}}";
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            transaction.execute(
                                    status ->
                                            service.process(
                                                    failureEvent.getBytes(
                                                            java.nio.charset.StandardCharsets
                                                                    .UTF_8))));
            assertEquals(
                    "PENDING_PAYMENT",
                    jdbc.queryForObject(
                            "select status from orders where id=?", String.class, failureOrder));
            assertEquals(
                    0,
                    jdbc.queryForObject(
                                    "select count(*) from payments where order_id=?",
                                    Integer.class,
                                    failureOrder)
                            .intValue());
            assertEquals(
                    0,
                    jdbc.queryForObject(
                                    "select count(*) from webhook_events where event_id=?",
                                    Integer.class,
                                    failureEventId)
                            .intValue());

            UUID retryOrder = UUID.randomUUID();
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PENDING_PAYMENT',?)",
                    retryOrder,
                    customer,
                    restaurant,
                    new BigDecimal("7.00"));
            String failedEventId = "evt-" + UUID.randomUUID();
            String failedEvent =
                    "{\"id\":\""
                            + failedEventId
                            + "\",\"type\":\"payment.failed\",\"data\":{\"order_id\":\""
                            + retryOrder
                            + "\",\"amount\":7.00,\"currency\":\"USD\",\"payment_id\":\"gateway-ref-7\",\"failure_code\":\"declined\"}}";
            assertEquals(
                    PaymentWebhookService.Outcome.FAILED,
                    transaction.execute(
                            status ->
                                    service.process(
                                            failedEvent.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8))));
            assertEquals(
                    PaymentWebhookService.Outcome.DUPLICATE,
                    transaction.execute(
                            status ->
                                    service.process(
                                            failedEvent.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8))));
            assertEquals(
                    "PENDING_PAYMENT",
                    jdbc.queryForObject(
                            "select status from orders where id=?", String.class, retryOrder));
            assertEquals(
                    "FAILED",
                    jdbc.queryForObject(
                            "select status from payments where order_id=?",
                            String.class,
                            retryOrder));
            assertEquals(
                    1,
                    jdbc.queryForObject(
                                    "select count(*) from payment_events where event_id=? and"
                                        + " failure_code='declined'",
                                    Integer.class,
                                    failedEventId)
                            .intValue());

            String succeededEvent =
                    "{\"id\":\"evt-"
                            + UUID.randomUUID()
                            + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\""
                            + retryOrder
                            + "\",\"amount\":7.00,\"currency\":\"USD\",\"payment_id\":\"gateway-ref-7\"}}";
            assertEquals(
                    PaymentWebhookService.Outcome.PROCESSED,
                    transaction.execute(
                            status ->
                                    service.process(
                                            succeededEvent.getBytes(
                                                    java.nio.charset.StandardCharsets.UTF_8))));
            assertEquals(
                    "PLACED",
                    jdbc.queryForObject(
                            "select status from orders where id=?", String.class, retryOrder));
            assertEquals(
                    "SUCCEEDED",
                    jdbc.queryForObject(
                            "select status from payments where order_id=?",
                            String.class,
                            retryOrder));
            assertEquals(
                    2,
                    jdbc.queryForObject(
                                    "select count(*) from payment_events where payment_id=(select"
                                        + " id from payments where order_id=?)",
                                    Integer.class,
                                    retryOrder)
                            .intValue());

        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
