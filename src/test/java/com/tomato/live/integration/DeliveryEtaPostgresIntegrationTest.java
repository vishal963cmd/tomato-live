package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tomato.live.tracking.service.EtaService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.DriverManager;
import java.util.UUID;

class DeliveryEtaPostgresIntegrationTest {
    @Test
    void usesPersistedOrderCoordinatesForDeliveryAndRejectsMissingOrStaleInputs() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(url != null && user != null && password != null, "Isolated database required");
        String schema = "tomato_eta_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure()
                    .dataSource(url, user, password)
                    .schemas(schema, "public")
                    .defaultSchema(schema)
                    .createSchemas(true)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            var jdbc =
                    new JdbcTemplate(
                            new DriverManagerDataSource(
                                    url
                                            + (url.contains("?") ? "&" : "?")
                                            + "currentSchema="
                                            + schema
                                            + ",public",
                                    user,
                                    password));
            UUID customer = UUID.randomUUID(),
                    restaurant = UUID.randomUUID(),
                    rider = UUID.randomUUID();
            UUID order = UUID.randomUUID();
            for (var entry :
                    java.util.Map.of(customer, "CUSTOMER", restaurant, "RESTAURANT", rider, "RIDER")
                            .entrySet()) {
                jdbc.update(
                        "insert into users(id,email,password_hash,role) values(?,?,?,?)",
                        entry.getKey(),
                        entry.getKey() + "@test.invalid",
                        "fixture",
                        entry.getValue());
            }
            jdbc.update("insert into customers(id) values(?)", customer);
            jdbc.update(
                    "insert into restaurants(id,name,location)"
                        + " values(?,'fixture',ST_SetSRID(ST_MakePoint(0,0),4326)::geography)",
                    restaurant);
            jdbc.update(
                    "insert into riders(id,capacity,last_seen_at,location)"
                        + " values(?,1,now(),ST_SetSRID(ST_MakePoint(0,0),4326)::geography)",
                    rider);
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PICKED_UP',1)",
                    order,
                    customer,
                    restaurant);
            jdbc.update(
                    "insert into rider_assignments(id,order_id,rider_id) values(?,?,?)",
                    UUID.randomUUID(),
                    order,
                    rider);

            var eta = new EtaService(jdbc, 20, 5);
            assertFalse(eta.estimate(order).available(), "No destination must not produce an ETA");
            jdbc.update(
                    "update orders set delivery_latitude=?,delivery_longitude=? where id=?",
                    0.0,
                    0.01,
                    order);
            var estimate = eta.estimate(order);
            assertTrue(estimate.available());
            assertEquals(9, estimate.etaMinutes());
            assertTrue(estimate.basis().contains("customer-provided"));

            assertThrows(
                    org.springframework.dao.DataAccessException.class,
                    () ->
                            jdbc.update(
                                    "update orders set delivery_latitude=91,delivery_longitude=0"
                                        + " where id=?",
                                    order));
            assertThrows(
                    org.springframework.dao.DataAccessException.class,
                    () ->
                            jdbc.update(
                                    "update orders set delivery_latitude=0,delivery_longitude=null"
                                        + " where id=?",
                                    order));

            jdbc.update(
                    "update riders set last_seen_at=now()-interval '61 seconds' where id=?", rider);
            assertFalse(
                    eta.estimate(order).available(),
                    "A stale rider location must not produce an ETA");
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
