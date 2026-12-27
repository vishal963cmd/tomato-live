package com.tomato.live.order.controller;

import com.tomato.live.order.entity.OrderEntity;
import com.tomato.live.order.service.OrderService;
import com.tomato.live.order.state.OrderStatus;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService service;

    public OrderController(OrderService s) {
        service = s;
    }

    public record DeliveryCoordinates(
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double lat,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double lng) {}

    public record CreateRequest(
            @NotNull UUID restaurantId,
            @NotEmpty List<@Valid Item> items,
            @Valid DeliveryCoordinates delivery) {}

    public record Item(@NotNull UUID menuItemId, @Min(1) @Max(50) int quantity) {}

    public record StatusRequest(@NotNull OrderStatus status) {}

    public record View(String id, String status, BigDecimal total) {
        static View of(OrderEntity o) {
            return new View(o.getId().toString(), o.getStatus().name(), o.getTotal());
        }
    }

    @PostMapping
    public View create(
            @RequestHeader("Idempotency-Key") String key,
            @Valid @RequestBody CreateRequest r,
            Authentication a) {
        UUID user = UUID.fromString(a.getName());
        return View.of(
                service.create(
                        user,
                        r.restaurantId(),
                        r.items().stream()
                                .map(i -> new OrderService.Line(i.menuItemId(), i.quantity()))
                                .toList(),
                        r.delivery() == null ? null : r.delivery().lat(),
                        r.delivery() == null ? null : r.delivery().lng(),
                        key));
    }

    @PostMapping("/{id}/status")
    public View status(
            @PathVariable UUID id, @Valid @RequestBody StatusRequest r, Authentication a) {
        String role =
                a.getAuthorities().stream()
                        .map(org.springframework.security.core.GrantedAuthority::getAuthority)
                        .filter(x -> x.startsWith("ROLE_"))
                        .map(x -> x.substring(5))
                        .findFirst()
                        .orElseThrow(
                                () ->
                                        new org.springframework.security.access
                                                .AccessDeniedException("Role required"));
        return View.of(service.change(id, UUID.fromString(a.getName()), r.status(), role));
    }

    @GetMapping("/{id}")
    public View get(@PathVariable UUID id, Authentication a) {
        return View.of(service.findOwned(id, UUID.fromString(a.getName())));
    }

    @GetMapping
    public List<View> list(Authentication a) {
        return service.listOwned(UUID.fromString(a.getName())).stream().map(View::of).toList();
    }

    @GetMapping("/{id}/history")
    public List<String> history(@PathVariable UUID id, Authentication a) {
        return service.history(id, UUID.fromString(a.getName()));
    }
}
