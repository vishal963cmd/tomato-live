package com.tomato.live.common;

import com.tomato.live.security.authentication.InvalidCredentialsException;
import com.tomato.live.security.authentication.InvalidRefreshTokenException;

import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class ApiExceptionHandler {
    public record ErrorResponse(boolean success, String errorCode, String message) {}

    @ExceptionHandler(com.tomato.live.order.state.OrderStatus.InvalidTransition.class)
    public ResponseEntity<ErrorResponse> invalidTransition(Exception ignored) {
        return error(
                HttpStatus.CONFLICT,
                "INVALID_ORDER_TRANSITION",
                "Order cannot move to the requested status");
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> concurrentUpdate(OptimisticLockingFailureException ignored) {
        return error(
                HttpStatus.CONFLICT,
                "CONCURRENT_UPDATE",
                "The resource changed; read its current state and retry");
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ErrorResponse> invalidCredentials(InvalidCredentialsException ignored) {
        return error(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Invalid credentials");
    }

    @ExceptionHandler(InvalidRefreshTokenException.class)
    public ResponseEntity<ErrorResponse> invalidRefreshToken(InvalidRefreshTokenException ignored) {
        return error(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Invalid or expired refresh token");
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> accessDenied(AccessDeniedException ignored) {
        return error(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied");
    }

    @ExceptionHandler({
        MethodArgumentNotValidException.class,
        HttpMessageNotReadableException.class
    })
    public ResponseEntity<ErrorResponse> invalidBody(Exception ignored) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request body is invalid");
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> invalidRequest(IllegalArgumentException ignored) {
        return error(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "Request is invalid");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> integrityConflict(
            DataIntegrityViolationException ignored) {
        return error(
                HttpStatus.CONFLICT, "DATA_CONFLICT", "The request conflicts with existing data");
    }

    @ExceptionHandler({DataAccessException.class, CannotCreateTransactionException.class})
    public ResponseEntity<ErrorResponse> databaseUnavailable(Exception ignored) {
        return error(
                HttpStatus.SERVICE_UNAVAILABLE,
                "DEPENDENCY_UNAVAILABLE",
                "The request could not be completed because a required service is unavailable");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ErrorResponse> responseStatus(ResponseStatusException exception) {
        HttpStatusCode status = exception.getStatusCode();
        String code = status.value() == 404 ? "NOT_FOUND" : "REQUEST_FAILED";
        String message =
                status.value() == 404
                        ? "Requested resource was not found"
                        : "Request could not be completed";
        return ResponseEntity.status(status).body(new ErrorResponse(false, code, message));
    }

    private ResponseEntity<ErrorResponse> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(new ErrorResponse(false, code, message));
    }
}
