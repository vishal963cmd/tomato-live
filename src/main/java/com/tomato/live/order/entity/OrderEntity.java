package com.tomato.live.order.entity;

import com.tomato.live.order.state.OrderStatus;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders")
public class OrderEntity {
    @Id private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "restaurant_id", nullable = false)
    private UUID restaurantId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    @Version private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected OrderEntity() {}

    public OrderEntity(UUID id, UUID customer, UUID restaurant, BigDecimal total) {
        this.id = id;
        customerId = customer;
        restaurantId = restaurant;
        this.total = total;
        status = OrderStatus.PENDING_PAYMENT;
        createdAt = updatedAt = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getRestaurantId() {
        return restaurantId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void transition(OrderStatus s) {
        status.requireTransitionTo(s);
        status = s;
        updatedAt = Instant.now();
    }
}
