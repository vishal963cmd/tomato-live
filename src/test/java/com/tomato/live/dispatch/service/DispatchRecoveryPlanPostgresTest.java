package com.tomato.live.dispatch.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.DriverManager;
import java.util.UUID;

/** Measures the actual recovery query on a disposable database, not a capacity claim. */
class DispatchRecoveryPlanPostgresTest {
    @Test
    void recoveryQueryOnHistoricalOrders() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(
                "1".equals(System.getenv("TOMATO_TEST_DISPATCH_PLAN"))
                        && url != null
                        && user != null
                        && password != null,
                "Disposable dispatch plan environment required");
        String schema = "tomato_plan_test_" + UUID.randomUUID().toString().replace("-", "");
        try {
            Flyway.configure()
                    .dataSource(url, user, password)
                    .schemas(schema, "public")
                    .defaultSchema(schema)
                    .createSchemas(true)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            var jdbc =
                    new JdbcTemplate(
                            new DriverManagerDataSource(
                                    url
                                            + (url.contains("?") ? "&" : "?")
                                            + "currentSchema="
                                            + schema
                                            + ",public",
                                    user,
                                    password));
            UUID customer = UUID.randomUUID(), restaurant = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role)"
                        + " values(?,?,?,'CUSTOMER'),(?,?,?,'RESTAURANT')",
                    customer,
                    customer + "@test.invalid",
                    "fixture",
                    restaurant,
                    restaurant + "@test.invalid",
                    "fixture");
            jdbc.update("insert into customers(id) values(?)", customer);
            jdbc.update("insert into restaurants(id,name) values(?,'fixture')", restaurant);
            jdbc.update(
                    """
                    insert into orders(id,customer_id,restaurant_id,status,total)
                    select md5('order-'||n)::uuid,?,?,
                           case when n<=50000 then 'DELIVERED' else 'READY' end,1
                    from generate_series(1,50300) n
                    """,
                    customer,
                    restaurant);
            jdbc.update(
                    """
                    insert into outbox_events(id,aggregate_id,event_type,payload,status,published_at)
                    select md5('event-'||n)::uuid,md5('order-'||n)::uuid,'ORDER_READY','{}'::jsonb,
                           'PUBLISHED',now()-interval '60 seconds' from generate_series(50001,50300) n
                    """);
            jdbc.execute("analyze orders");
            jdbc.execute("analyze outbox_events");
            jdbc.execute("analyze dispatch_offers");
            jdbc.execute("analyze rider_assignments");
            String plan =
                    jdbc.queryForObject(
                            "explain (analyze, buffers, format json) "
                                    + DispatchService.RECOVERY_CANDIDATES_SQL,
                            String.class);
            var root = new ObjectMapper().readTree(plan).get(0);
            assertEquals(300, root.get("Plan").get("Actual Rows").asInt());
            System.out.printf(
                    "Dispatch recovery plan: historical=50000 ready=300 executionMs=%.3f"
                        + " sharedHits=%d sharedReads=%d%n",
                    root.get("Execution Time").asDouble(),
                    root.get("Plan").path("Shared Hit Blocks").asInt(),
                    root.get("Plan").path("Shared Read Blocks").asInt());
        } finally {
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
