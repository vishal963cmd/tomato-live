package com.tomato.live.rider.controller;

import com.tomato.live.rider.service.RiderLocationService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/api/riders/{id}/location")
public class RiderLocationController {
    private final RiderLocationService locations;

    public RiderLocationController(RiderLocationService l) {
        locations = l;
    }

    public record LocationRequest(
            @NotNull @DecimalMin("-85.05112878") @DecimalMax("85.05112878") Double lat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng,
            @DecimalMin("0") @DecimalMax("359.999") double heading,
            @DecimalMin("0") @DecimalMax("160") double speed,
            @NotNull Instant timestamp) {}

    @GetMapping
    public RiderLocationService.CurrentLocation current(
            @PathVariable UUID id, Authentication auth) {
        UUID principal = UUID.fromString(auth.getName());
        if (!principal.equals(id))
            throw new org.springframework.security.access.AccessDeniedException(
                    "Rider ownership required");
        return locations.current(id);
    }

    @PostMapping
    public Result update(
            @PathVariable UUID id, @Valid @RequestBody LocationRequest r, Authentication auth) {
        UUID principal = UUID.fromString(auth.getName());
        if (!principal.equals(id))
            throw new org.springframework.security.access.AccessDeniedException(
                    "Rider ownership required");
        locations.update(id, r.lat(), r.lng(), r.heading(), r.speed(), r.timestamp());
        return new Result(true);
    }

    public record Result(boolean success) {}
}
