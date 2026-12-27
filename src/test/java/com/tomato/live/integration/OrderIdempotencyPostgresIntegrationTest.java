package com.tomato.live.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.order.service.OrderService;
import com.tomato.live.order.state.OrderStatus;
import com.tomato.live.restaurant.repository.MenuItemRepository;
import com.tomato.live.restaurant.service.MenuService;

import jakarta.persistence.EntityManagerFactory;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Exercises the actual JPA/JDBC transaction and PostgreSQL advisory lock in a disposable schema.
 */
class OrderIdempotencyPostgresIntegrationTest {
    @Test
    void concurrentSameKeyCreatesOneOrderAndRejectsChangedPayload() throws Exception {
        String url = System.getenv("TOMATO_TEST_JDBC_URL");
        String user = System.getenv("TOMATO_TEST_DB_USER");
        String password = System.getenv("TOMATO_TEST_DB_PASSWORD");
        assumeTrue(
                url != null && !url.isBlank() && user != null && password != null,
                "Isolated PostgreSQL test database is not configured");

        String schema = "tomato_order_test_" + UUID.randomUUID().toString().replace("-", "");
        LocalContainerEntityManagerFactoryBean factory =
                new LocalContainerEntityManagerFactoryBean();
        try {
            Flyway.configure()
                    .dataSource(url, user, password)
                    .schemas(schema, "public")
                    .defaultSchema(schema)
                    .createSchemas(true)
                    .locations("classpath:db/migration")
                    .load()
                    .migrate();
            String scopedUrl =
                    url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema + ",public";
            var dataSource = new DriverManagerDataSource(scopedUrl, user, password);
            var jdbc = new JdbcTemplate(dataSource);
            factory.setDataSource(dataSource);
            factory.setPackagesToScan(
                    "com.tomato.live.order.entity", "com.tomato.live.restaurant.entity");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(java.util.Map.of("hibernate.hbm2ddl.auto", "none"));
            factory.afterPropertiesSet();
            EntityManagerFactory emf = factory.getObject();
            var entities = SharedEntityManagerCreator.createSharedEntityManager(emf);
            var repositories = new JpaRepositoryFactory(entities);
            var service =
                    new OrderService(
                            repositories.getRepository(OrderRepository.class),
                            repositories.getRepository(MenuItemRepository.class),
                            jdbc);
            var transactionManager = new JpaTransactionManager(emf);
            transactionManager.setDataSource(dataSource);
            var transaction = new TransactionTemplate(transactionManager);

            UUID customer = UUID.randomUUID();
            UUID restaurant = UUID.randomUUID();
            UUID item = UUID.randomUUID();
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'CUSTOMER')",
                    customer,
                    customer + "@test.invalid",
                    "fixture");
            jdbc.update("insert into customers(id) values(?)", customer);
            jdbc.update(
                    "insert into users(id,email,password_hash,role) values(?,?,?,'RESTAURANT')",
                    restaurant,
                    restaurant + "@test.invalid",
                    "fixture");
            jdbc.update("insert into restaurants(id,name) values(?,?)", restaurant, "fixture");
            jdbc.update(
                    "insert into menu_items(id,restaurant_id,name,price) values(?,?,?,?)",
                    item,
                    restaurant,
                    "fixture item",
                    new BigDecimal("5.00"));

