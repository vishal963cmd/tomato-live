package com.tomato.live.restaurant.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/restaurants")
public class RestaurantProfileController {
    private final JdbcTemplate jdbc;

    public RestaurantProfileController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record Profile(String id, String name, Double lat, Double lng, boolean available) {}

    public record RestaurantOrderView(
            String id, String status, BigDecimal total, String updatedAt) {}

    public record Update(
            @NotBlank @Size(max = 200) String name,
            @DecimalMin("-90") @DecimalMax("90") Double lat,
            @DecimalMin("-180") @DecimalMax("180") Double lng,
            @NotNull Boolean available) {
        @AssertTrue
        public boolean isCoordinatePairValid() {
            return (lat == null) == (lng == null);
        }
    }

    @GetMapping("/me")
    public Profile me(Authentication authentication) {
        return get(UUID.fromString(authentication.getName()));
    }

    @PutMapping("/me")
    public Profile update(@Valid @RequestBody Update update, Authentication authentication) {
        UUID id = UUID.fromString(authentication.getName());
        return updateProfile(id, update);
    }

    @GetMapping("/me/orders")
    public List<RestaurantOrderView> orders(Authentication authentication) {
        UUID id = UUID.fromString(authentication.getName());
        return jdbc.query(
                """
                select id, status, total, updated_at
                from orders
                where restaurant_id=? and status <> 'PENDING_PAYMENT'
                order by created_at desc
                limit 200
                """,
                (rs, n) ->
                        new RestaurantOrderView(
                                rs.getString("id"),
                                rs.getString("status"),
                                rs.getBigDecimal("total"),
                                rs.getTimestamp("updated_at").toInstant().toString()),
                id);
    }

    Profile updateProfile(UUID id, Update update) {
        int changed =
                jdbc.update(
                        """
                        update restaurants set name=?,
                        location=case when cast(? as double precision) is null then location
                        else ST_SetSRID(ST_MakePoint(?,?),4326)::geography end, available=? where id=?
                        """,
                        update.name().trim(),
                        update.lat(),
                        update.lng(),
                        update.lat(),
                        update.available(),
                        id);
        if (changed == 0) throw new IllegalArgumentException("Restaurant profile not found");
        return get(id);
    }

    private Profile get(UUID id) {
        return jdbc
                .query(
                        """
                        select id,name,ST_Y(location::geometry) lat,ST_X(location::geometry) lng,available
                        from restaurants where id=?
                        """,
                        (rs, n) ->
                                new Profile(
                                        rs.getString(1),
                                        rs.getString(2),
                                        rs.getObject(3, Double.class),
                                        rs.getObject(4, Double.class),
                                        rs.getBoolean(5)),
                        id)
                .stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Restaurant profile not found"));
    }
}
