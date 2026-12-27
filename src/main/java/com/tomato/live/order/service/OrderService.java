package com.tomato.live.order.service;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.repository.OrderRepository;
import com.tomato.live.order.state.OrderStatus;
import com.tomato.live.restaurant.repository.MenuItemRepository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.*;
import java.util.*;

@Service
public class OrderService {
    private final OrderRepository orders;
    private final MenuItemRepository menu;
    private final JdbcTemplate jdbc;

    public OrderService(OrderRepository o, MenuItemRepository m, JdbcTemplate j) {
        orders = o;
        menu = m;
        jdbc = j;
    }

    @Transactional
    public OrderEntity create(UUID customer, UUID restaurant, List<Line> lines, String key) {
        return create(customer, restaurant, lines, null, null, key);
    }

    @Transactional
    public OrderEntity create(
            UUID customer,
            UUID restaurant,
            List<Line> lines,
            Double deliveryLat,
            Double deliveryLng,
            String key) {
        if (key == null || key.isBlank() || key.length() > 200)
            throw new IllegalArgumentException("Idempotency-Key is required");
        String fingerprint =
                OrderRequestFingerprint.create(restaurant, lines, deliveryLat, deliveryLng);
        var ids = lines.stream().map(Line::menuItemId).distinct().toList();
        if (ids.size() != lines.size())
            throw new IllegalArgumentException("Duplicate menu item lines are not allowed");

        // Serialize requests for the same customer/key before checking or creating the order. The
        // lock
        // is released with this transaction and does not block unrelated idempotency keys.
        String lockKey = customer + ":" + key;
        jdbc.query(
                "select pg_advisory_xact_lock(hashtextextended(?,0))",
                (org.springframework.jdbc.core.ResultSetExtractor<Void>)
                        rs -> {
                            rs.next();
                            return null;
                        },
                lockKey);
        Prior prior =
                jdbc.query(
                        "select order_id,request_hash from idempotency_records where user_id=? and"
                            + " idem_key=?",
                        rs ->
                                rs.next()
                                        ? new Prior(
                                                UUID.fromString(rs.getString(1)), rs.getString(2))
                                        : null,
                        customer,
                        key);
        if (prior != null) {
            // Existing records from before V8 have no request fingerprint. Preserve their
            // idempotent replay
            // behavior while every newly-created key gets strict same-body validation.
            if (prior.requestHash() != null && !fingerprint.equals(prior.requestHash().trim()))
                throw new IllegalArgumentException(
                        "Idempotency-Key was already used for a different order request");
            return orders.findById(prior.orderId()).orElseThrow();
        }

        var found = menu.findAllByIdInAndRestaurantIdAndActiveTrue(ids, restaurant);
        if (found.size() != ids.size())
            throw new IllegalArgumentException("Menu item unavailable for restaurant");
        Map<UUID, BigDecimal> prices = new HashMap<>();
        found.forEach(i -> prices.put(i.getId(), i.getPrice()));
        BigDecimal total = OrderPricing.total(lines, prices);
        OrderEntity saved =
                orders.saveAndFlush(
                        new OrderEntity(UUID.randomUUID(), customer, restaurant, total));
        if (deliveryLat != null)
            jdbc.update(
                    "update orders set delivery_latitude=?,delivery_longitude=? where id=?",
                    deliveryLat,
                    deliveryLng,
                    saved.getId());
        for (Line l : lines) {
            var item =
                    found.stream()
                            .filter(i -> i.getId().equals(l.menuItemId()))
                            .findFirst()
                            .orElseThrow();
            jdbc.update(
                    "insert into order_items(id,order_id,item_name,quantity,unit_price)"
                        + " values(?,?,?,?,?)",
                    UUID.randomUUID(),
                    saved.getId(),
                    item.getName(),
                    l.quantity(),
                    item.getPrice());
        }
        jdbc.update(
                "insert into idempotency_records(id,user_id,idem_key,order_id,request_hash)"
                    + " values(?,?,?,?,?)",
                UUID.randomUUID(),
                customer,
                key,
                saved.getId(),
                fingerprint);
        return saved;
    }

    @Transactional
    public OrderEntity change(UUID id, UUID actor, OrderStatus next, String role) {
        OrderEntity o;
        if ("CUSTOMER".equals(role)) {
            o =
                    orders.findByIdAndCustomerId(id, actor)
                            .orElseThrow(() -> new IllegalArgumentException("Order not found"));
            if (next != OrderStatus.CANCELLED || o.getStatus() != OrderStatus.PENDING_PAYMENT)
                throw new IllegalArgumentException(
                        "Customer may only cancel an unpaid pending order");
        } else if ("RESTAURANT".equals(role)) {
            o =
                    orders.findById(id)
                            .orElseThrow(() -> new IllegalArgumentException("Order not found"));
            if (!o.getRestaurantId().equals(actor))
                throw new IllegalArgumentException("Order not found");
            if (next == OrderStatus.CANCELLED && o.getStatus() != OrderStatus.PENDING_PAYMENT)
                throw new IllegalArgumentException(
                        "Paid orders cannot be cancelled through the order status API");
            if (next != OrderStatus.ACCEPTED
                    && next != OrderStatus.READY
                    && next != OrderStatus.CANCELLED)
                throw new IllegalArgumentException("Restaurant cannot perform this transition");
        } else if ("RIDER".equals(role)) {
            o =
                    orders.findById(id)
                            .orElseThrow(() -> new IllegalArgumentException("Order not found"));
            Integer assigned =
                    jdbc.queryForObject(
                            "select count(*) from rider_assignments where order_id=? and"
                                + " rider_id=?",
                            Integer.class,
                            id,
                            actor);
            if (assigned == null || assigned != 1)
                throw new IllegalArgumentException("Order not found");
            if (next != OrderStatus.PICKED_UP && next != OrderStatus.DELIVERED)
                throw new IllegalArgumentException("Rider cannot perform this transition");
        } else
            throw new org.springframework.security.access.AccessDeniedException(
                    "Unsupported order actor role");
        o.transition(next);
        jdbc.update(
                "insert into order_status_history(id,order_id,status) values(?,?,?)",
                UUID.randomUUID(),
                id,
                next.name());
        if (next == OrderStatus.READY)
            jdbc.update(
                    "insert into outbox_events(id,aggregate_id,event_type,payload)"
                        + " values(?,?,?,cast(? as jsonb))",
                    UUID.randomUUID(),
                    id,
                    "ORDER_READY",
                    String.format("{\"orderId\":\"%s\"}", id));
        return o;
    }

    public OrderEntity findOwned(UUID id, UUID user) {
        return orders.findByIdAndCustomerId(id, user)
                .orElseThrow(() -> new IllegalArgumentException("Order not found"));
    }

    public List<OrderEntity> listOwned(UUID user) {
        return orders.findAllByCustomerIdOrderByCreatedAtDesc(user);
    }

    public Optional<OrderEntity> latestActive(UUID user) {
        return orders.findFirstByCustomerIdAndStatusInOrderByCreatedAtDescIdDesc(
                user,
                EnumSet.of(
                        OrderStatus.PENDING_PAYMENT,
                        OrderStatus.PLACED,
                        OrderStatus.ACCEPTED,
                        OrderStatus.READY,
                        OrderStatus.PICKED_UP));
    }

    public List<String> history(UUID id, UUID user) {
        findOwned(id, user);
        return jdbc.query(
                "select status from order_status_history where order_id=? order by changed_at",
                (rs, n) -> rs.getString(1),
                id);
    }

    public record Line(UUID menuItemId, int quantity) {}

    private record Prior(UUID orderId, String requestHash) {}
}
