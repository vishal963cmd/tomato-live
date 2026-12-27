package com.tomato.live.evaluation;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomato.live.evaluation.controller.EvaluationController.Near;
import com.tomato.live.evaluation.service.EvaluationActorService.Actor;
import com.tomato.live.evaluation.service.EvaluationActorService.Actors;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;

import java.util.List;

class EvaluationContractTest {
    @Test
    void requiresBothCoordinatesAndAcceptsZero() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertEquals(2, validator.validate(new Near(null, null)).size());
            assertFalse(validator.validate(new Near(91.0, 0.0)).isEmpty());
            assertTrue(validator.validate(new Near(0.0, 0.0)).isEmpty());
        }
    }

    @Test
    void omitsCapacityForNonRiders() throws Exception {
        var actors =
                new Actors(
                        List.of(new Actor("r", "sample", 2)),
                        List.of(new Actor("s", "sample", null)),
                        List.of(new Actor("c", "sample", null)));
        var json = new ObjectMapper().readTree(new ObjectMapper().writeValueAsBytes(actors));
        assertEquals(2, json.path("riders").get(0).path("capacity").asInt());
        assertFalse(json.path("restaurants").get(0).has("capacity"));
        assertFalse(json.path("customers").get(0).has("capacity"));
        assertTrue(json.path("restaurants").get(0).has("id"));
        assertTrue(json.path("restaurants").get(0).has("token"));
    }
}
