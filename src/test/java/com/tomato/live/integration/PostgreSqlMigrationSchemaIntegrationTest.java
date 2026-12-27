package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.DriverManager;
import java.util.UUID;

/** Uses a unique, disposable schema in an explicitly supplied PostgreSQL test database. */
class PostgreSqlMigrationSchemaIntegrationTest {
    @Test
    void upgradeToV8PreservesLegacyIdempotencyRows() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(
                url != null && !url.isBlank() && user != null && password != null,
                "Isolated PostgreSQL test database is not configured");
        String schema = "tomato_upgrade_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            var baseline =
                    Flyway.configure()
                            .dataSource(url, user, password)
                            .schemas(schema, "public")
                            .defaultSchema(schema)
                            .createSchemas(true)
                            .target("7")
                            .locations("classpath:db/migration")
                            .load()
                            .migrate();
            assertEquals(7, baseline.migrationsExecuted);
            String scopedUrl =
                    url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema + ",public";
            try (var connection = DriverManager.getConnection(scopedUrl, user, password);
                    var statement = connection.createStatement()) {
                UUID customer = UUID.randomUUID();
                UUID restaurant = UUID.randomUUID();
                UUID order = UUID.randomUUID();
                try (var insert =
                        connection.prepareStatement(
                                "insert into users(id,email,password_hash,role) values(?,?,?,?)")) {
                    insert.setObject(1, customer);
                    insert.setString(2, customer + "@test.invalid");
                    insert.setString(3, "fixture");
                    insert.setString(4, "CUSTOMER");
                    insert.executeUpdate();
                    insert.setObject(1, restaurant);
                    insert.setString(2, restaurant + "@test.invalid");
                    insert.setString(4, "RESTAURANT");
                    insert.executeUpdate();
                }
                try (var insert =
                        connection.prepareStatement("insert into customers(id) values(?)")) {
                    insert.setObject(1, customer);
                    insert.executeUpdate();
                }
                try (var insert =
                        connection.prepareStatement(
                                "insert into restaurants(id,name) values(?,'fixture')")) {
                    insert.setObject(1, restaurant);
                    insert.executeUpdate();
                }
                try (var insert =
                        connection.prepareStatement(
                                "insert into orders(id,customer_id,restaurant_id,status,total)"
                                    + " values(?,?,?,'PENDING_PAYMENT',5.00)")) {
                    insert.setObject(1, order);
                    insert.setObject(2, customer);
                    insert.setObject(3, restaurant);
                    insert.executeUpdate();
                }
                try (var insert =
                        connection.prepareStatement(
                                "insert into idempotency_records(id,user_id,idem_key,order_id)"
                                    + " values(?,?,'legacy',?)")) {
                    insert.setObject(1, UUID.randomUUID());
                    insert.setObject(2, customer);
                    insert.setObject(3, order);
                    insert.executeUpdate();
                }
                var upgrade =
                        Flyway.configure()
                                .dataSource(url, user, password)
                                .schemas(schema, "public")
                                .defaultSchema(schema)
                                .target("8")
                                .locations("classpath:db/migration")
                                .load()
                                .migrate();
                assertEquals(1, upgrade.migrationsExecuted);
                try (var query =
                        connection.prepareStatement(
                                "select order_id,request_hash from idempotency_records where"
                                    + " user_id=? and idem_key='legacy'")) {
                    query.setObject(1, customer);
                    try (var rows = query.executeQuery()) {
                        assertTrue(rows.next());
                        assertEquals(order, rows.getObject(1, UUID.class));
                        assertEquals(null, rows.getString(2));
                        assertTrue(!rows.next());
                    }
                }
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }

    @Test
    void allMigrationsRunInAnIsolatedSchemaWhenTestDatabaseIsProvided() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        assumeTrue(url != null && !url.isBlank(), "TOMATO_TEST_JDBC_URL not configured");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(user != null && password != null, "Test database credentials not configured");

        String schema = "tomato_migration_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            var result =
                    Flyway.configure()
                            .dataSource(url, user, password)
                            .schemas(schema, "public")
                            .defaultSchema(schema)
                            .createSchemas(true)
                            .locations("classpath:db/migration")
                            .load()
                            .migrate();
            assertEquals(14, result.migrationsExecuted);

            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement =
                            connection.prepareStatement(
                                    """
                                    SELECT data_type, character_maximum_length
                                    FROM information_schema.columns
                                    WHERE table_schema = ?
                                      AND table_name = 'refresh_tokens'
                                      AND column_name = 'token_hash'
                                    """)) {
                statement.setString(1, schema);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals("character varying", rows.getString("data_type"));
                    assertEquals(64, rows.getInt("character_maximum_length"));
                    assertTrue(!rows.next());
                }
            }
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement =
                            connection.prepareStatement(
                                    """
                                    SELECT count(*) FROM information_schema.columns
                                    WHERE table_schema = ? AND table_name = 'orders'
                                      AND column_name IN ('delivery_latitude','delivery_longitude')
                                    """)) {
                statement.setString(1, schema);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals(2, rows.getInt(1));
                }
            }
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement =
                            connection.prepareStatement(
                                    """
                                    SELECT data_type, character_maximum_length
                                    FROM information_schema.columns
                                    WHERE table_schema = ?
                                      AND table_name = 'idempotency_records'
                                      AND column_name = 'request_hash'
                                    """)) {
                statement.setString(1, schema);
                try (var rows = statement.executeQuery()) {
                    assertTrue(rows.next());
                    assertEquals("character", rows.getString("data_type"));
                    assertEquals(64, rows.getInt("character_maximum_length"));
                    assertTrue(!rows.next());
                }
            }
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
