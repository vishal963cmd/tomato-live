package com.tomato.live.security.jwt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.tomato.live.user.repository.UserRepository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.CannotCreateTransactionException;

import java.lang.reflect.Proxy;
import java.util.UUID;

class JwtAuthenticationFilterTest {
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void databaseFailureDuringUserLookupReturns503InsteadOfInvalidToken401() throws Exception {
        JwtService jwt = new JwtService("test-signing-secret-with-at-least-32-bytes", 900);
        UUID userId = UUID.randomUUID();
        UserRepository users =
                unavailableUserRepository(
                        new DataAccessResourceFailureException("database unavailable"));
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwt, users);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + jwt.issueAccessToken(userId, "CUSTOMER"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (req, res) -> fail("filter must stop when authentication storage is unavailable"));

        assertEquals(503, response.getStatus());
        assertTrue(response.getContentAsString().contains("DEPENDENCY_UNAVAILABLE"));
        assertTrue(!response.getContentAsString().contains("database unavailable"));
    }

    @Test
    void invalidJwtStillReturns401() throws Exception {
        JwtService jwt = new JwtService("test-signing-secret-with-at-least-32-bytes", 900);
        UserRepository users =
                unavailableUserRepository(
                        new DataAccessResourceFailureException("database unavailable"));
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwt, users);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer invalid-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                request, response, (req, res) -> fail("invalid JWT must not reach the controller"));

        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("Invalid bearer token"));
    }

    @Test
    void transactionCreationFailureReturns503() throws Exception {
        JwtService jwt = new JwtService("test-signing-secret-with-at-least-32-bytes", 900);
        UUID userId = UUID.randomUUID();
        UserRepository users =
                unavailableUserRepository(
                        new CannotCreateTransactionException("database unavailable"));
        JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwt, users);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + jwt.issueAccessToken(userId, "CUSTOMER"));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(
                request,
                response,
                (req, res) -> fail("filter must stop while transaction creation fails"));

        assertEquals(503, response.getStatus());
        assertTrue(response.getContentAsString().contains("DEPENDENCY_UNAVAILABLE"));
    }

    private UserRepository unavailableUserRepository(RuntimeException failure) {
        return (UserRepository)
                Proxy.newProxyInstance(
                        UserRepository.class.getClassLoader(),
                        new Class<?>[] {UserRepository.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("findById")) {
                                throw failure;
                            }
                            throw new UnsupportedOperationException(method.getName());
                        });
    }
}
