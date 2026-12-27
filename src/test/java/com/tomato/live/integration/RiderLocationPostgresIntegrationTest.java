package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tomato.live.rider.service.RiderLocationService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.DriverManager;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

class RiderLocationPostgresIntegrationTest {
    @Test
    void olderAndDuplicatePingsCannotReplaceLatestLocation() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        String port = System.getenv("TOMATO_TEST_REDIS_PORT");
        assumeTrue(
                url != null && user != null && password != null && port != null,
                "Isolated PostgreSQL and Redis required");
        String schema = "tomato_location_test_" + UUID.randomUUID().toString().replace("-", "");
        var redis = new LettuceConnectionFactory("127.0.0.1", Integer.parseInt(port));
        redis.afterPropertiesSet();
        redis.start();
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
            var template = new StringRedisTemplate(redis);
            var service = new RiderLocationService(template, jdbc);
            var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
            UUID rider = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'RIDER')",
                    rider,
                    rider + "@test.invalid",
                    "fixture");
            jdbc.update("insert into riders(id,capacity) values(?,1)", rider);
            Instant latest = Instant.now().minusSeconds(2).truncatedTo(ChronoUnit.MICROS);
            tx.executeWithoutResult(s -> service.update(rider, 37, -122, 90, 3, latest));
            CountDownLatch start = new CountDownLatch(1);
            try (var pool = Executors.newFixedThreadPool(2)) {
                var stale =
                        pool.submit(
                                () -> {
                                    start.await();
                                    assertThrows(
                                            IllegalArgumentException.class,
                                            () ->
                                                    tx.executeWithoutResult(
                                                            s ->
                                                                    service.update(
                                                                            rider,
                                                                            38,
                                                                            -121,
                                                                            90,
                                                                            3,
                                                                            latest.minusSeconds(
                                                                                    5))));
                                    return true;
                                });
                var duplicate =
                        pool.submit(
                                () -> {
                                    start.await();
                                    tx.executeWithoutResult(
                                            s -> service.update(rider, 37, -122, 90, 3, latest));
                                    return true;
                                });
                start.countDown();
                assertTrue(stale.get(10, TimeUnit.SECONDS));
                assertTrue(duplicate.get(10, TimeUnit.SECONDS));
            }
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            tx.executeWithoutResult(
                                    s -> service.update(rider, 38, -121, 90, 3, latest)));
            assertEquals(
                    latest,
                    jdbc.queryForObject(
                            "select last_seen_at from riders where id=?",
                            (rs, n) -> rs.getTimestamp(1).toInstant(),
                            rider));
            assertEquals(
                    -122.0,
                    jdbc.queryForObject(
                            "select ST_X(location::geometry) from riders where id=?",
                            Double.class,
                            rider));
            var point =
                    template.opsForGeo().position("riders:locations", rider.toString()).getFirst();
            // Redis GEO stores quantized coordinates.
            assertEquals(-122.0, point.getX(), 0.000002);
            assertEquals(37.0, point.getY(), 0.000002);
        } finally {
            redis.destroy();
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
