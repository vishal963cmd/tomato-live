package com.tomato.live.dispatch.controller;

import com.tomato.live.dispatch.service.DispatchService;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/riders/{id}/offers")
public class RiderOfferController {
    private final DispatchService dispatch;

    public RiderOfferController(DispatchService d) {
        dispatch = d;
    }

    @GetMapping
    public Map<String, Object> offers(@PathVariable UUID id, Authentication a) {
        own(id, a);
        return Map.of("offers", dispatch.offers(id));
    }

    @PostMapping("/{offerId}/accept")
    public Map<String, String> accept(
            @PathVariable UUID id, @PathVariable UUID offerId, Authentication a) {
        own(id, a);
        dispatch.accept(id, offerId);
        return Map.of("status", "ACCEPTED");
    }

    private void own(UUID id, Authentication a) {
        if (!id.toString().equals(a.getName()))
            throw new org.springframework.security.access.AccessDeniedException(
                    "Rider ownership required");
    }
}
