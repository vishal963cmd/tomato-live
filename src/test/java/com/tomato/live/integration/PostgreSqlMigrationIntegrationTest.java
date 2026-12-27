package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.DriverManager;

@Testcontainers(disabledWithoutDocker = true)
class PostgreSqlMigrationIntegrationTest {
    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgis/postgis:16-3.4");

    @Test
    void allMigrationsRunAndRequiredColumnsArePresent() throws Exception {
        Flyway flyway =
                Flyway.configure()
                        .dataSource(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword())
                        .locations("classpath:db/migration")
                        .load();

        assertEquals(14, flyway.migrate().migrationsExecuted);

        try (var connection =
                        DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword());
                var statement =
                        connection.prepareStatement(
                                """
                                SELECT data_type, character_maximum_length
                                FROM information_schema.columns
                                WHERE table_schema = 'public'
                                  AND table_name = 'refresh_tokens'
                                  AND column_name = 'token_hash'
                                """);
                var rows = statement.executeQuery()) {
            assertTrue(rows.next());
            assertEquals("character varying", rows.getString("data_type"));
            assertEquals(64, rows.getInt("character_maximum_length"));
            assertTrue(!rows.next());
        }

        try (var connection =
                        DriverManager.getConnection(
                                POSTGRES.getJdbcUrl(),
                                POSTGRES.getUsername(),
                                POSTGRES.getPassword());
                var statement =
                        connection.prepareStatement(
                                """
                                SELECT data_type, character_maximum_length
                                FROM information_schema.columns
                                WHERE table_schema = 'public'
                                  AND table_name = 'idempotency_records'
                                  AND column_name = 'request_hash'
                                """);
                var rows = statement.executeQuery()) {
            assertTrue(rows.next());
            assertEquals("character", rows.getString("data_type"));
            assertEquals(64, rows.getInt("character_maximum_length"));
            assertTrue(!rows.next());
        }
    }
}
