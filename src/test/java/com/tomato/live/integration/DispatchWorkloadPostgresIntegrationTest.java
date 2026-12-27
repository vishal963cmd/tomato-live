package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.ConnectionFactory;
import com.tomato.live.dispatch.outbox.OutboxPublisher;
import com.tomato.live.dispatch.service.DispatchService;
import com.tomato.live.dispatch.worker.DispatchWorker;
import com.tomato.live.rider.service.RiderLocationService;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Disposable dispatch-layer workload. This does not exercise HTTP or establish daily capacity. */
class DispatchWorkloadPostgresIntegrationTest {
    @Test
    void queuedDispatchWithMovingRiders() throws Exception {
        assumeTrue("1".equals(System.getenv("TOMATO_TEST_DISPATCH_WORKLOAD")));
        assumeTrue("1".equals(System.getenv("TOMATO_TEST_ISOLATED_BROKER")));
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        String schema = "tomato_workload_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(url, user, password).schemas(schema, "public")
                .defaultSchema(schema).createSchemas(true).locations("classpath:db/migration")
                .load().migrate();
        try {
            HikariConfig pool = new HikariConfig();
            pool.setJdbcUrl(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema + ",public");
            pool.setUsername(user);
            pool.setPassword(password);
            pool.setMaximumPoolSize(20);
            try (var ds = new HikariDataSource(pool)) {
                var jdbc = new JdbcTemplate(ds);
                var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
                var redis = new LettuceConnectionFactory("127.0.0.1",
                        Integer.parseInt(System.getenv("TOMATO_TEST_REDIS_PORT")));
                redis.afterPropertiesSet();
                redis.start();
                var rabbitFactory = new CachingConnectionFactory(System.getenv("TOMATO_TEST_RABBIT_HOST"),
                        Integer.parseInt(System.getenv("TOMATO_TEST_RABBIT_PORT")));
                rabbitFactory.setUsername(System.getenv("TOMATO_TEST_RABBIT_USER"));
                rabbitFactory.setPassword(System.getenv("TOMATO_TEST_RABBIT_PASSWORD"));
                rabbitFactory.setPublisherConfirmType(CachingConnectionFactory.ConfirmType.CORRELATED);
                rabbitFactory.setPublisherReturns(true);
                try {
                    var rabbit = new RabbitTemplate(rabbitFactory);
                    rabbit.setMandatory(true);
                    new RabbitAdmin(rabbitFactory).declareQueue(new Queue("tomato.dispatch", true));
                    var nativeFactory = new ConnectionFactory();
                    nativeFactory.setHost(System.getenv("TOMATO_TEST_RABBIT_HOST"));
                    nativeFactory.setPort(Integer.parseInt(System.getenv("TOMATO_TEST_RABBIT_PORT")));
                    nativeFactory.setUsername(System.getenv("TOMATO_TEST_RABBIT_USER"));
                    nativeFactory.setPassword(System.getenv("TOMATO_TEST_RABBIT_PASSWORD"));
                    var location = new RiderLocationService(new StringRedisTemplate(redis), jdbc);
                    var reports = new ArrayList<Map<String, Object>>();
                    reports.add(runScenario(jdbc, tx, rabbit, nativeFactory, location, 300, 120));
                    reports.add(runScenario(jdbc, tx, rabbit, nativeFactory, location, 200, 20));
                    Files.createDirectories(Path.of("target"));
                    new ObjectMapper().writerWithDefaultPrettyPrinter()
                            .writeValue(Path.of("target/dispatch-workload.json").toFile(), reports);
                    System.out.println("Dispatch workload results: " + new ObjectMapper().writeValueAsString(reports));
                } finally {
                    rabbitFactory.destroy();
                    redis.destroy();
                }
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }

    private static Map<String, Object> runScenario(JdbcTemplate jdbc, TransactionTemplate tx,
            RabbitTemplate rabbit, ConnectionFactory broker, RiderLocationService location,
            int count, int durationSeconds) throws Exception {
        UUID customer = UUID.randomUUID(), restaurant = UUID.randomUUID();
        jdbc.update("insert into users(id,email,password_hash,role) values(?,?,?,'CUSTOMER')",
                customer, customer + "@test.invalid", "fixture");
        jdbc.update("insert into customers(id) values(?)", customer);
        jdbc.update("insert into users(id,email,password_hash,role) values(?,?,?,'RESTAURANT')",
                restaurant, restaurant + "@test.invalid", "fixture");
        jdbc.update("insert into restaurants(id,name,location,available) values(?,?,ST_SetSRID(ST_MakePoint(0,0),4326)::geography,true)",
                restaurant, "workload");
        var riders = new ArrayList<UUID>();
        for (int i = 0; i < 100; i++) {
            UUID rider = UUID.randomUUID();
            riders.add(rider);
            jdbc.update("insert into users(id,email,password_hash,role) values(?,?,?,'RIDER')",
                    rider, rider + "@test.invalid", "fixture");
            jdbc.update("""
                    insert into riders(id,capacity,last_seen_at,location)
                    values(?,2,now()-interval '5 seconds',ST_SetSRID(ST_MakePoint(?,0),4326)::geography)
                    """, rider, i * 0.00001);
        }
        var dispatch = new DispatchService(jdbc) {
            @Override public boolean offerNext(UUID order) {
                return Boolean.TRUE.equals(tx.execute(status -> super.offerNext(order)));
            }
        };
        var worker = new DispatchWorker(dispatch, rabbit);
        var publisher = new OutboxPublisher(jdbc, rabbit);
        var submitted = new ConcurrentHashMap<UUID, Long>();
        var latency = Collections.synchronizedList(new ArrayList<Double>());
        var done = new AtomicInteger();
        var peakRiderLoad = new AtomicInteger();
        var stop = new AtomicBoolean();
        var failure = new AtomicReference<Throwable>();
        var threads = Executors.newFixedThreadPool(6);
        long start = System.nanoTime();
        try {
            threads.submit(() -> {
                try {
                    while (!stop.get()) {
                        tx.executeWithoutResult(status -> publisher.publishBatch());
                        Thread.sleep(10);
                    }
                } catch (Throwable e) { if (!stop.get()) failure.compareAndSet(null, e); }
            });
            for (int n = 0; n < 4; n++) {
                threads.submit(() -> {
                    try (var connection = broker.newConnection(); var channel = connection.createChannel()) {
                        while (!stop.get()) {
                            var delivery = channel.basicGet("tomato.dispatch", false);
                            if (delivery == null) { Thread.sleep(10); continue; }
                            UUID order = UUID.fromString(new String(delivery.getBody(), StandardCharsets.UTF_8));
                            var properties = new MessageProperties();
                            properties.setDeliveryTag(delivery.getEnvelope().getDeliveryTag());
                            worker.dispatch(new Message(delivery.getBody(), properties), channel);
                            tx.executeWithoutResult(status -> {
                                var offer = jdbc.queryForMap("select id,rider_id from dispatch_offers where order_id=? and accepted_at is null and expires_at>now()", order);
                                dispatch.accept((UUID) offer.get("rider_id"), (UUID) offer.get("id"));
                                int load = jdbc.queryForObject("""
                                        select count(*) from rider_assignments a join orders o on o.id=a.order_id
                                        where a.rider_id=? and o.status not in ('DELIVERED','CANCELLED')
                                        """, Integer.class, offer.get("rider_id"));
                                peakRiderLoad.accumulateAndGet(load, Math::max);
                                if (load > 2) throw new AssertionError("Rider capacity exceeded");
                                jdbc.update("update orders set status='DELIVERED' where id=?", order);
                            });
                            latency.add((System.nanoTime() - submitted.get(order)) / 1_000_000.0);
                            done.incrementAndGet();
                        }
                    } catch (Throwable e) { if (!stop.get()) failure.compareAndSet(null, e); }
                });
            }
            threads.submit(() -> {
                try {
                    for (int tick = 0; !stop.get(); tick++) {
                        for (int i = 0; i < riders.size(); i++) {
                            UUID rider = riders.get(i);
                            double angle = tick * 0.04 + i * 0.31;
                            double centerLng = i * 0.00001;
                            double lat = 0.00025 * Math.sin(angle);
                            double lng = centerLng + 0.00025 * Math.cos(angle);
                            double heading = Math.toDegrees(angle + Math.PI / 2) % 360;
                            tx.executeWithoutResult(status -> location.update(
                                    rider, lat, lng, heading, 1.36, Instant.now()));
                        }
                        Thread.sleep(5000);
                    }
                } catch (Throwable e) { if (!stop.get()) failure.compareAndSet(null, e); }
            });
            for (int i = 0; i < count; i++) {
                long due = start + TimeUnit.SECONDS.toNanos(durationSeconds) * i / count;
                long wait = due - System.nanoTime();
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait);
                if (failure.get() != null) throw new AssertionError("Workload worker failed", failure.get());
                UUID order = UUID.randomUUID();
                submitted.put(order, System.nanoTime());
                tx.executeWithoutResult(status -> {
                    jdbc.update("insert into orders(id,customer_id,restaurant_id,status,total) values(?,?,?,'READY',1)", order, customer, restaurant);
                    jdbc.update("insert into outbox_events(id,aggregate_id,event_type,payload) values(?,?,'ORDER_READY','{}'::jsonb)", UUID.randomUUID(), order);
                });
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
            while (done.get() < count && failure.get() == null && System.nanoTime() < deadline) Thread.sleep(50);
            if (failure.get() != null) throw new AssertionError("Workload worker failed", failure.get());
            assertEquals(count, done.get(), "All queued orders must complete");
            int assignments = jdbc.queryForObject("select count(*) from rider_assignments where order_id in (select id from orders where customer_id=?)", Integer.class, customer);
            int distinctAssignments = jdbc.queryForObject("select count(distinct order_id) from rider_assignments where order_id in (select id from orders where customer_id=?)", Integer.class, customer);
            assertEquals(count, distinctAssignments);
            assertEquals(distinctAssignments, assignments);
            assertEquals(0, jdbc.queryForObject("select count(*) from (select a.rider_id from rider_assignments a join orders o on o.id=a.order_id where o.status not in ('DELIVERED','CANCELLED') group by a.rider_id having count(*)>2) v", Integer.class));
            double seconds = (System.nanoTime() - start) / 1_000_000_000.0;
            var result = new LinkedHashMap<String, Object>();
            result.put("scope", "queued dispatch with database-seeded orders; no HTTP");
            result.put("riders", riders.size()); result.put("completed", done.get());
            result.put("seconds", Math.round(seconds * 100) / 100.0);
            result.put("completedPerSecond", Math.round(count / seconds * 100) / 100.0);
            latency.sort(Double::compareTo);
            result.put("dispatchP50Ms", percentile(latency, .50));
            result.put("dispatchP95Ms", percentile(latency, .95));
            result.put("dispatchP99Ms", percentile(latency, .99));
            result.put("duplicateAssignments", assignments - distinctAssignments);
            result.put("peakObservedRiderLoad", peakRiderLoad.get());
            result.put("capacityViolations", peakRiderLoad.get() > 2 ? 1 : 0);
            return result;
        } finally {
            stop.set(true);
            threads.shutdownNow();
            threads.awaitTermination(15, TimeUnit.SECONDS);
        }
    }

    private static double percentile(List<Double> values, double fraction) {
        return Math.round(values.get((int) Math.ceil(values.size() * fraction) - 1) * 100) / 100.0;
    }
}
