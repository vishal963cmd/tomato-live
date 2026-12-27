package com.tomato.live.security.authentication;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.customer.entity.CustomerEntity;
import com.tomato.live.customer.repository.CustomerRepository;
import com.tomato.live.security.Role;
import com.tomato.live.security.jwt.JwtService;
import com.tomato.live.security.token.RefreshTokenEntity;
import com.tomato.live.security.token.RefreshTokenRepository;
import com.tomato.live.user.entity.UserEntity;
import com.tomato.live.user.repository.UserRepository;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

class AuthServiceTest {
    private static final String JWT_SECRET = "local-test-secret-key-with-at-least-32-bytes";

    @Test
    void validLoginIssuesAccessAndRefreshTokens() {
        var user = user();
        var saved = new AtomicInteger();
        var service =
                service(userRepository(Map.of(user.getEmail(), user)), new HashMap<>(), saved);

        var response =
                service.login(
                        new AuthDtos.LoginRequest(" customer@example.test ", "correct-password"));

        assertEquals(
                user.getId(),
                new JwtService(JWT_SECRET, 900).validateAndGetUserId(response.accessToken()));
        assertNotNull(response.refreshToken());
        assertEquals("Bearer", response.tokenType());
        assertEquals(1, saved.get());
    }

    @Test
    void publicRegistrationCannotCreatePrivilegedOrIncompleteProfiles() {
        var service = service(userRepository(Map.of()), new HashMap<>(), new AtomicInteger());

        for (Role role : List.of(Role.RESTAURANT, Role.RIDER, Role.ADMIN)) {
            assertThrows(
                    IllegalArgumentException.class,
                    () ->
                            service.register(
                                    new AuthDtos.RegisterRequest(
                                            "new@example.test", "long-password", role)));
        }
    }

    @Test
    void customerRegistrationPersistsCustomerProfile() {
        var savedProfiles = new ArrayList<CustomerEntity>();
        CustomerRepository customers =
                proxy(
                        CustomerRepository.class,
                        (method, args) -> {
                            if (method.getName().equals("save")) {
                                savedProfiles.add((CustomerEntity) args[0]);
                                return args[0];
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
        var service =
                new AuthService(
                        userRepository(Map.of()),
                        customers,
                        passwords(),
                        new JwtService(JWT_SECRET, 900),
                        refreshRepository(new HashMap<>(), new AtomicInteger()));

        var registered =
                service.register(
                        new AuthDtos.RegisterRequest(
                                " Person@Example.Test ", "long-password", Role.CUSTOMER));

        assertEquals("person@example.test", registered.email());
        assertEquals(1, savedProfiles.size());
        assertEquals(registered.id(), savedProfiles.getFirst().getId().toString());
    }

    @Test
    void unknownUserAndWrongPasswordReturnSameAuthenticationFailure() {
        var user = user();
        var service =
                service(
                        userRepository(Map.of(user.getEmail(), user)),
                        new HashMap<>(),
                        new AtomicInteger());

        var missing =
                assertThrows(
                        InvalidCredentialsException.class,
                        () ->
                                service.login(
                                        new AuthDtos.LoginRequest(
                                                "missing@example.test", "candidate-password")));
        var wrong =
                assertThrows(
                        InvalidCredentialsException.class,
                        () ->
                                service.login(
                                        new AuthDtos.LoginRequest(
                                                user.getEmail(), "wrong-password")));
        assertEquals(missing.getMessage(), wrong.getMessage());
    }

    @Test
    void refreshRotatesTokenAndRejectsReuse() {
        var user = user();
        var presented = "opaque-refresh-value";
        var old =
                new RefreshTokenEntity(
                        UUID.randomUUID(), user, hash(presented), Instant.now().plusSeconds(600));
        var stored = new HashMap<String, RefreshTokenEntity>();
        stored.put(hash(presented), old);
        var saved = new AtomicInteger();

        var rotated =
                service(userRepository(Map.of(user.getEmail(), user)), stored, saved)
                        .refresh(presented);
        assertNotNull(old.getRevokedAt());
        assertNotEquals(presented, rotated.refreshToken());
        assertEquals(1, saved.get());
        assertThrows(
                InvalidRefreshTokenException.class,
                () ->
                        service(userRepository(Map.of(user.getEmail(), user)), stored, saved)
                                .refresh(presented));
    }

    @Test
    void expiredRefreshTokenIsRejected() {
        var presented = "expired-refresh-value";
        var old =
                new RefreshTokenEntity(
                        UUID.randomUUID(), user(), hash(presented), Instant.now().minusSeconds(1));
        var stored = new HashMap<String, RefreshTokenEntity>();
        stored.put(hash(presented), old);
        var saved = new AtomicInteger();

        assertThrows(
                InvalidRefreshTokenException.class,
                () -> service(userRepository(Map.of()), stored, saved).refresh(presented));
        assertEquals(0, saved.get());
    }

    @Test
    void logoutRevokesStoredRefreshToken() {
        var presented = "logout-refresh-value";
        var old =
                new RefreshTokenEntity(
                        UUID.randomUUID(), user(), hash(presented), Instant.now().plusSeconds(600));
        var stored = new HashMap<String, RefreshTokenEntity>();
        stored.put(hash(presented), old);

        service(userRepository(Map.of()), stored, new AtomicInteger()).logout(presented);

        assertNotNull(old.getRevokedAt());
    }

    private AuthService service(
            UserRepository users, Map<String, RefreshTokenEntity> stored, AtomicInteger saved) {
        return new AuthService(
                users,
                customerRepository(),
                passwords(),
                new JwtService(JWT_SECRET, 900),
                refreshRepository(stored, saved));
    }

    private CustomerRepository customerRepository() {
        return proxy(
                CustomerRepository.class,
                (method, args) -> {
                    if (method.getName().equals("save")) return args[0];
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private UserRepository userRepository(Map<String, UserEntity> users) {
        return proxy(
                UserRepository.class,
                (method, args) ->
                        switch (method.getName()) {
                            case "findByEmailIgnoreCase" ->
                                    Optional.ofNullable(
                                            users.get(((String) args[0]).toLowerCase()));
                            case "findById" ->
                                    users.values().stream()
                                            .filter(user -> user.getId().equals(args[0]))
                                            .findFirst();
                            case "existsByEmailIgnoreCase" ->
                                    users.containsKey(((String) args[0]).toLowerCase());
                            case "save" -> args[0];
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
    }

    private RefreshTokenRepository refreshRepository(
            Map<String, RefreshTokenEntity> stored, AtomicInteger saved) {
        return proxy(
                RefreshTokenRepository.class,
                (method, args) ->
                        switch (method.getName()) {
                            case "findByTokenHash" -> Optional.ofNullable(stored.get(args[0]));
                            case "save" -> {
                                saved.incrementAndGet();
                                yield args[0];
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        });
    }

    private <T> T proxy(
            Class<T> type, BiFunction<java.lang.reflect.Method, Object[], Object> action) {
        return type.cast(
                Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (ignored, method, args) ->
                                action.apply(method, args == null ? new Object[0] : args)));
    }

    private PasswordEncoder passwords() {
        return new PasswordEncoder() {
            public String encode(CharSequence rawPassword) {
                return "encoded-password";
            }

            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                return "correct-password".contentEquals(rawPassword)
                        && "encoded-password".equals(encodedPassword);
            }
        };
    }

    private UserEntity user() {
        return new UserEntity(
                UUID.randomUUID(), "customer@example.test", "encoded-password", Role.CUSTOMER);
    }

    private String hash(String token) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
