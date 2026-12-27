package com.tomato.live.restaurant;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.restaurant.controller.RestaurantProfileController.Update;

import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;

class RestaurantProfileValidationTest {
    @Test
    void coordinatesMustBeProvidedTogether() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var validator = factory.getValidator();
            assertTrue(validator.validate(new Update("Restaurant", null, null, true)).isEmpty());
            assertTrue(validator.validate(new Update("Restaurant", 37.0, -122.0, true)).isEmpty());
            assertFalse(validator.validate(new Update("Restaurant", 37.0, null, true)).isEmpty());
            assertFalse(validator.validate(new Update("Restaurant", null, -122.0, true)).isEmpty());
            assertFalse(validator.validate(new Update("Restaurant", 91.0, 0.0, true)).isEmpty());
        }
    }
}
