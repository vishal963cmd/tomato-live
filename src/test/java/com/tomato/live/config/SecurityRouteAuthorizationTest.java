package com.tomato.live.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

import com.tomato.live.security.authentication.AuthController;
import com.tomato.live.security.authentication.AuthDtos;
import com.tomato.live.security.authentication.AuthService;
import com.tomato.live.security.jwt.JwtAuthenticationFilter;
import com.tomato.live.security.jwt.JwtService;
import com.tomato.live.security.ratelimit.RedisRateLimiter;
import com.tomato.live.user.repository.UserRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

class SecurityRouteAuthorizationTest {
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private StubAuthService authService;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(RouteTestConfiguration.class);
        context.refresh();
        mvc = webAppContextSetup(context).apply(springSecurity()).build();
        authService = context.getBean(StubAuthService.class);
    }

    @AfterEach
    void closeContext() {
        context.close();
    }

    @Test
    void loginIsPublicAndDoesNotRequireCsrfToken() throws Exception {
        mvc.perform(
                        post("/api/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"email\":\"customer@example.test\",\"password\":\"candidate-password\"}"))
                .andExpect(status().isOk());

        assertEquals(1, authService.loginCalls.get());
    }

    @Test
    void swaggerRoutesAreNotRejectedByAuthentication() throws Exception {
        mvc.perform(get("/docs")).andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }

    @Test
    void currentUserRouteRemainsProtected() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    @Test
    void roleProtectedRoutesReturnForbiddenForWrongRole() throws Exception {
        mvc.perform(
                        get("/api/admin/metrics")
                                .with(
                                        org.springframework.security.test.web.servlet.request
                                                .SecurityMockMvcRequestPostProcessors.user(
                                                        "user-1")
                                                .roles("CUSTOMER")))
                .andExpect(status().isForbidden());
    }

    @Configuration
    @EnableWebMvc
    @EnableWebSecurity
    @Import(SecurityConfig.class)
    static class RouteTestConfiguration {
        @Bean
        AuthController authController(StubAuthService service) {
            return new AuthController(service);
        }

        @Bean
        StubAuthService authService() {
            return new StubAuthService();
        }

        @Bean
        JwtService jwtService() {
            return new JwtService("test-signing-secret-with-at-least-32-bytes", 900);
        }

        @Bean
        UserRepository userRepository() {
            return (UserRepository)
                    Proxy.newProxyInstance(
                            UserRepository.class.getClassLoader(),
                            new Class<?>[] {UserRepository.class},
                            (proxy, method, args) -> {
                                if (method.getReturnType() == Optional.class)
                                    return Optional.empty();
                                if (method.getReturnType() == boolean.class) return false;
                                if (method.getReturnType() == int.class) return 0;
                                if (method.getReturnType() == long.class) return 0L;
                                return null;
                            });
        }

        @Bean
        JwtAuthenticationFilter jwtAuthenticationFilter(JwtService jwt, UserRepository users) {
            return new JwtAuthenticationFilter(jwt, users);
        }

        @Bean
        RedisRateLimiter redisRateLimiter() {
            return new RedisRateLimiter(
                    new org.springframework.data.redis.core.StringRedisTemplate()) {
                @Override
                public boolean allow(String key, int limit, java.time.Duration window) {
                    return true;
                }
            };
        }
    }

    static class StubAuthService extends AuthService {
        private final AtomicInteger loginCalls = new AtomicInteger();

        StubAuthService() {
            super(null, null, null, null, null);
        }

        @Override
        public AuthDtos.TokenResponse login(AuthDtos.LoginRequest request) {
            loginCalls.incrementAndGet();
            return new AuthDtos.TokenResponse("access", "refresh", "Bearer", 900);
        }
    }
}
