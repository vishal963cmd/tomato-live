package com.tomato.live.payment.gateway;

import com.phonepe.sdk.pg.common.models.response.CallbackResponse;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments/phonepe")
@ConditionalOnProperty(prefix = "app.phonepe", name = "enabled", havingValue = "true")
public class PhonePeCallbackController {

    private final StandardCheckoutClient client;
    private final PhonePeCallbackService callbackService;
    private final String username;
    private final String password;
    private final Counter invalidSignature;

    public PhonePeCallbackController(
            StandardCheckoutClient client,
            PhonePeCallbackService callbackService,
            @Value("${app.phonepe.callback-username}") String username,
            @Value("${app.phonepe.callback-password}") String password) {
        this(client, callbackService, username, password, new SimpleMeterRegistry());
    }

    @Autowired
    public PhonePeCallbackController(
            StandardCheckoutClient client,
            PhonePeCallbackService callbackService,
            @Value("${app.phonepe.callback-username}") String username,
            @Value("${app.phonepe.callback-password}") String password,
            MeterRegistry metrics) {
        if (username == null || username.isBlank() || password == null || password.isBlank()) {
            throw new IllegalStateException("PhonePe callback credentials are missing");
        }
        this.client = client;
        this.callbackService = callbackService;
        this.username = username;
        this.password = password;
        this.invalidSignature = metrics.counter("tomato.payments.invalid_signature");
    }

    public record CallbackResult(boolean success, String status) {}

    @PostMapping(
            value = "/callback",
            consumes = "application/json"
    )
    public ResponseEntity<CallbackResult> callback(
            @RequestHeader(value = "Authorization", required = false) String authorization,
            @RequestBody String rawBody) {

        final CallbackResponse verified;

        try {
            verified = client.validateCallback(
                    username,
                    password,
                    authorization,
                    rawBody
            );
        } catch (Exception ex) {
            invalidSignature.increment();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new CallbackResult(false, "INVALID_SIGNATURE"));
        }

        String result = callbackService.process(verified);
        return ResponseEntity.ok(new CallbackResult(true, result));
    }
}