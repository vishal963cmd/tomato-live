package com.tomato.live.tracking;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.service.OrderService;
import com.tomato.live.tracking.controller.OrderTrackingController;
import com.tomato.live.tracking.service.EtaService;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Delayed;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

class OrderTrackingControllerTest {
    @Test
    void rejectsCustomerWhoDoesNotOwnOrderBeforeOpeningStream() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        TestOrderService orders =
                new TestOrderService(
                        owner,
                        new OrderEntity(
                                orderId, owner, UUID.randomUUID(), new BigDecimal("12.50")));
        TestScheduler scheduler = new TestScheduler();
        OrderTrackingController controller = controller(orders, scheduler);

        assertThrows(
                IllegalArgumentException.class,
                () ->
                        controller.track(
                                orderId, authentication(other, Instant.now().plusSeconds(30))));
        assertEquals(0, scheduler.schedules);
    }

    @Test
    void reconnectCreatesAnotherOwnerScopedCurrentSnapshot() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        TestOrderService orders =
                new TestOrderService(
                        owner,
                        new OrderEntity(
                                orderId, owner, UUID.randomUUID(), new BigDecimal("12.50")));
        TestScheduler scheduler = new TestScheduler();
        OrderTrackingController controller = controller(orders, scheduler);

        controller.track(orderId, authentication(owner, Instant.now().plusSeconds(30)));
        controller.track(orderId, authentication(owner, Instant.now().plusSeconds(30)));

        assertEquals(2, orders.scopedReads);
        assertEquals(2, scheduler.schedules);
    }

    @Test
    void expiredAuthenticationProducesAnImmediatelyExpiringStream() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        TestOrderService orders =
                new TestOrderService(
                        owner,
                        new OrderEntity(
                                orderId, owner, UUID.randomUUID(), new BigDecimal("12.50")));
        SseEmitter emitter =
                controller(orders, new TestScheduler())
                        .track(orderId, authentication(owner, Instant.now().minusSeconds(1)));

        assertTrue(emitter.getTimeout() <= 1);
    }

    @Test
    void idleStreamIsWrittenToPeriodicallySoDisconnectCanBeDetected() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        TestOrderService orders =
                new TestOrderService(
                        owner,
                        new OrderEntity(
                                orderId, owner, UUID.randomUUID(), new BigDecimal("12.50")));
        TestScheduler scheduler = new TestScheduler();
        OrderTrackingController controller = controller(orders, scheduler);

        controller.track(orderId, authentication(owner, Instant.now().plusSeconds(30)));
        scheduler.runScheduledTask();

        assertEquals(
                2,
                orders.scopedReads,
                "scheduler must perform an owner-scoped read while sending the keepalive");
    }

    @Test
    void terminalOrderClosesAnUnchangedSnapshotOnNextPoll() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        OrderEntity order =
                new OrderEntity(orderId, owner, UUID.randomUUID(), new BigDecimal("12.50"));
        order.transition(com.tomato.live.order.state.OrderStatus.PLACED);
        order.transition(com.tomato.live.order.state.OrderStatus.ACCEPTED);
        order.transition(com.tomato.live.order.state.OrderStatus.READY);
        order.transition(com.tomato.live.order.state.OrderStatus.PICKED_UP);
        order.transition(com.tomato.live.order.state.OrderStatus.DELIVERED);
        TestOrderService orders = new TestOrderService(owner, order);
        TestScheduler scheduler = new TestScheduler();
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        OrderTrackingController controller = controller(orders, scheduler, metrics);
        controller.track(orderId, authentication(owner, Instant.now().plusSeconds(30)));

        scheduler.runScheduledTask();

        assertEquals(0.0, metrics.get("tomato.sse.active").gauge().value());
        assertTrue(scheduler.future.isCancelled());
    }

    @Test
    void activeStreamGaugeCountsOpenedStreams() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        TestOrderService orders =
                new TestOrderService(
                        owner,
                        new OrderEntity(
                                orderId, owner, UUID.randomUUID(), new BigDecimal("12.50")));
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        SseEmitter emitter =
                controller(orders, new TestScheduler(), metrics)
                        .track(orderId, authentication(owner, Instant.now().plusSeconds(30)));

        assertEquals(1.0, metrics.get("tomato.sse.active").gauge().value());
        assertNotNull(emitter);
    }

    @Test
    void applicationShutdownCompletesStreamsAndCancelsPolling() {
        UUID orderId = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        TestOrderService orders =
                new TestOrderService(
                        owner,
                        new OrderEntity(
                                orderId, owner, UUID.randomUUID(), new BigDecimal("12.50")));
        SimpleMeterRegistry metrics = new SimpleMeterRegistry();
        TestScheduler scheduler = new TestScheduler();
        OrderTrackingController controller = controller(orders, scheduler, metrics);
        controller.track(orderId, authentication(owner, Instant.now().plusSeconds(30)));

        controller.closeActiveStreamsOnShutdown();

        assertEquals(0.0, metrics.get("tomato.sse.active").gauge().value());
        assertTrue(scheduler.future.isCancelled());
    }

    private OrderTrackingController controller(TestOrderService orders, TestScheduler scheduler) {
        return controller(orders, scheduler, new SimpleMeterRegistry());
    }

    private OrderTrackingController controller(
            TestOrderService orders, TestScheduler scheduler, MeterRegistry metrics) {
        JdbcTemplate jdbc =
                new JdbcTemplate() {
                    @Override
                    public <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... args) {
                        return List.of();
                    }
                };
        EtaService eta =
                new EtaService(jdbc, 20, 5) {
                    @Override
                    public Estimate estimate(UUID order) {
                        return new Estimate(false, null, "No verified location");
                    }
                };
        return new OrderTrackingController(orders, jdbc, scheduler, eta, 900, metrics);
    }

    private UsernamePasswordAuthenticationToken authentication(UUID user, Instant expiry) {
        var authentication =
                new UsernamePasswordAuthenticationToken(user.toString(), null, List.of());
        authentication.setDetails(expiry);
        return authentication;
    }

    private static final class TestOrderService extends OrderService {
        private final UUID owner;
        private final OrderEntity order;
        private int scopedReads;

        private TestOrderService(UUID owner, OrderEntity order) {
            super(null, null, null);
            this.owner = owner;
            this.order = order;
        }

        @Override
        public OrderEntity findOwned(UUID id, UUID user) {
            scopedReads++;
            if (!order.getId().equals(id) || !owner.equals(user))
                throw new IllegalArgumentException("Order not found");
            return order;
        }
    }

    private static final class TestScheduler extends ThreadPoolTaskScheduler {
        private int schedules;
        private Runnable task;
        private TestFuture future;

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable task, Duration period) {
            schedules++;
            this.task = task;
            future = new TestFuture();
            return future;
        }

        private void runScheduledTask() {
            task.run();
        }
    }

    private static final class TestFuture implements ScheduledFuture<Object> {
        private final AtomicBoolean cancelled = new AtomicBoolean();

        @Override
        public long getDelay(TimeUnit unit) {
            return 0;
        }

        @Override
        public int compareTo(Delayed other) {
            return 0;
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            return cancelled.compareAndSet(false, true);
        }

        @Override
        public boolean isCancelled() {
            return cancelled.get();
        }

        @Override
        public boolean isDone() {
            return cancelled.get();
        }

        @Override
        public Object get() throws InterruptedException, ExecutionException {
            throw new ExecutionException(new IllegalStateException("not scheduled"));
        }

        @Override
        public Object get(long timeout, TimeUnit unit)
                throws InterruptedException, ExecutionException, TimeoutException {
            throw new ExecutionException(new IllegalStateException("not scheduled"));
        }
    }
}
