package com.tomato.live.payment.controller;

import com.tomato.live.payment.service.*;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class PaymentWebhookController {
    private final WebhookSignatureVerifier verifier;
    private final PaymentWebhookService payments;
    private final long tolerance;

    public PaymentWebhookController(
            WebhookSignatureVerifier v,
            PaymentWebhookService p,
            @Value("${app.webhook-tolerance-seconds:300}") long t) {
        verifier = v;
        payments = p;
        tolerance = t;
    }

    @PostMapping(value = "/webhook", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> webhook(
            @RequestHeader(value = "X-Signature", required = false) String sig,
            @RequestBody byte[] raw) {
        if (!verifier.verify(sig, raw, tolerance))
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new Result(false, "INVALID_SIGNATURE"));
        PaymentWebhookService.Outcome outcome = payments.process(raw);
        return ResponseEntity.ok(new Result(true, outcome.name()));
    }

    public record Result(boolean success, String status) {}
}
