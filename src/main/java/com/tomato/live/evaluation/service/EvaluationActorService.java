package com.tomato.live.evaluation.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.tomato.live.security.Role;
import com.tomato.live.security.jwt.JwtService;
import com.tomato.live.user.entity.UserEntity;
import com.tomato.live.user.repository.UserRepository;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
public class EvaluationActorService {
    private static final int MAX_RIDERS = 300;
    private static final int MAX_RESTAURANTS = 50;
    private static final int MAX_CUSTOMERS = 500;
    private static final int MAX_RIDER_CAPACITY = 20;
    private static final double RIDER_SPACING = 0.0001d;

    private final boolean enabled;
    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    public EvaluationActorService(
            @Value("${app.eval-enabled:false}") boolean enabled,
            UserRepository users,
            JdbcTemplate jdbc,
            PasswordEncoder encoder,
            JwtService jwt) {
        this.enabled = enabled;
        this.users = users;
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.jwt = jwt;
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Actor(String id, String token, Integer capacity) {}

    public record Actors(List<Actor> riders, List<Actor> restaurants, List<Actor> customers) {}

    @Transactional
    public Actors create(
            int riderCount,
            int restaurantCount,
            int customerCount,
            double latitude,
            double longitude,
            int riderCapacity) {
        if (!enabled) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        validate(riderCount, restaurantCount, customerCount, latitude, longitude, riderCapacity);

        String placeholderHash =
                (riderCount + restaurantCount + customerCount) > 0
                        ? encoder.encode(UUID.randomUUID().toString())
                        : "";
        List<Actor> riders =
                createRiders(riderCount, latitude, longitude, riderCapacity, placeholderHash);
        List<Actor> restaurants =
                createRestaurants(restaurantCount, latitude, longitude, placeholderHash);
        List<Actor> customers = createCustomers(customerCount, placeholderHash);
        return new Actors(riders, restaurants, customers);
    }

    private List<Actor> createRiders(
            int count, double latitude, double longitude, int capacity, String passwordHash) {
        List<Actor> actors = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID id = UUID.randomUUID();
            users.saveAndFlush(
                    new UserEntity(
                            id,
                            "rider-" + id + "@eval.invalid",
                            passwordHash,
                            Role.RIDER));
            double riderLongitude = clamp(longitude + i % 10 * RIDER_SPACING, -180d, 180d);
            double riderLatitude = clamp(latitude + i / 10 * RIDER_SPACING, -90d, 90d);
            jdbc.update(
                    """
                    insert into riders(id,capacity,last_seen_at,location)
                    values(?,?,now(),ST_SetSRID(ST_MakePoint(?,?),4326)::geography)
                    """,
                    id,
                    capacity,
                    riderLongitude,
                    riderLatitude);
            actors.add(
                    new Actor(
                            id.toString(), jwt.issueAccessToken(id, Role.RIDER.name()), capacity));
        }
        return actors;
    }

    private List<Actor> createRestaurants(
            int count, double latitude, double longitude, String passwordHash) {
        List<Actor> actors = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID id = UUID.randomUUID();
            users.saveAndFlush(
                    new UserEntity(
                            id,
                            "restaurant-" + id + "@eval.invalid",
                            passwordHash,
                            Role.RESTAURANT));
            jdbc.update(
                    """
                    insert into restaurants(id,name,location)
                    values(?,?,ST_SetSRID(ST_MakePoint(?,?),4326)::geography)
                    """,
                    id,
                    "Eval " + id,
                    longitude,
                    latitude);
            actors.add(
                    new Actor(
                            id.toString(), jwt.issueAccessToken(id, Role.RESTAURANT.name()), null));
        }
        return actors;
    }

    private List<Actor> createCustomers(int count, String passwordHash) {
        List<Actor> actors = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            UUID id = UUID.randomUUID();
            users.saveAndFlush(
                    new UserEntity(
                            id,
                            "customer-" + id + "@eval.invalid",
                            passwordHash,
                            Role.CUSTOMER));
            jdbc.update("insert into customers(id) values(?)", id);
            actors.add(
                    new Actor(id.toString(), jwt.issueAccessToken(id, Role.CUSTOMER.name()), null));
        }
        return actors;
    }

    private void validate(
            int riders,
            int restaurants,
            int customers,
            double latitude,
            double longitude,
            int capacity) {
        if (riders < 0
                || riders > MAX_RIDERS
                || restaurants < 0
                || restaurants > MAX_RESTAURANTS
                || customers < 0
                || customers > MAX_CUSTOMERS
                || capacity < 1
                || capacity > MAX_RIDER_CAPACITY
                || !Double.isFinite(latitude)
                || latitude < -90d
                || latitude > 90d
                || !Double.isFinite(longitude)
                || longitude < -180d
                || longitude > 180d) {
            throw new IllegalArgumentException("Invalid actor counts, capacity or coordinates");
        }
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
