package com.tomato.live.tracking.controller;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.service.OrderService;
import com.tomato.live.order.state.OrderStatus;
import com.tomato.live.tracking.service.EtaService;
import com.tomato.live.tracking.service.StreamCapacity;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Delayed;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/** Tests tracking publication and cleanup without testing authentication. */
class TrackingPublicationTest {
    @Test
    void publishesChangedLocationEtaAndTerminalStatus() {
        UUID id = UUID.randomUUID(), customer = UUID.randomUUID();
        var order = new OrderEntity(id, customer, UUID.randomUUID(), BigDecimal.TEN);
        order.transition(OrderStatus.PLACED);
        order.transition(OrderStatus.ACCEPTED);
        order.transition(OrderStatus.READY);
        order.transition(OrderStatus.PICKED_UP);
        var locations = new AtomicReference<>(Map.<String, Object>of("lat", 12.0, "lng", 77.0));
        var jdbc = new JdbcTemplate() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                return (List<T>) List.of(locations.get());
            }
        };
        var estimates = new AtomicInteger();
        var eta = new EtaService(jdbc, 20, 5) {
            @Override
            public Estimate estimate(UUID orderId) {
                return switch (estimates.getAndIncrement()) {
                    case 0 -> new Estimate(true, 8, "distance");
                    case 1 -> new Estimate(true, 5, "distance");
                    default -> new Estimate(false, null, "delivered");
                };
            }
        };
        var controller = controller(order, jdbc, eta);
        var emitter = new RecordingEmitter();
        ReflectionTestUtils.invokeMethod(controller, "publish", id, customer, emitter);
        locations.set(Map.of("lat", 12.01, "lng", 77.01));
        ReflectionTestUtils.invokeMethod(controller, "publish", id, customer, emitter);
        order.transition(OrderStatus.DELIVERED);
        ReflectionTestUtils.invokeMethod(controller, "publish", id, customer, emitter);

        assertEquals(3, emitter.events.size());
        var first = payload(emitter.events.get(0));
        var second = payload(emitter.events.get(1));
        var last = payload(emitter.events.get(2));
        assertEquals("PICKED_UP", first.get("status"));
        assertEquals(12.0, first.get("lat"));
        assertEquals(8, first.get("etaMinutes"));
        assertEquals(12.01, second.get("lat"));
        assertEquals(5, second.get("etaMinutes"));
        assertEquals("DELIVERED", last.get("status"));
        assertTrue(emitter.completed);
    }

    @Test
    @SuppressWarnings("unchecked")
    void failedSendReleasesStreamResources() {
        UUID id = UUID.randomUUID(), customer = UUID.randomUUID();
        var order = new OrderEntity(id, customer, UUID.randomUUID(), BigDecimal.TEN);
        var jdbc = new JdbcTemplate() {
            @Override
            public <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
                return List.of();
            }
        };
        var eta = new EtaService(jdbc, 20, 5) {
            @Override
            public Estimate estimate(UUID orderId) {
                return new Estimate(false, null, "unavailable");
            }
        };
        var controller = controller(order, jdbc, eta);
        var emitter = new RecordingEmitter();
        emitter.fail = true;
        var polling = new TestFuture();
        var streams = (Map<SseEmitter, ScheduledFuture<?>>)
                ReflectionTestUtils.getField(controller, "activeStreams");
        var capacity = (StreamCapacity) ReflectionTestUtils.getField(controller, "capacity");
        var active = (AtomicInteger) ReflectionTestUtils.getField(controller, "activeCount");
        assertTrue(capacity.acquire());
        active.incrementAndGet();
        streams.put(emitter, polling);

        ReflectionTestUtils.invokeMethod(controller, "publish", id, customer, emitter);

        assertTrue(polling.isCancelled());
        assertInstanceOf(IOException.class, emitter.error);
        assertTrue(streams.isEmpty());
        assertEquals(0, active.get());
        assertTrue(capacity.acquire());
        capacity.release();
    }

    private static OrderTrackingController controller(OrderEntity order, JdbcTemplate jdbc,
            EtaService eta) {
        var orders = new OrderService(null, null, jdbc) {
            @Override
            public OrderEntity findOwned(UUID id, UUID customer) {
                return order;
            }
        };
        return new OrderTrackingController(orders, jdbc, null, eta, 900, new SimpleMeterRegistry());
    }

    private static Map<?, ?> payload(SseEmitter.SseEventBuilder event) {
        return event.build().stream().map(data -> data.getData()).filter(Map.class::isInstance)
                .map(data -> (Map<?, ?>) data).findFirst().orElseThrow();
    }

    private static final class RecordingEmitter extends SseEmitter {
        final List<SseEventBuilder> events = new ArrayList<>();
        boolean completed;
        boolean fail;
        Throwable error;

        @Override
        public void send(SseEventBuilder event) throws IOException {
            if (fail) throw new IOException("disconnected");
            events.add(event);
        }

        @Override
        public void complete() {
            completed = true;
        }

        @Override
        public void completeWithError(Throwable failure) {
            error = failure;
        }
    }

    private static final class TestFuture extends FutureTask<Void> implements ScheduledFuture<Void> {
        TestFuture() {
            super(() -> null);
        }

        @Override
        public long getDelay(TimeUnit unit) {
            return 0;
        }

        @Override
        public int compareTo(Delayed other) {
            return 0;
        }
    }
}
