package com.tomato.live.evaluation.controller;

import com.tomato.live.evaluation.service.EvaluationActorService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/eval")
public class EvaluationController {
    private final EvaluationActorService actors;

    public EvaluationController(EvaluationActorService actors) {
        this.actors = actors;
    }

    public record Near(
            @NotNull @DecimalMin("-90") @DecimalMax("90") Double lat,
            @NotNull @DecimalMin("-180") @DecimalMax("180") Double lng) {}

    public record Request(
            @Min(0) int riders,
            @Min(0) int restaurants,
            @Min(0) int customers,
            @NotNull @Valid Near near,
            @Min(1) int rider_capacity) {}

    @PostMapping("/actors")
    public EvaluationActorService.Actors actors(@Valid @RequestBody Request request) {
        return actors.create(
                request.riders(),
                request.restaurants(),
                request.customers(),
                request.near().lat(),
                request.near().lng(),
                request.rider_capacity());
    }
}