            List<OrderService.Line> lines = List.of(new OrderService.Line(item, 1));
            try (var pool = Executors.newFixedThreadPool(2)) {
                var start = new CountDownLatch(1);
                var first =
                        pool.submit(
                                () ->
                                        create(
                                                start,
                                                transaction,
                                                service,
                                                customer,
                                                restaurant,
                                                lines,
                                                "same"));
                var second =
                        pool.submit(
                                () ->
                                        create(
                                                start,
                                                transaction,
                                                service,
                                                customer,
                                                restaurant,
                                                lines,
                                                "same"));
                start.countDown();
                UUID firstId = first.get(20, TimeUnit.SECONDS);
                assertEquals(firstId, second.get(20, TimeUnit.SECONDS));

                var race = new CountDownLatch(1);
                var one =
                        pool.submit(
                                () ->
                                        attempt(
                                                race,
                                                transaction,
                                                service,
                                                customer,
                                                restaurant,
                                                List.of(new OrderService.Line(item, 1))));
                var two =
                        pool.submit(
                                () ->
                                        attempt(
                                                race,
                                                transaction,
                                                service,
                                                customer,
                                                restaurant,
                                                List.of(new OrderService.Line(item, 2))));
                race.countDown();
                UUID oneId = one.get(20, TimeUnit.SECONDS);
                UUID twoId = two.get(20, TimeUnit.SECONDS);
                assertTrue(
                        (oneId == null) != (twoId == null),
                        "Exactly one changed-payload request must be rejected");
                assertNotEquals(firstId, oneId == null ? twoId : oneId);
            }
            assertEquals(
                    2,
                    jdbc.queryForObject(
                            "select count(*) from orders where customer_id=?",
                            Integer.class,
                            customer));
            assertEquals(
                    2,
                    jdbc.queryForObject(
                            "select count(*) from idempotency_records where user_id=?",
                            Integer.class,
                            customer));
            UUID pending =
                    jdbc.queryForObject(
                            "select id from orders where customer_id=? limit 1",
                            UUID.class,
                            customer);
            assertThrows(
                    OrderStatus.InvalidTransition.class,
                    () ->
                            transaction.executeWithoutResult(
                                    status ->
                                            service.change(
                                                    pending,
                                                    restaurant,
                                                    OrderStatus.ACCEPTED,
                                                    "RESTAURANT")));
            assertEquals(
                    "PENDING_PAYMENT",
                    jdbc.queryForObject(
                            "select status from orders where id=?", String.class, pending));
            assertEquals(
                    0,
                    jdbc.queryForObject(
                            "select count(*) from order_status_history where order_id=?",
                            Integer.class,
                            pending));

            MenuService menus = new MenuService(jdbc);
            var inactive = menus.create(restaurant, "Inactive item", new BigDecimal("2.00"), false);
            var defaulted = menus.create(restaurant, "Default item", new BigDecimal("3.00"), null);
            assertTrue(!inactive.active());
            assertTrue(defaulted.active());
            assertEquals(
                    false,
                    menus.list(restaurant).stream()
                            .filter(i -> i.id().equals(inactive.id()))
                            .findFirst()
                            .orElseThrow()
                            .active());
            assertEquals(
                    true,
                    menus.update(
                                    restaurant,
                                    inactive.id(),
                                    "Inactive item",
                                    new BigDecimal("2.00"),
                                    true)
                            .active());
            assertEquals(
                    true,
                    menus.update(
                                    restaurant,
                                    inactive.id(),
                                    "Inactive item",
                                    new BigDecimal("2.00"),
                                    null)
                            .active());
        } finally {
            factory.destroy();
            try (var connection = java.sql.DriverManager.getConnection(url, user, password);
                    var statement = connection.createStatement()) {
                statement.execute("DROP SCHEMA IF EXISTS \"" + schema + "\" CASCADE");
            }
        }
    }

    private UUID create(
            CountDownLatch start,
            TransactionTemplate transaction,
            OrderService service,
            UUID customer,
            UUID restaurant,
            List<OrderService.Line> lines,
            String key)
            throws Exception {
        start.await();
        OrderEntity result =
                transaction.execute(status -> service.create(customer, restaurant, lines, key));
        return result.getId();
    }

    private UUID attempt(
            CountDownLatch start,
            TransactionTemplate transaction,
            OrderService service,
            UUID customer,
            UUID restaurant,
            List<OrderService.Line> lines)
            throws Exception {
        try {
            return create(start, transaction, service, customer, restaurant, lines, "different");
        } catch (IllegalArgumentException expectedMismatch) {
            return null;
        }
    }
}
