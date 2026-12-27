package com.tomato.live.evaluation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.tomato.live.evaluation.service.EvaluationActorService;
import com.tomato.live.security.jwt.JwtService;
import com.tomato.live.user.repository.UserRepository;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;

class EvaluationActorServiceTest {
    private static final String JWT_SECRET = "evaluation-test-secret-key-at-least-32-bytes";

    @Test
    void disabledEndpointReturnsNotFoundWithoutCreatingActors() {
        AtomicInteger saves = new AtomicInteger();
        var service = service(false, saves, new RecordingJdbcTemplate());

        ResponseStatusException error =
                assertThrows(ResponseStatusException.class, () -> service.create(1, 1, 1, 0, 0, 1));

        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
        assertEquals(0, saves.get());
    }

    @Test
    void createsRoleTokensAndPersistsEachRequestedActor() {
        AtomicInteger saves = new AtomicInteger();
        RecordingJdbcTemplate jdbc = new RecordingJdbcTemplate();
        var service = service(true, saves, jdbc);

        var actors = service.create(1, 1, 1, 12.5, 77.25, 3);
        JwtService verifier = new JwtService(JWT_SECRET, 900);

        assertEquals(1, actors.riders().size());
        assertEquals(1, actors.restaurants().size());
        assertEquals(1, actors.customers().size());
        assertEquals(3, saves.get());
        assertEquals(3, jdbc.statements.size());
        assertEquals(
                UUID.fromString(actors.riders().getFirst().id()),
                verifier.validateAndGetUserId(actors.riders().getFirst().token()));
        assertEquals(
                UUID.fromString(actors.restaurants().getFirst().id()),
                verifier.validateAndGetUserId(actors.restaurants().getFirst().token()));
        assertEquals(
                UUID.fromString(actors.customers().getFirst().id()),
                verifier.validateAndGetUserId(actors.customers().getFirst().token()));
        assertEquals(Integer.valueOf(3), actors.riders().getFirst().capacity());
        assertEquals(null, actors.restaurants().getFirst().capacity());
        assertEquals(null, actors.customers().getFirst().capacity());
    }

    @Test
    void generatedRiderLocationsStayWithinBoundsAtCoordinateEdges() {
        RecordingJdbcTemplate jdbc = new RecordingJdbcTemplate();
        var service = service(true, new AtomicInteger(), jdbc);

        service.create(11, 0, 0, 90, 180, 1);

        for (Object[] args : jdbc.arguments) {
            double longitude = ((Number) args[2]).doubleValue();
            double latitude = ((Number) args[3]).doubleValue();
            org.junit.jupiter.api.Assertions.assertTrue(longitude >= -180 && longitude <= 180);
            org.junit.jupiter.api.Assertions.assertTrue(latitude >= -90 && latitude <= 90);
        }
    }

    @Test
    void invalidCountsCapacityAndNonFiniteCoordinatesAreRejectedBeforeWrites() {
        AtomicInteger saves = new AtomicInteger();
        RecordingJdbcTemplate jdbc = new RecordingJdbcTemplate();
        var service = service(true, saves, jdbc);

        assertThrows(IllegalArgumentException.class, () -> service.create(301, 0, 0, 0, 0, 1));
        assertThrows(
                IllegalArgumentException.class, () -> service.create(0, 0, 0, Double.NaN, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> service.create(0, 0, 0, 0, 0, 21));
        assertEquals(0, saves.get());
        assertEquals(0, jdbc.statements.size());
    }

    private EvaluationActorService service(
            boolean enabled, AtomicInteger saves, RecordingJdbcTemplate jdbc) {
        UserRepository users =
                proxy(
                        UserRepository.class,
                        (method, args) -> {
                            if (method.getName().equals("save")
                                    || method.getName().equals("saveAndFlush")) {
                                saves.incrementAndGet();
                                return args[0];
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
        PasswordEncoder encoder =
                new PasswordEncoder() {
                    @Override
                    public String encode(CharSequence rawPassword) {
                        return "encoded:" + rawPassword;
                    }

                    @Override
                    public boolean matches(CharSequence rawPassword, String encodedPassword) {
                        return encodedPassword.equals(encode(rawPassword));
                    }
                };
        return new EvaluationActorService(
                enabled, users, jdbc, encoder, new JwtService(JWT_SECRET, 900));
    }

    private <T> T proxy(
            Class<T> type, BiFunction<java.lang.reflect.Method, Object[], Object> action) {
        return type.cast(
                java.lang.reflect.Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (ignored, method, args) ->
                                action.apply(method, args == null ? new Object[0] : args)));
    }

    private static final class RecordingJdbcTemplate extends JdbcTemplate {
        private final List<String> statements = new ArrayList<>();
        private final List<Object[]> arguments = new ArrayList<>();

        @Override
        public int update(String sql, Object... args) {
            statements.add(sql);
            arguments.add(args.clone());
            return 1;
        }
    }
}
