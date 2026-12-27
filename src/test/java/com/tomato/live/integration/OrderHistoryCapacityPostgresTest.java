package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Database-only measurement. Requires the disposable database created by the runner. */
class OrderHistoryCapacityPostgresTest {
    @Test
    void measureHistoryReads() throws Exception {
        assumeTrue(
                "1".equals(System.getenv("TOMATO_TEST_CAPACITY_DB")),
                "Disposable capacity database required");
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        Flyway.configure().dataSource(url, user, password).load().migrate();
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        jdbc.update(
                """
                insert into users(id,email,password_hash,role)
                select md5('capacity-customer-'||i)::uuid,'customer-'||i||'@test.invalid','fixture','CUSTOMER'
                from generate_series(1,1000) i
                """);
        jdbc.update("insert into customers(id) select id from users");
        UUID restaurant = UUID.randomUUID();
        jdbc.update(
                "insert into users(id,email,password_hash,role) values(?,?,'fixture','RESTAURANT')",
                restaurant,
                restaurant + "@test.invalid");
        jdbc.update("insert into restaurants(id,name) values(?,'capacity fixture')", restaurant);
        jdbc.update(
                """
                insert into orders(id,customer_id,restaurant_id,status,total,created_at)
                select md5('capacity-order-'||i)::uuid,md5('capacity-customer-'||((i-1)%1000+1))::uuid,
                       ?,'DELIVERED',12.50,now()-(i * interval '1 second')
                from generate_series(1,50000) i
                """,
                restaurant);
        jdbc.execute("analyze orders");
        int requests = 1000;
        long[] nanos = new long[requests];
        var peakConnections = new AtomicInteger();
        var peakWaitingLocks = new AtomicInteger();
        var samples = new AtomicInteger();
        var samplingFailure = new AtomicReference<RuntimeException>();
        var sampler = Executors.newSingleThreadScheduledExecutor();
        sampler.scheduleAtFixedRate(
                () -> {
                    try {
                        int connections =
                                jdbc.queryForObject(
                                        """
                                        select count(*) from pg_stat_activity where datname=current_database()
                                        """,
                                        Integer.class);
                        int waiting =
                                jdbc.queryForObject(
                                        """
                                        select count(*) from pg_locks l join pg_stat_activity a on a.pid=l.pid
                                        where a.datname=current_database() and not l.granted
                                        """,
                                        Integer.class);
                        peakConnections.accumulateAndGet(connections, Math::max);
                        peakWaitingLocks.accumulateAndGet(waiting, Math::max);
                        samples.incrementAndGet();
                    } catch (RuntimeException failure) {
                        samplingFailure.compareAndSet(null, failure);
                    }
                },
                0,
                200,
                TimeUnit.MILLISECONDS);
        long start = System.nanoTime();
        try (var workers = Executors.newFixedThreadPool(8)) {
            var tasks = new java.util.ArrayList<java.util.concurrent.Future<?>>();
            for (int i = 0; i < requests; i++) {
                final int index = i;
                tasks.add(
                        workers.submit(
                                () -> {
                                    long before = System.nanoTime();
                                    int count =
                                            jdbc.query(
                                                            "select id,status,total from orders"
                                                                + " where"
                                                                + " customer_id=md5('capacity-customer-'||?)::uuid"
                                                                + " order by created_at desc",
                                                            (rs, row) ->
                                                                    rs.getObject(1, UUID.class),
                                                            index % 1000 + 1)
                                                    .size();
                                    assertEquals(50, count);
                                    nanos[index] = System.nanoTime() - before;
                                }));
            }
            for (var task : tasks) task.get(60, TimeUnit.SECONDS);
        } finally {
            sampler.shutdownNow();
            sampler.awaitTermination(10, TimeUnit.SECONDS);
        }
        if (samplingFailure.get() != null) throw samplingFailure.get();
        double seconds = (System.nanoTime() - start) / 1e9;
        Arrays.sort(nanos);
        String report =
                String.format(
                        java.util.Locale.ROOT,
                        "{\"scope\":\"postgres-history-read-only\",\"orders\":50000,\"requests\":%d,\"workers\":8,\"seconds\":%.3f,\"requestsPerSecond\":%.2f,\"p50Ms\":%.2f,\"p95Ms\":%.2f,\"p99Ms\":%.2f,\"errors\":0,\"postgresSamples\":%d,\"peakConnections\":%d,\"peakWaitingLocks\":%d}",
                        requests,
                        seconds,
                        requests / seconds,
                        nanos[499] / 1e6,
                        nanos[949] / 1e6,
                        nanos[989] / 1e6,
                        samples.get(),
                        peakConnections.get(),
                        peakWaitingLocks.get());
        Files.createDirectories(Path.of("target"));
        Files.writeString(Path.of("target", "capacity-db-report.json"), report);
        System.out.println("CAPACITY_DB_RESULT " + report);
    }
}
