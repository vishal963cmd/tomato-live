package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tomato.live.dispatch.service.DispatchService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.DriverManager;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** Uses actual PostgreSQL row locks and constraints in a disposable schema. */
class DispatchConcurrencyPostgresIntegrationTest {
    @Test
    void duplicateOffersAndConcurrentCapacityAreSerializedAndExpiredOfferAdvances()
            throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(
                url != null && !url.isBlank() && user != null && password != null,
                "Isolated PostgreSQL test database is not configured");
        String schema = "tomato_dispatch_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure()
                    .dataSource(url, user, password)
                    .schemas(schema, "public")
                    .defaultSchema(schema)
                    .createSchemas(true)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            var dataSource =
                    new DriverManagerDataSource(
                            url
                                    + (url.contains("?") ? "&" : "?")
                                    + "currentSchema="
                                    + schema
                                    + ",public",
                            user,
                            password);
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            TransactionTemplate tx =
                    new TransactionTemplate(new DataSourceTransactionManager(dataSource));
            DispatchService dispatch = new DispatchService(jdbc);

            UUID customer = UUID.randomUUID(), restaurant = UUID.randomUUID();
            UUID riderOne = UUID.randomUUID(), riderTwo = UUID.randomUUID();
            UUID orderOne = UUID.randomUUID(), orderTwo = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'CUSTOMER')",
                    customer,
                    customer + "@test.invalid",
                    "test");
            jdbc.update("insert into customers(id) values(?)", customer);
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'RESTAURANT')",
                    restaurant,
                    restaurant + "@test.invalid",
                    "test");
            jdbc.update(
                    "insert into restaurants(id,name,location,available)"
                        + " values(?,?,ST_SetSRID(ST_MakePoint(0,0),4326)::geography,true)",
                    restaurant,
                    "dispatch test");
            addRider(jdbc, riderOne, "one", 1, 0.0001);
            addRider(jdbc, riderTwo, "two", 1, 0.0002);
            addOrder(jdbc, orderOne, customer, restaurant);
            addOrder(jdbc, orderTwo, customer, restaurant);

            CountDownLatch start = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first =
                        pool.submit(
                                () -> {
                                    start.await();
                                    return tx.execute(status -> dispatch.offerNext(orderOne));
                                });
                var second =
                        pool.submit(
                                () -> {
                                    start.await();
                                    return tx.execute(status -> dispatch.offerNext(orderOne));
                                });
                start.countDown();
                int created =
                        (Boolean.TRUE.equals(first.get(10, TimeUnit.SECONDS)) ? 1 : 0)
                                + (Boolean.TRUE.equals(second.get(10, TimeUnit.SECONDS)) ? 1 : 0);
                assertEquals(1, created);
            }
            assertEquals(
                    1,
                    jdbc.queryForObject(
                                    "select count(*) from dispatch_offers where order_id=? and"
                                        + " accepted_at is null",
                                    Integer.class,
                                    orderOne)
                            .intValue());
            assertEquals(Boolean.TRUE, tx.execute(status -> dispatch.offerNext(orderTwo)));

            var offers =
                    jdbc.query(
                            "select id,order_id,rider_id from dispatch_offers where order_id in"
                                + " (?,?) and accepted_at is null order by (order_id=?) desc",
                            (rs, n) ->
                                    new Offer(
                                            (UUID) rs.getObject(1),
                                            (UUID) rs.getObject(2),
                                            (UUID) rs.getObject(3)),
                            orderOne,
                            orderTwo,
                            orderOne);
            assertEquals(2, offers.size());
            assertEquals(riderOne, offers.get(0).riderId());
            // Offers are capacity reservations, including before acceptance.
            assertEquals(riderTwo, offers.get(1).riderId());

            // Simulate competing offers already present in the database to exercise
            // acceptance fencing independently of the reservation selection policy.
            jdbc.update("update dispatch_offers set rider_id=? where id=?", riderOne, offers.get(1).id());

            CountDownLatch acceptStart = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var first =
                        pool.submit(
                                () ->
                                        acceptStartAndRun(
                                                acceptStart,
                                                tx,
                                                dispatch,
                                                riderOne,
                                                offers.get(0).id()));
                var second =
                        pool.submit(
                                () ->
                                        acceptStartAndRun(
                                                acceptStart,
                                                tx,
                                                dispatch,
                                                riderOne,
                                                offers.get(1).id()));
                acceptStart.countDown();
                int accepted =
                        (Boolean.TRUE.equals(first.get(10, TimeUnit.SECONDS)) ? 1 : 0)
                                + (Boolean.TRUE.equals(second.get(10, TimeUnit.SECONDS)) ? 1 : 0);
                assertEquals(1, accepted);
            }
            assertEquals(
                    1,
                    jdbc.queryForObject(
                                    "select count(*) from rider_assignments where rider_id=?",
                                    Integer.class,
                                    riderOne)
                            .intValue());
            assertEquals(
                    1,
                    jdbc.queryForObject("select count(*) from rider_assignments", Integer.class)
                            .intValue());

            UUID retryOrder =
                    jdbc.queryForObject(
                            "select order_id from dispatch_offers where accepted_at is null",
                            UUID.class);
            UUID assignedOrder =
                    jdbc.queryForObject(
                            "select order_id from rider_assignments where rider_id=?",
                            UUID.class,
                            riderOne);
            jdbc.update(
                    "update dispatch_offers set expires_at=now()-interval '1 second' where"
                        + " order_id=? and accepted_at is null",
                    retryOrder);
            assertEquals(1, tx.execute(status -> dispatch.expireAndRetry()).intValue());
            assertEquals(
                    1,
                    jdbc.queryForObject(
                                    "select count(*) from dispatch_offers where order_id=? and"
                                        + " rider_id=? and accepted_at is null and"
                                        + " expires_at>now()",
                                    Integer.class,
                                    retryOrder,
                                    riderTwo)
                            .intValue());
            UUID replacement =
                    jdbc.queryForObject(
                            """
                            select id from dispatch_offers
                            where order_id=? and rider_id=? and accepted_at is null and expires_at>now()
                            """,
                            UUID.class,
                            retryOrder,
                            riderTwo);
            UUID expired =
                    jdbc.queryForObject(
                            """
                            select id from dispatch_offers where order_id=? and rider_id=?
                            """,
                            UUID.class,
                            retryOrder,
                            riderOne);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> tx.executeWithoutResult(status -> dispatch.accept(riderOne, expired)));
            tx.executeWithoutResult(status -> dispatch.accept(riderTwo, replacement));
            assertEquals(
                    1,
                    jdbc.queryForObject(
                                    "select count(*) from rider_assignments where order_id=? and"
                                        + " rider_id=?",
                                    Integer.class,
                                    retryOrder,
                                    riderTwo)
                            .intValue());
            assertEquals(
                    1,
                    jdbc.queryForObject(
                                    "select count(*) from dispatch_offers where order_id=? and"
                                        + " accepted_at is not null",
                                    Integer.class,
                                    retryOrder)
                            .intValue());
            assertEquals(Boolean.FALSE, tx.execute(status -> dispatch.offerNext(assignedOrder)));

            // Historical assignments must not consume capacity after delivery.
            UUID nextOrder = UUID.randomUUID();
            addOrder(jdbc, nextOrder, customer, restaurant);
            jdbc.update("update orders set status='DELIVERED' where id=?", assignedOrder);
            assertEquals(Boolean.TRUE, tx.execute(status -> dispatch.offerNext(nextOrder)));
            assertEquals(
                    riderOne,
                    jdbc.queryForObject(
                            "select rider_id from dispatch_offers where order_id=? and accepted_at"
                                + " is null",
                            UUID.class,
                            nextOrder));
            UUID nextOffer =
                    jdbc.queryForObject(
                            "select id from dispatch_offers where order_id=? and accepted_at is"
                                + " null",
                            UUID.class,
                            nextOrder);
            jdbc.update(
                    "update riders set last_seen_at=now()-interval '61 seconds' where id=?",
                    riderOne);
            assertThrows(
                    IllegalArgumentException.class,
                    () -> tx.executeWithoutResult(status -> dispatch.accept(riderOne, nextOffer)));
            assertEquals(
                    0,
                    jdbc.queryForObject(
                                    "select count(*) from rider_assignments where order_id=?",
                                    Integer.class,
                                    nextOrder)
                            .intValue());
            jdbc.update("update riders set last_seen_at=now() where id=?", riderOne);

            // A cancelled order cannot receive an offer or be assigned.
            UUID cancelled = UUID.randomUUID();
            addOrder(jdbc, cancelled, customer, restaurant);
            jdbc.update("update orders set status='CANCELLED' where id=?", cancelled);
            assertEquals(Boolean.FALSE, tx.execute(status -> dispatch.offerNext(cancelled)));

            // A READY order with no available rider must be retried when a rider returns.
            UUID waiting = UUID.randomUUID();
            addOrder(jdbc, waiting, customer, restaurant);
            jdbc.update(
                    """
                    insert into outbox_events(id,aggregate_id,event_type,payload,status,published_at)
                    values(?,?,'ORDER_READY','{}'::jsonb,'PUBLISHED',now()-interval '31 seconds')
                    """,
                    UUID.randomUUID(),
                    waiting);
            jdbc.update("update riders set last_seen_at=now()-interval '61 seconds'");
            assertEquals(Boolean.FALSE, tx.execute(status -> dispatch.offerNext(waiting)));
            jdbc.update("update riders set last_seen_at=now() where id=?", riderOne);
            // The rider still has a live offer for nextOrder, so the capacity is reserved.
            assertEquals(Boolean.FALSE, tx.execute(status -> dispatch.offerNext(waiting)));
            jdbc.update(
                    "update dispatch_offers set expires_at=now()-interval '1 second' where id=?",
                    nextOffer);
            tx.executeWithoutResult(status -> dispatch.expireAndRetry());
            assertEquals(
                    1,
                    jdbc.queryForObject(
                                    """
                                    select count(*) from dispatch_offers where order_id=?
                                    and accepted_at is null and expires_at>now()
                                    """,
                                    Integer.class,
                                    waiting)
                            .intValue());
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }

    private static boolean acceptStartAndRun(
            CountDownLatch start,
            TransactionTemplate tx,
            DispatchService dispatch,
            UUID rider,
            UUID offer)
            throws Exception {
        start.await();
        try {
            return Boolean.TRUE.equals(
                    tx.execute(
                            status -> {
                                dispatch.accept(rider, offer);
                                return true;
                            }));
        } catch (RuntimeException expectedRaceLoss) {
            return false;
        }
    }

    private static void addRider(
            JdbcTemplate jdbc, UUID id, String suffix, int capacity, double longitude) {
        jdbc.update(
                "insert into users(id,email,password_hash,role) values(?,?,?,'RIDER')",
                id,
                "rider-" + suffix + "@test.invalid",
                "test");
        jdbc.update(
                "insert into riders(id,capacity,last_seen_at,location)"
                    + " values(?,?,now(),ST_SetSRID(ST_MakePoint(?,0),4326)::geography)",
                id,
                capacity,
                longitude);
    }

    private static void addOrder(JdbcTemplate jdbc, UUID id, UUID customer, UUID restaurant) {
        jdbc.update(
                "insert into orders(id,customer_id,restaurant_id,status,total)"
                    + " values(?,?,?,'READY',1.00)",
                id,
                customer,
                restaurant);
    }

    private record Offer(UUID id, UUID orderId, UUID riderId) {}
}
