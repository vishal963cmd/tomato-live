package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.phonepe.sdk.pg.common.models.response.CallbackData;
import com.phonepe.sdk.pg.common.models.response.CallbackResponse;
import com.phonepe.sdk.pg.common.models.response.OrderStatusResponse;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import com.tomato.live.payment.gateway.PhonePeCallbackService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.UUID;

/** Exercises PhonePe callback and reconciliation against PostgreSQL V1-V14 constraints. */
class PhonePePostgresIntegrationTest {
    @Test
    void failedThenCompletedReconciliationSatisfiesV7ConstraintsAndIdempotency() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(
                url != null && !url.isBlank() && user != null && password != null,
                "Isolated PostgreSQL test database is not configured");

        String schema = "tomato_phonepe_test_" + UUID.randomUUID().toString().replace("-", "");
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
            DataSourceTransactionManager txManager = new DataSourceTransactionManager(dataSource);
            StandardCheckoutClient client = mock(StandardCheckoutClient.class);
            PhonePeCallbackService service = new PhonePeCallbackService(client, jdbc, txManager);

            UUID customer = UUID.randomUUID();
            UUID restaurant = UUID.randomUUID();
            UUID order = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'CUSTOMER')",
                    customer,
                    customer + "@example.invalid",
                    "fixture");
            jdbc.update("insert into customers(id) values(?)", customer);
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'RESTAURANT')",
                    restaurant,
                    restaurant + "@example.invalid",
                    "fixture");
            jdbc.update("insert into restaurants(id,name) values(?,'PhonePe Fixture')", restaurant);
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PENDING_PAYMENT',?)",
                    order,
                    customer,
                    restaurant,
                    new BigDecimal("149.50"));

            // 1. Amount mismatch is rejected without mutating DB state.
            when(client.getOrderStatus(order.toString()))
                    .thenReturn(
                            OrderStatusResponse.builder()
                                    .merchantOrderId(order.toString())
                                    .orderId("OMO-MISMATCH")
                                    .state("COMPLETED")
                                    .amount(100L)
                                    .build());
            assertThrows(IllegalArgumentException.class, () -> service.reconcile(order));
            assertEquals(
                    "PENDING_PAYMENT",
                    jdbc.queryForObject(
                            "select status from orders where id=?", String.class, order));

            // 2. FAILED callback writes payment.failed and leaves order PENDING_PAYMENT.
            when(client.getOrderStatus(order.toString()))
                    .thenReturn(
                            OrderStatusResponse.builder()
                                    .merchantOrderId(order.toString())
                                    .orderId("OMO-FAIL")
                                    .state("FAILED")
                                    .amount(14950L)
                                    .build());
            CallbackResponse failedCallback =
                    CallbackResponse.builder()
                            .event("checkout.order.failed")
                            .payload(
                                    CallbackData.builder()
                                            .merchantOrderId(order.toString())
                                            .orderId("OMO-FAIL")
                                            .state("FAILED")
                                            .build())
                            .build();
            assertEquals("FAILED", service.process(failedCallback));
            assertEquals(
                    "payment.failed",
                    jdbc.queryForObject(
                            "select event_type from payment_events where event_id=?",
                            String.class,
                            "PHONEPE:" + order + ":FAILED"));

            // 3. Retry succeeds: updates FAILED -> SUCCEEDED, inserts payment.succeeded, places order.
            when(client.getOrderStatus(order.toString()))
                    .thenReturn(
                            OrderStatusResponse.builder()
                                    .merchantOrderId(order.toString())
                                    .orderId("OMO-WIN")
                                    .state("COMPLETED")
                                    .amount(14950L)
                                    .build());
            CallbackResponse successCallback =
                    CallbackResponse.builder()
                            .event("checkout.order.completed")
                            .payload(
                                    CallbackData.builder()
                                            .merchantOrderId(order.toString())
                                            .orderId("OMO-WIN")
                                            .state("COMPLETED")
                                            .build())
                            .build();
            assertEquals("SUCCEEDED", service.process(successCallback));
            assertEquals(
                    "PLACED",
                    jdbc.queryForObject(
                            "select status from orders where id=?", String.class, order));
            assertEquals(
                    "SUCCEEDED",
                    jdbc.queryForObject(
                            "select status from payments where order_id=?", String.class, order));
            assertEquals(
                    "payment.succeeded",
                    jdbc.queryForObject(
                            "select event_type from payment_events where event_id=?",
                            String.class,
                            "PHONEPE:" + order + ":COMPLETED"));

            // 4. Duplicate reconciliation returns DUPLICATE without extra history rows.
            assertEquals("DUPLICATE", service.reconcile(order));
            assertEquals(
                    1,
                    jdbc.queryForObject(
                            "select count(*) from order_status_history where order_id=?",
                            Integer.class,
                            order));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
