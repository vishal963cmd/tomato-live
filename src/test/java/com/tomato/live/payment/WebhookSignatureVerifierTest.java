package com.tomato.live.payment;

import static org.junit.jupiter.api.Assertions.*;

import com.tomato.live.payment.service.WebhookSignatureVerifier;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

class WebhookSignatureVerifierTest {
    @Test
    void acceptsFreshValidSignatureAndRejectsWrongBody() {
        String secret = "whsec_aiopen_r2_test",
                body = "{\"id\":\"evt\"}",
                ts = Long.toString(Instant.now().getEpochSecond());
        assertTrue(
                new WebhookSignatureVerifier(secret)
                        .verify(
                                sign(secret, ts, body),
                                body.getBytes(StandardCharsets.UTF_8),
                                300));
        assertFalse(
                new WebhookSignatureVerifier(secret)
                        .verify(
                                sign(secret, ts, body),
                                "{}".getBytes(StandardCharsets.UTF_8),
                                300));
        assertThrows(
                IllegalArgumentException.class, () -> new WebhookSignatureVerifier("  "));
    }

    private String sign(String sec, String ts, String body) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(sec.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return "t="
                    + ts
                    + ",v1="
                    + HexFormat.of()
                            .formatHex(
                                    m.doFinal((ts + "." + body).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
