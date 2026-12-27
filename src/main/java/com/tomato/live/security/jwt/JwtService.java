package com.tomato.live.security.jwt;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

@Service
public class JwtService {
    private final SecretKey key;
    private final long accessSeconds;

    public JwtService(
            @Value("${app.jwt-secret}") String secret,
            @Value("${app.jwt-access-seconds:900}") long seconds) {
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("JWT secret must be at least 32 bytes");
        }
        key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        accessSeconds = seconds;
    }

    public String issueAccessToken(UUID id, String role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(id.toString())
                .claim("role", role)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(accessSeconds)))
                .signWith(key)
                .compact();
    }

    public record VerifiedToken(UUID userId, Instant expiresAt) {}

    public VerifiedToken verify(String token) {
        var claims = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
        return new VerifiedToken(
                UUID.fromString(claims.getSubject()), claims.getExpiration().toInstant());
    }

    public UUID validateAndGetUserId(String token) {
        return verify(token).userId();
    }
}
