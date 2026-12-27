package com.tomato.live.security.jwt;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.util.UUID;

class JwtServiceTest {
    private static final String SECRET = "local-test-secret-key-with-at-least-32-bytes";

    @Test
    void issuedAccessTokenAuthenticatesExpectedUser() {
        var service = new JwtService(SECRET, 900);
        var userId = UUID.randomUUID();

        var token = service.issueAccessToken(userId, "CUSTOMER");

        assertEquals(userId, service.validateAndGetUserId(token));
    }

    @Test
    void malformedAndExpiredAccessTokensAreRejected() {
        assertThrows(
                RuntimeException.class,
                () -> new JwtService(SECRET, 900).validateAndGetUserId("not-a-jwt"));

        var expired = new JwtService(SECRET, -60).issueAccessToken(UUID.randomUUID(), "CUSTOMER");
        assertThrows(
                RuntimeException.class,
                () -> new JwtService(SECRET, 900).validateAndGetUserId(expired));
    }
}
