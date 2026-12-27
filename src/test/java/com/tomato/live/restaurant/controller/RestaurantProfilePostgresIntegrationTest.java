package com.tomato.live.restaurant.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.UUID;

class RestaurantProfilePostgresIntegrationTest {
    @Test
    void updatesCoordinatesAndPreservesThemWhenOmitted() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(url != null && user != null && password != null, "Isolated PostgreSQL required");
        String schema = "tomato_profile_test_" + UUID.randomUUID().toString().replace("-", "");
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
            UUID id = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'RESTAURANT')",
                    id,
                    id + "@test.invalid",
                    "fixture");
            jdbc.update("insert into restaurants(id,name) values(?,'Initial')", id);
            var controller = new RestaurantProfileController(jdbc);
            var located =
                    controller.updateProfile(
                            id,
                            new RestaurantProfileController.Update("Located", 37.0, -122.0, true));
            assertEquals(37.0, located.lat());
            assertEquals(-122.0, located.lng());
            var renamed =
                    controller.updateProfile(
                            id,
                            new RestaurantProfileController.Update("Renamed", null, null, false));
            assertEquals("Renamed", renamed.name());
            assertEquals(located.lat(), renamed.lat());
            assertEquals(located.lng(), renamed.lng());
            assertFalse(renamed.available());

            UUID customer = UUID.randomUUID();
            UUID otherRestaurant = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'CUSTOMER')",
                    customer,
                    customer + "@test.invalid",
                    "fixture");
            jdbc.update("insert into customers(id) values(?)", customer);
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'RESTAURANT')",
                    otherRestaurant,
                    otherRestaurant + "@test.invalid",
                    "fixture");
            jdbc.update("insert into restaurants(id,name) values(?,'Other')", otherRestaurant);

            UUID paidOrder = UUID.randomUUID();
            UUID unpaidOrder = UUID.randomUUID();
            UUID foreignOrder = UUID.randomUUID();
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PLACED',?)",
                    paidOrder,
                    customer,
                    id,
                    new BigDecimal("19.50"));
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PENDING_PAYMENT',?)",
                    unpaidOrder,
                    customer,
                    id,
                    new BigDecimal("9.50"));
            jdbc.update(
                    "insert into orders(id,customer_id,restaurant_id,status,total)"
                        + " values(?,?,?,'PLACED',?)",
                    foreignOrder,
                    customer,
                    otherRestaurant,
                    new BigDecimal("29.50"));

            var ownOrders =
                    controller.orders(
                            new UsernamePasswordAuthenticationToken(id.toString(), null));
            assertEquals(1, ownOrders.size());
            assertEquals(paidOrder.toString(), ownOrders.getFirst().id());
            assertEquals("PLACED", ownOrders.getFirst().status());
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
