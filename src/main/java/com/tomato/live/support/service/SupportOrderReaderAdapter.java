package com.tomato.live.support.service;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.service.OrderService;

import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.UUID;

@Component
public class SupportOrderReaderAdapter implements SupportOrderReader {
    private final OrderService orders;

    public SupportOrderReaderAdapter(OrderService orders) {
        this.orders = orders;
    }

    public OrderEntity findOwned(UUID id, UUID customer) {
        return orders.findOwned(id, customer);
    }

    public Optional<OrderEntity> latestActive(UUID customer) {
        return orders.latestActive(customer);
    }
}
