package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.order.service.OrderService;
import com.tomato.live.support.service.OpenAiDelayClassifier;
import com.tomato.live.support.service.SupportOrderReaderAdapter;
import com.tomato.live.support.service.SupportService;
import com.tomato.live.tracking.service.EtaService;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.web.client.RestClient;

import java.sql.DriverManager;
import java.util.Map;
import java.util.UUID;

class SupportOrderPostgresIntegrationTest {
    @Test
    void readsPersistedOrderAndEstimateWithoutAnAiProvider() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(url != null && user != null && password != null, "Isolated database required");
        String schema = "tomato_support_test_" + UUID.randomUUID().toString().replace("-", "");
        var factory = new LocalContainerEntityManagerFactoryBean();
        try {
            Flyway.configure()
                    .dataSource(url, user, password)
                    .schemas(schema, "public")
                    .defaultSchema(schema)
                    .createSchemas(true)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            var ds =
                    new DriverManagerDataSource(
                            url
                                    + (url.contains("?") ? "&" : "?")
                                    + "currentSchema="
                                    + schema
                                    + ",public",
                            user,
                            password);
            var jdbc = new JdbcTemplate(ds);
            UUID customer = UUID.randomUUID(), restaurant = UUID.randomUUID();
            UUID rider = UUID.randomUUID(), order = UUID.randomUUID();
            for (var entry :
                    Map.of(customer, "CUSTOMER", restaurant, "RESTAURANT", rider, "RIDER")
                            .entrySet()) {
                jdbc.update(
                        "insert into users(id,email,password_hash,role) values(?,?,?,?)",
                        entry.getKey(),
                        entry.getKey() + "@test.invalid",
                        "fixture",
                        entry.getValue());
            }
            jdbc.update("insert into customers(id) values(?)", customer);
            jdbc.update(
                    "insert into restaurants(id,name,location)"
                        + " values(?,'fixture',ST_SetSRID(ST_MakePoint(0,0),4326)::geography)",
                    restaurant);
            jdbc.update(
                    "insert into riders(id,capacity,last_seen_at,location)"
                        + " values(?,1,now(),ST_SetSRID(ST_MakePoint(0,0),4326)::geography)",
                    rider);
            jdbc.update(
                    """
                    insert into orders(id,customer_id,restaurant_id,status,total,delivery_latitude,delivery_longitude)
                    values(?,?,?,'PICKED_UP',1,0,0.01)
                    """,
                    order,
                    customer,
                    restaurant);
            jdbc.update(
                    "insert into rider_assignments(id,order_id,rider_id) values(?,?,?)",
                    UUID.randomUUID(),
                    order,
                    rider);

            factory.setDataSource(ds);
            factory.setPackagesToScan("com.tomato.live.order.entity");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "validate"));
            factory.afterPropertiesSet();
            var em = factory.getObject().createEntityManager();
            try {
                var repository = new JpaRepositoryFactory(em).getRepository(OrderRepository.class);
                var reader =
                        new SupportOrderReaderAdapter(new OrderService(repository, null, jdbc));
                var classifier = new OpenAiDelayClassifier("", "", "", RestClient.builder());
                var support = new SupportService(reader, classifier, new EtaService(jdbc, 20, 5));
                var answer = support.ask(customer, "Where is order " + order + "?");
                assertEquals("PICKED_UP", answer.status());
                assertEquals("UNKNOWN", answer.delayReason());
                assertNotNull(answer.eta());
                assertTrue(answer.eta().contains("customer-provided"));
                var implicit = support.ask(customer, "Where is my order?");
                assertEquals(order.toString(), implicit.orderId());
                assertEquals("PICKED_UP", implicit.status());
                assertEquals(
                        "UNKNOWN", support.ask(customer, "Why is my order late?").delayReason());
                jdbc.update(
                        "update riders set last_seen_at=now()-interval '61 seconds' where id=?",
                        rider);
                assertNull(support.ask(customer, "Where is order " + order + "?").eta());
            } finally {
                em.close();
            }
        } finally {
            factory.destroy();
            try (var connection = DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }
}
