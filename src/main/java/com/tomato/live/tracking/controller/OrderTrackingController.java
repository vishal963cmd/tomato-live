package com.tomato.live.tracking.controller;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.service.OrderService;
import com.tomato.live.order.state.OrderStatus;
import com.tomato.live.tracking.service.EtaService;
import com.tomato.live.tracking.service.StreamCapacity;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import jakarta.annotation.PreDestroy;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.atomic.AtomicInteger;

@RestController
public class OrderTrackingController {
    private final OrderService orders;
    private final JdbcTemplate jdbc;
    private final ThreadPoolTaskScheduler scheduler;
    private final EtaService eta;
    private final long maxStreamSeconds;
    private final AtomicInteger activeCount = new AtomicInteger();
    private final StreamCapacity capacity;
    private final Counter rejected;
    private final Object lifecycle = new Object();
    private final Map<SseEmitter, ScheduledFuture<?>> activeStreams = new ConcurrentHashMap<>();

    public OrderTrackingController(
            OrderService orders,
            JdbcTemplate jdbc,
            ThreadPoolTaskScheduler scheduler,
            EtaService eta,
            @Value("${app.tracking.max-stream-seconds:900}") long maxStreamSeconds,
            MeterRegistry metrics) {
        this(orders, jdbc, scheduler, eta, maxStreamSeconds, 1000, metrics);
    }

    @Autowired
    public OrderTrackingController(
            OrderService orders,
            JdbcTemplate jdbc,
            @org.springframework.beans.factory.annotation.Qualifier("trackingScheduler")
                    ThreadPoolTaskScheduler scheduler,
            EtaService eta,
            @Value("${app.tracking.max-stream-seconds:900}") long maxStreamSeconds,
            @Value("${app.tracking.max-streams:1000}") int maxStreams,
            MeterRegistry metrics) {
        if (maxStreamSeconds <= 0)
            throw new IllegalArgumentException("SSE stream lifetime must be positive");
        this.orders = orders;
        this.jdbc = jdbc;
        this.scheduler = scheduler;
        this.eta = eta;
        this.maxStreamSeconds = maxStreamSeconds;
        this.capacity = new StreamCapacity(maxStreams);
        this.rejected = metrics.counter("tomato.sse.rejected");
        metrics.gauge("tomato.sse.active", activeCount);
    }

    @GetMapping(value = "/api/orders/{id}/track", produces = "text/event-stream")
    public SseEmitter track(@PathVariable UUID id, Authentication authentication) {
        UUID customer = UUID.fromString(authentication.getName());
        OrderEntity initial = orders.findOwned(id, customer);
        Instant now = Instant.now();
        Instant tokenExpiry =
                authentication.getDetails() instanceof Instant expiry
                        ? expiry
                        : now.plusSeconds(maxStreamSeconds);
        long remainingMillis =
                Math.max(
                        1,
                        Math.min(
                                maxStreamSeconds * 1000,
                                Duration.between(now, tokenExpiry).toMillis()));
        SseEmitter emitter = new SseEmitter(remainingMillis);
        synchronized (lifecycle) {
            if (!capacity.acquire()) {
                rejected.increment();
                throw new ResponseStatusException(
                        HttpStatus.SERVICE_UNAVAILABLE, "Tracking capacity unavailable");
            }
            try {
                ScheduledFuture<?> polling =
                        scheduler.scheduleAtFixedRate(
                                () -> {
                                    if (activeStreams.containsKey(emitter))
                                        publish(id, customer, emitter);
                                },
                                Duration.ofSeconds(5));
                if (polling == null)
                    throw new IllegalStateException("Tracking scheduler unavailable");
                activeStreams.put(emitter, polling);
                activeCount.incrementAndGet();
            } catch (RuntimeException failure) {
                capacity.release();
                throw failure;
            }
        }
        Runnable cleanup = () -> cleanup(emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(error -> cleanup.run());
        try {
            emitter.send(SseEmitter.event().name("snapshot").data(snapshot(initial)));
            if (tokenExpiry.isBefore(now) || tokenExpiry.equals(now)) emitter.complete();
        } catch (Exception failure) {
            cleanup.run();
            emitter.completeWithError(failure);
        }
        return emitter;
    }

    private void publish(UUID orderId, UUID customerId, SseEmitter emitter) {
        try {
            OrderEntity order = orders.findOwned(orderId, customerId);
            Map<String, Object> update = snapshot(order);
            emitter.send(SseEmitter.event().name("order-update").data(update));
            if (order.getStatus() == OrderStatus.DELIVERED
                    || order.getStatus() == OrderStatus.CANCELLED) {
                emitter.complete();
                cleanup(emitter);
            }
        } catch (Exception failure) {
            cleanup(emitter);
            emitter.completeWithError(failure);
        }
    }

    Map<String, Object> snapshot(OrderEntity order) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", order.getId().toString());
        data.put("status", order.getStatus().name());
        data.put("total", order.getTotal());
        data.put("updatedAt", order.getUpdatedAt().toString());
        var locations =
                jdbc.query(
                        """
                        select r.id, ST_Y(r.location::geometry) lat, ST_X(r.location::geometry) lng
                        from riders r join rider_assignments a on a.rider_id=r.id
                        where a.order_id=? and r.location is not null and r.last_seen_at>now()-interval '60 seconds'
                        """,
                        (rs, row) ->
                                Map.<String, Object>of(
                                        "riderId",
                                        rs.getString("id"),
                                        "lat",
                                        rs.getDouble("lat"),
                                        "lng",
                                        rs.getDouble("lng")),
                        order.getId());
        if (!locations.isEmpty()) data.putAll(locations.getFirst());
        EtaService.Estimate estimate = eta.estimate(order.getId());
        data.put("etaAvailable", estimate.available());
        data.put("etaMinutes", estimate.etaMinutes());
        data.put("etaBasis", estimate.basis());
        return data;
    }

    private void cleanup(SseEmitter emitter) {
        ScheduledFuture<?> polling = activeStreams.remove(emitter);
        if (polling != null) {
            polling.cancel(true);
            activeCount.decrementAndGet();
            capacity.release();
        }
    }

    @EventListener(ContextClosedEvent.class)
    @PreDestroy
    public void closeActiveStreamsOnShutdown() {
        synchronized (lifecycle) {
            capacity.stop();
        }
        activeStreams.forEach(
                (emitter, polling) -> {
                    polling.cancel(true);
                    try {
                        emitter.complete();
                    } finally {
                        cleanup(emitter);
                    }
                });
    }
}
