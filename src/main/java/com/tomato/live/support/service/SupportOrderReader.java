package com.tomato.live.support.service;

import com.tomato.live.order.entity.OrderEntity;

import java.util.Optional;
import java.util.UUID;

public interface SupportOrderReader {
    OrderEntity findOwned(UUID id, UUID customer);

    Optional<OrderEntity> latestActive(UUID customer);
}
