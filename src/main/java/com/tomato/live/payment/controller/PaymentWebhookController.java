package com.tomato.live.payment.controller;

import com.tomato.live.payment.service.*;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {
    private final WebhookSignatureVerifier verifier;
    private final PaymentWebhookService payments;
    private final long tolerance;
    private final Counter invalidSignature;
    private final Counter processed;
    private final Counter duplicate;
    private final Counter failed;

    public PaymentWebhookController(
            WebhookSignatureVerifier v,
            PaymentWebhookService p,
            @Value("${app.webhook-tolerance-seconds:300}") long t) {
        this(v, p, t, new SimpleMeterRegistry());
    }

    @Autowired
    public PaymentWebhookController(
            WebhookSignatureVerifier v,
            PaymentWebhookService p,
            @Value("${app.webhook-tolerance-seconds:300}") long t,
            MeterRegistry metrics) {
        verifier = v;
        payments = p;
        tolerance = t;
        invalidSignature = metrics.counter("tomato.payments.invalid_signature");
        processed = metrics.counter("tomato.payments.processed");
        duplicate = metrics.counter("tomato.payments.duplicate");
        failed = metrics.counter("tomato.payments.failed");
    }

    @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> webhook(
            @RequestHeader(value = "X-Signature", required = false) String sig,
            @RequestBody byte[] raw) {
        if (!verifier.verify(sig, raw, tolerance)) {
            invalidSignature.increment();
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new Result(false, "INVALID_SIGNATURE"));
        }
        PaymentWebhookService.Outcome outcome = payments.process(raw);
        switch (outcome) {
            case PROCESSED -> processed.increment();
            case DUPLICATE -> duplicate.increment();
            case FAILED -> failed.increment();
        }
        return ResponseEntity.ok(new Result(true, outcome.name()));
    }

    public record Result(boolean success, String status) {}
}
