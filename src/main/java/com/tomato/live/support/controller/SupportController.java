package com.tomato.live.support.controller;

import com.tomato.live.support.service.SupportService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/support")
public class SupportController {
    private final SupportService support;

    public SupportController(SupportService s) {
        support = s;
    }

    public record Ask(@NotBlank String question) {}

    @PostMapping("/ask")
    public SupportService.Answer ask(@Valid @RequestBody Ask r, Authentication a) {
        return support.ask(UUID.fromString(a.getName()), r.question());
    }
}
