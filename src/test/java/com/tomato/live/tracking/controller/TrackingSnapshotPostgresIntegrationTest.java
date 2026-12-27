package com.tomato.live.tracking.controller;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.state.OrderStatus;
import com.tomato.live.tracking.service.EtaService;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.util.Map;
import java.util.UUID;

class TrackingSnapshotPostgresIntegrationTest {
    @Test
    void snapshotUsesFreshPersistedLocationAndEta() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(url != null && user != null && password != null, "Isolated database required");
        String schema = "tomato_tracking_test_" + UUID.randomUUID().toString().replace("-", "");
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
            UUID orderId = UUID.randomUUID();
            for (var entry :
                    Map.of(customer, "CUSTOMER", restaurant, "RESTAURANT", rider, "RIDER")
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
                    "insert into"
                        + " orders(id,customer_id,restaurant_id,status,total,delivery_latitude,delivery_longitude)"
                        + " values(?,?,?,'PICKED_UP',1,0,0.01)",
                    orderId,
                    customer,
                    restaurant);
            jdbc.update(
                    "insert into rider_assignments(id,order_id,rider_id) values(?,?,?)",
                    UUID.randomUUID(),
                    orderId,
                    rider);
            var order = new OrderEntity(orderId, customer, restaurant, BigDecimal.ONE);
            for (var status :
                    new OrderStatus[] {
                        OrderStatus.PLACED,
                        OrderStatus.ACCEPTED,
                        OrderStatus.READY,
                        OrderStatus.PICKED_UP
                    }) {
                order.transition(status);
            }
            var controller =
                    new OrderTrackingController(
                            null,
                            jdbc,
                            null,
                            new EtaService(jdbc, 20, 5),
                            900,
                            new SimpleMeterRegistry());
            var snapshot = controller.snapshot(order);
            assertEquals("PICKED_UP", snapshot.get("status"));
            assertEquals(rider.toString(), snapshot.get("riderId"));
            assertEquals(true, snapshot.get("etaAvailable"));
            assertEquals(9, snapshot.get("etaMinutes"));
            jdbc.update(
                    "update riders set last_seen_at=now()-interval '61 seconds' where id=?", rider);
            var stale = controller.snapshot(order);
            assertFalse(stale.containsKey("riderId"));
            assertEquals(false, stale.get("etaAvailable"));
            assertNull(stale.get("etaMinutes"));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
