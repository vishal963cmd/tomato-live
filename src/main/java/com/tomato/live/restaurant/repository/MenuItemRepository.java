package com.tomato.live.restaurant.repository;

import com.tomato.live.restaurant.entity.MenuItemEntity;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.*;

public interface MenuItemRepository extends JpaRepository<MenuItemEntity, UUID> {
    List<MenuItemEntity> findAllByIdInAndRestaurantIdAndActiveTrue(
            Collection<UUID> ids, UUID restaurantId);
}
