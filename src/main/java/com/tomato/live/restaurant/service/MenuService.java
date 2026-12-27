package com.tomato.live.restaurant.service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

@Service
public class MenuService {
    private final JdbcTemplate jdbc;

    public MenuService(JdbcTemplate j) {
        jdbc = j;
    }

    public record Item(UUID id, UUID restaurantId, String name, BigDecimal price, boolean active) {}

    public List<Item> list(UUID restaurant) {
        return jdbc.query(
                "select id,restaurant_id,name,price,active from menu_items where restaurant_id=?"
                    + " order by name",
                (r, n) ->
                        new Item(
                                (UUID) r.getObject(1),
                                (UUID) r.getObject(2),
                                r.getString(3),
                                r.getBigDecimal(4),
                                r.getBoolean(5)),
                restaurant);
    }

    @Transactional
    public Item create(UUID owner, String name, BigDecimal price, Boolean requestedActive) {
        checkPrice(name, price);
        existsRestaurant(owner);
        UUID id = UUID.randomUUID();
        boolean active = requestedActive == null || requestedActive;
        jdbc.update(
                "insert into menu_items(id,restaurant_id,name,price,active) values(?,?,?,?,?)",
                id,
                owner,
                name.trim(),
                price,
                active);
        return new Item(id, owner, name.trim(), price, active);
    }

    @Transactional
    public Item update(UUID owner, UUID id, String name, BigDecimal price, Boolean active) {
        checkPrice(name, price);
        int n =
                jdbc.update(
                        "update menu_items set name=?,price=?,active=coalesce(cast(? as"
                            + " boolean),active) where id=? and restaurant_id=?",
                        name.trim(),
                        price,
                        active,
                        id,
                        owner);
        if (n != 1) throw new IllegalArgumentException("Menu item not found");
        return list(owner).stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
    }

    private void checkPrice(String n, BigDecimal p) {
        if (n == null
                || n.isBlank()
                || n.length() > 200
                || p == null
                || p.signum() < 0
                || p.scale() > 2) throw new IllegalArgumentException("Invalid menu name or price");
    }

    private void existsRestaurant(UUID id) {
        if (jdbc.queryForObject("select count(*) from restaurants where id=?", Integer.class, id)
                == 0) throw new IllegalArgumentException("Restaurant not found");
    }
}
