package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tomato.live.dispatch.service.DispatchPolicy;
import com.tomato.live.dispatch.service.DispatchService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.DriverManager;
import java.util.UUID;

class DispatchPolicyPostgresIntegrationTest {
    @Test
    void batchesOnlyCompatibleOrdersAndCapsAtTwo() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(url != null && user != null && password != null, "Isolated PostgreSQL required");
        String schema = "tomato_policy_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure()
                    .dataSource(url, user, password)
                    .schemas(schema, "public")
                    .defaultSchema(schema)
                    .createSchemas(true)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            var ds =
                    new DriverManagerDataSource(
                            url
                                    + (url.contains("?") ? "&" : "?")
                                    + "currentSchema="
                                    + schema
                                    + ",public",
                            user,
                            password);
            var jdbc = new JdbcTemplate(ds);
            var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
            var dispatch = new DispatchService(jdbc, new DispatchPolicy(true, true, 1000, 2000));
            UUID customer = UUID.randomUUID(),
                    restaurant = UUID.randomUUID(),
                    rider = UUID.randomUUID();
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
                        + " values(?,3,now(),ST_SetSRID(ST_MakePoint(0,0),4326)::geography)",
                    rider);
            UUID first = addOrder(jdbc, customer, restaurant, 0.001);
            UUID second = addOrder(jdbc, customer, restaurant, 0.002);
            UUID distant = addOrder(jdbc, customer, restaurant, 0.1);
            UUID third = addOrder(jdbc, customer, restaurant, 0.003);
            assertTrue(Boolean.TRUE.equals(tx.execute(s -> dispatch.offerNext(first))));
            UUID firstOffer = offer(jdbc, first);
            tx.executeWithoutResult(s -> dispatch.accept(rider, firstOffer));
            assertFalse(Boolean.TRUE.equals(tx.execute(s -> dispatch.offerNext(distant))));
            assertTrue(Boolean.TRUE.equals(tx.execute(s -> dispatch.offerNext(second))));
            UUID secondOffer = offer(jdbc, second);
            tx.executeWithoutResult(s -> dispatch.accept(rider, secondOffer));
            assertFalse(Boolean.TRUE.equals(tx.execute(s -> dispatch.offerNext(third))));
            assertEquals(
                    2,
                    jdbc.queryForObject(
                            "select count(*) from rider_assignments where rider_id=?",
                            Integer.class,
                            rider));

            for (UUID waiting : new UUID[] {distant, third}) {
                jdbc.update(
                        """
                        insert into outbox_events(id,aggregate_id,event_type,payload,status,published_at)
                        values(?,?,'ORDER_READY','{}'::jsonb,'PUBLISHED',now()-interval '31 seconds')
                        """,
                        UUID.randomUUID(),
                        waiting);
            }
            var pageOne = dispatch.recoveryPage(null, 1);
            assertEquals(1, pageOne.size());
            var pageTwo = dispatch.recoveryPage(pageOne.getLast(), 1);
            assertEquals(1, pageTwo.size());
            assertEquals(
                    java.util.Set.of(distant, third),
                    java.util.Set.of(pageOne.getFirst(), pageTwo.getFirst()));
            assertTrue(dispatch.recoveryPage(pageTwo.getLast(), 1).isEmpty());

            // With surge enabled, a quieter rider can be preferred over a closer
            // rider when the nearby READY backlog is large relative to supply.
            UUID quietRider = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'RIDER')",
                    quietRider,
                    quietRider + "@test.invalid",
                    "fixture");
            jdbc.update(
                    "insert into riders(id,capacity,last_seen_at,location)"
                        + " values(?,2,now(),ST_SetSRID(ST_MakePoint(0.03,0),4326)::geography)",
                    quietRider);
            for (int i = 0; i < 24; i++) addOrder(jdbc, customer, restaurant, 0.001);
            var surge = new DispatchService(jdbc, new DispatchPolicy(false, true, 1000, 2000));
            UUID surgeOrder = addOrder(jdbc, customer, restaurant, 0.001);
            assertTrue(Boolean.TRUE.equals(tx.execute(s -> surge.offerNext(surgeOrder))));
            assertEquals(
                    quietRider,
                    jdbc.queryForObject(
                            "select rider_id from dispatch_offers where order_id=?",
                            UUID.class,
                            surgeOrder));
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }

    private UUID addOrder(JdbcTemplate jdbc, UUID customer, UUID restaurant, double longitude) {
        UUID id = UUID.randomUUID();
        jdbc.update(
                "insert into"
                    + " orders(id,customer_id,restaurant_id,status,total,delivery_latitude,delivery_longitude)"
                    + " values(?,?,?,'READY',1,0,?)",
                id,
                customer,
                restaurant,
                longitude);
        return id;
    }

    private UUID offer(JdbcTemplate jdbc, UUID order) {
        return jdbc.queryForObject(
                "select id from dispatch_offers where order_id=?", UUID.class, order);
    }
}
