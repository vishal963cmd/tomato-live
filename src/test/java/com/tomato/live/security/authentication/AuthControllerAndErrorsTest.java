package com.tomato.live.security.authentication;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.tomato.live.common.ApiExceptionHandler;

import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.server.ResponseStatusException;

class AuthControllerAndErrorsTest {
    @Test
    void successfulLoginReturnsTheDocumentedTokenResponse() {
        var expected = new AuthDtos.TokenResponse("access-test", "refresh-test", "Bearer", 900);
        AuthService service =
                new AuthService(null, null, null, null, null) {
                    @Override
                    public AuthDtos.TokenResponse login(AuthDtos.LoginRequest request) {
                        return expected;
                    }
                };

        var actual =
                new AuthController(service)
                        .login(
                                new AuthDtos.LoginRequest(
                                        "customer@example.test", "candidate-password"));

        assertEquals(expected, actual);
    }

    @Test
    void invalidCredentialsAreMappedTo401() {
        var result =
                new ApiExceptionHandler().invalidCredentials(new InvalidCredentialsException());
        assertEquals(HttpStatus.UNAUTHORIZED, result.getStatusCode());
        assertEquals("UNAUTHORIZED", result.getBody().errorCode());
    }

    @Test
    void invalidRefreshTokensAreMappedTo401() {
        var result =
                new ApiExceptionHandler().invalidRefreshToken(new InvalidRefreshTokenException());
        assertEquals(HttpStatus.UNAUTHORIZED, result.getStatusCode());
        assertEquals("UNAUTHORIZED", result.getBody().errorCode());
    }

    @Test
    void authorizationFailuresUseTheSafeApiErrorContract() {
        var result =
                new ApiExceptionHandler()
                        .accessDenied(new AccessDeniedException("internal detail"));
        assertEquals(HttpStatus.FORBIDDEN, result.getStatusCode());
        assertEquals("FORBIDDEN", result.getBody().errorCode());
        assertEquals("Access denied", result.getBody().message());
    }

    @Test
    void missingFieldsAreMappedTo400() throws Exception {
        MethodParameter parameter =
                new MethodParameter(
                        AuthController.class.getMethod("login", AuthDtos.LoginRequest.class), 0);
        var binding = new BeanPropertyBindingResult(new AuthDtos.LoginRequest("", ""), "request");
        var failure = new MethodArgumentNotValidException(parameter, binding);

        var result = new ApiExceptionHandler().invalidBody(failure);

        assertEquals(HttpStatus.BAD_REQUEST, result.getStatusCode());
        assertEquals("INVALID_REQUEST", result.getBody().errorCode());
    }

    @Test
    void malformedJsonIsMappedTo400() {
        var failure =
                new HttpMessageNotReadableException(
                        "Malformed JSON", new MockHttpInputMessage(new byte[] {'{'}));

        var result = new ApiExceptionHandler().invalidBody(failure);

        assertEquals(HttpStatus.BAD_REQUEST, result.getStatusCode());
        assertEquals("INVALID_REQUEST", result.getBody().errorCode());
    }

    @Test
    void notFoundStatusIsPreservedWithoutErrorDispatch() {
        var result =
                new ApiExceptionHandler()
                        .responseStatus(
                                new ResponseStatusException(
                                        HttpStatus.NOT_FOUND, "internal detail"));
        assertEquals(HttpStatus.NOT_FOUND, result.getStatusCode());
        assertEquals("NOT_FOUND", result.getBody().errorCode());
        assertEquals("Requested resource was not found", result.getBody().message());
    }

    @Test
    void databaseConstraintConflictIsReturnedAsSafe409() {
        var result =
                new ApiExceptionHandler()
                        .integrityConflict(
                                new DataIntegrityViolationException("private constraint detail"));
        assertEquals(HttpStatus.CONFLICT, result.getStatusCode());
        assertEquals("DATA_CONFLICT", result.getBody().errorCode());
        assertEquals("The request conflicts with existing data", result.getBody().message());
    }

    @Test
    void databaseOutageIsReturnedAsSafe503() {
        var result =
                new ApiExceptionHandler()
                        .databaseUnavailable(
                                new DataAccessResourceFailureException(
                                        "private connection detail"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, result.getStatusCode());
        assertEquals("DEPENDENCY_UNAVAILABLE", result.getBody().errorCode());
        assertEquals(
                "The request could not be completed because a required service is unavailable",
                result.getBody().message());
    }

    @Test
    void transactionCouldNotStartIsReturnedAsSafe503() {
        var result =
                new ApiExceptionHandler()
                        .databaseUnavailable(
                                new CannotCreateTransactionException("private connection detail"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, result.getStatusCode());
        assertEquals("DEPENDENCY_UNAVAILABLE", result.getBody().errorCode());
    }
}
