package com.tomato.live.operations;

import static org.junit.jupiter.api.Assertions.*;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;

class RetentionMaintenanceTest {
    @Test
    void limitsRetentionAndCountsOnlyAffectedRows() {
        var statements = new ArrayList<String>();
        var jdbc =
                new JdbcTemplate() {
                    @Override
                    public int update(String sql, Object... args) {
                        statements.add(sql);
                        assertEquals(500, args[1]);
                        return statements.size();
                    }
                };
        var metrics = new SimpleMeterRegistry();
        new RetentionMaintenance(jdbc, metrics, 30, 7, 500).runBatch();
        assertEquals(2, statements.size());
        assertTrue(statements.getFirst().contains("status='PUBLISHED'"));
        assertTrue(statements.getFirst().contains("'DELIVERED','CANCELLED'"));
        assertTrue(statements.getFirst().contains("skip locked limit ?"));
        assertTrue(statements.getLast().contains("recorded_at <"));
        assertEquals(1, metrics.get("tomato.retention.outbox.removed").counter().count());
        assertEquals(2, metrics.get("tomato.retention.locations.removed").counter().count());
    }

    @Test
    void rejectsUnsafeRetentionSettings() {
        var jdbc = new JdbcTemplate();
        var metrics = new SimpleMeterRegistry();
        assertThrows(
                IllegalArgumentException.class,
                () -> new RetentionMaintenance(jdbc, metrics, 1, 7, 500));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RetentionMaintenance(jdbc, metrics, 30, 0, 500));
        assertThrows(
                IllegalArgumentException.class,
                () -> new RetentionMaintenance(jdbc, metrics, 30, 7, 5001));
    }
}
