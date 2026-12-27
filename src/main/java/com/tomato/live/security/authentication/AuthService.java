package com.tomato.live.security.authentication;

import com.tomato.live.customer.entity.CustomerEntity;
import com.tomato.live.customer.repository.CustomerRepository;
import com.tomato.live.security.Role;
import com.tomato.live.security.jwt.JwtService;
import com.tomato.live.security.token.*;
import com.tomato.live.user.entity.UserEntity;
import com.tomato.live.user.repository.UserRepository;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class AuthService {
    private final UserRepository users;
    private final CustomerRepository customers;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final RefreshTokenRepository refreshTokens;

    public AuthService(
            UserRepository u,
            CustomerRepository c,
            PasswordEncoder p,
            JwtService j,
            RefreshTokenRepository r) {
        users = u;
        customers = c;
        passwords = p;
        jwt = j;
        refreshTokens = r;
    }

    @Transactional
    public AuthDtos.UserResponse register(AuthDtos.RegisterRequest r) {
        if (r.role() != Role.CUSTOMER)
            throw new IllegalArgumentException(
                    "Public registration is limited to customer accounts");
        String email = r.email().trim().toLowerCase();
        if (users.existsByEmailIgnoreCase(email))
            throw new IllegalArgumentException("Email is already registered");
        UserEntity u =
                users.save(
                        new UserEntity(
                                UUID.randomUUID(),
                                email,
                                passwords.encode(r.password()),
                                r.role()));
        customers.save(new CustomerEntity(u.getId()));
        return view(u);
    }

    @Transactional
    public AuthDtos.TokenResponse login(AuthDtos.LoginRequest r) {
        UserEntity u =
                users.findByEmailIgnoreCase(r.email().trim())
                        .orElseThrow(InvalidCredentialsException::new);
        if (!passwords.matches(r.password(), u.getPasswordHash()))
            throw new InvalidCredentialsException();
        return issue(u);
    }

    @Transactional
    public AuthDtos.TokenResponse refresh(String presented) {
        RefreshTokenEntity old =
                refreshTokens
                        .findByTokenHash(hash(presented))
                        .orElseThrow(InvalidRefreshTokenException::new);
        if (old.getRevokedAt() != null || !old.getExpiresAt().isAfter(Instant.now()))
            throw new InvalidRefreshTokenException();
        old.revoke();
        return issue(old.getUser());
    }

    @Transactional
    public void logout(String presented) {
        refreshTokens.findByTokenHash(hash(presented)).ifPresent(RefreshTokenEntity::revoke);
    }

    public AuthDtos.UserResponse me(UUID userId) {
        return view(
                users.findById(userId)
                        .orElseThrow(() -> new IllegalArgumentException("User not found")));
    }

    private AuthDtos.TokenResponse issue(UserEntity u) {
        String refresh = UUID.randomUUID() + "." + UUID.randomUUID();
        refreshTokens.save(
                new RefreshTokenEntity(
                        UUID.randomUUID(),
                        u,
                        hash(refresh),
                        Instant.now().plus(30, ChronoUnit.DAYS)));
        return new AuthDtos.TokenResponse(
                jwt.issueAccessToken(u.getId(), u.getRole().name()), refresh, "Bearer", 900);
    }

    private String hash(String raw) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private AuthDtos.UserResponse view(UserEntity u) {
        return new AuthDtos.UserResponse(u.getId().toString(), u.getEmail(), u.getRole());
    }
}
