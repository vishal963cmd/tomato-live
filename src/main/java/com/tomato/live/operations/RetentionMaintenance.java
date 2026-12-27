package com.tomato.live.operations;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Explicitly opt-in. Never removes pending/dead events or events for unfinished orders. */
@Component
@ConditionalOnProperty(name = "app.retention.enabled", havingValue = "true")
public class RetentionMaintenance {
    private final JdbcTemplate jdbc;
    private final int outboxDays;
    private final int locationDays;
    private final int batchSize;
    private final Counter events;
    private final Counter locations;

    public RetentionMaintenance(
            JdbcTemplate jdbc,
            MeterRegistry metrics,
            @Value("${app.retention.outbox-days:30}") int outboxDays,
            @Value("${app.retention.location-days:7}") int locationDays,
            @Value("${app.retention.batch-size:500}") int batchSize) {
        if (outboxDays < 7 || locationDays < 1 || batchSize < 1 || batchSize > 5000) {
            throw new IllegalArgumentException("Invalid retention settings");
        }
        this.jdbc = jdbc;
        this.outboxDays = outboxDays;
        this.locationDays = locationDays;
        this.batchSize = batchSize;
        this.events = metrics.counter("tomato.retention.outbox.removed");
        this.locations = metrics.counter("tomato.retention.locations.removed");
    }

    @Scheduled(fixedDelayString = "${app.retention.interval-ms:3600000}")
    public void runBatch() {
        int removedEvents =
                jdbc.update(
                        """
                        delete from outbox_events where id in (
                          select e.id from outbox_events e join orders o on o.id=e.aggregate_id
                          where e.status='PUBLISHED' and e.event_type='ORDER_READY'
                            and o.status in ('DELIVERED','CANCELLED')
                            and e.published_at < now() - (? * interval '1 day')
                          order by e.published_at for update of e skip locked limit ?)
                        """,
                        outboxDays,
                        batchSize);
        events.increment(removedEvents);
        int removedLocations =
                jdbc.update(
                        """
                        delete from rider_locations where id in (
                          select id from rider_locations where recorded_at < now() - (? * interval '1 day')
                          order by recorded_at for update skip locked limit ?)
                        """,
                        locationDays,
                        batchSize);
        locations.increment(removedLocations);
    }
}
