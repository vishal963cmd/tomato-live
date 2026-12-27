package com.tomato.live.dispatch.outbox;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class OutboxPublisher {
    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;
    private final Counter published;
    private final Counter failed;
    private int batchSize = 5;
    private int confirmSeconds = 5;

    public OutboxPublisher(JdbcTemplate jdbc, RabbitTemplate rabbit) {
        this(jdbc, rabbit, new SimpleMeterRegistry());
    }

    @Autowired
    public OutboxPublisher(JdbcTemplate jdbc, RabbitTemplate rabbit, MeterRegistry metrics) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
        this.published = metrics.counter("tomato.outbox.published");
        this.failed = metrics.counter("tomato.outbox.failed");
    }

    @Value("${app.outbox.batch-size:5}")
    public void setBatchSize(int size) {
        if (size < 1 || size > 100) throw new IllegalArgumentException("Invalid outbox batch size");
        batchSize = size;
    }

    @Value("${app.outbox.confirm-timeout-seconds:5}")
    public void setConfirmSeconds(int seconds) {
        if (seconds < 1 || seconds > 30)
            throw new IllegalArgumentException("Invalid confirm timeout");
        confirmSeconds = seconds;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-ms:500}")
    @Transactional
    public void publishBatch() {
        var rows =
                jdbc.query(
                        """
                        select id,aggregate_id,attempts from outbox_events
                        where status='PENDING' and next_attempt_at<=now()
                        order by created_at for update skip locked limit %d
                        """
                                .formatted(batchSize),
                        (rs, row) ->
                                new Row(
                                        (UUID) rs.getObject(1),
                                        (UUID) rs.getObject(2),
                                        rs.getInt(3)));
        for (Row row : rows) {
            try {
                CorrelationData confirm = new CorrelationData(row.id().toString());
                rabbit.convertAndSend(
                        "",
                        "tomato.dispatch",
                        row.aggregate().toString(),
                        message -> {
                            message.getMessageProperties()
                                    .setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                            message.getMessageProperties().setMessageId(row.id().toString());
                            return message;
                        },
                        confirm);
                var result = confirm.getFuture().get(confirmSeconds, TimeUnit.SECONDS);
                if (result.isAck() && confirm.getReturned() == null) {
                    jdbc.update(
                            """
                            update outbox_events set status='PUBLISHED',published_at=now(),updated_at=now(),
                            attempts=attempts+1,last_error=null where id=?
                            """,
                            row.id());
                    published.increment();
                } else {
                    fail(
                            row,
                            confirm.getReturned() != null
                                    ? "unroutable message"
                                    : "publisher nack");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                fail(row, "InterruptedException");
                return;
            } catch (Exception failure) {
                fail(row, failure.getClass().getSimpleName());
            }
        }
    }

    private void fail(Row row, String error) {
        failed.increment();
        int attempts = row.attempts() + 1;
        String status = attempts >= 10 ? "DEAD" : "PENDING";
        jdbc.update(
                """
                update outbox_events set attempts=?,status=?,last_error=?,
                next_attempt_at=now()+(least(power(2,?),300)::int * interval '1 second'),updated_at=now()
                where id=?
                """,
                attempts,
                status,
                error,
                attempts,
                row.id());
    }

    private record Row(UUID id, UUID aggregate, int attempts) {}
}
