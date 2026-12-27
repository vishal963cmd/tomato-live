package com.tomato.live.order.repository;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.state.OrderStatus;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

public interface OrderRepository extends JpaRepository<OrderEntity, UUID> {
    Optional<OrderEntity> findByIdAndCustomerId(UUID id, UUID customerId);

    List<OrderEntity> findAllByCustomerIdOrderByCreatedAtDesc(UUID customerId);

    Optional<OrderEntity> findFirstByCustomerIdAndStatusInOrderByCreatedAtDescIdDesc(
            UUID customerId, Collection<OrderStatus> statuses);
}
