package com.tomato.live.restaurant.controller;

import com.tomato.live.restaurant.service.MenuService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;

@RestController
@RequestMapping("/api/restaurants/{restaurantId}/menu")
public class MenuController {
    private final MenuService menu;

    public MenuController(MenuService m) {
        menu = m;
    }

    public record ItemRequest(
            @NotBlank @Size(max = 200) String name,
            @NotNull @DecimalMin("0.00") @Digits(integer = 10, fraction = 2) BigDecimal price,
            Boolean active) {}

    @GetMapping
    public List<MenuService.Item> list(@PathVariable UUID restaurantId) {
        return menu.list(restaurantId);
    }

    @PostMapping
    public MenuService.Item create(
            @PathVariable UUID restaurantId, @Valid @RequestBody ItemRequest r, Authentication a) {
        own(restaurantId, a);
        return menu.create(restaurantId, r.name(), r.price(), r.active());
    }

    @PutMapping("/{itemId}")
    public MenuService.Item update(
            @PathVariable UUID restaurantId,
            @PathVariable UUID itemId,
            @Valid @RequestBody ItemRequest r,
            Authentication a) {
        own(restaurantId, a);
        return menu.update(restaurantId, itemId, r.name(), r.price(), r.active());
    }

    private void own(UUID restaurant, Authentication a) {
        if (a == null
                || !restaurant.toString().equals(a.getName())
                || a.getAuthorities().stream()
                        .noneMatch(x -> x.getAuthority().equals("ROLE_RESTAURANT")))
            throw new org.springframework.security.access.AccessDeniedException(
                    "Restaurant ownership required");
    }
}
