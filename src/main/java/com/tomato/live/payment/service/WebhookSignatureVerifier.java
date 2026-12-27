package com.tomato.live.payment.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@Service
public class WebhookSignatureVerifier {
    private final byte[] secret;

    public WebhookSignatureVerifier(@Value("${app.webhook-secret}") String s) {
        if (s == null || s.isBlank()) {
            throw new IllegalArgumentException("Payment webhook secret must not be blank");
        }
        secret = s.getBytes(StandardCharsets.UTF_8);
    }

    public boolean verify(String header, byte[] raw, long toleranceSeconds) {
        try {
            if (header == null) return false;
            String ts = null, sig = null;
            for (String part : header.split(",")) {
                String[] kv = part.trim().split("=", 2);
                if (kv.length == 2) {
                    if (kv[0].equals("t")) ts = kv[1];
                    if (kv[0].equals("v1")) sig = kv[1];
                }
            }
            if (ts == null || sig == null) return false;
            long t = Long.parseLong(ts);
            if (Math.abs(Instant.now().getEpochSecond() - t) > toleranceSeconds) return false;
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret, "HmacSHA256"));
            mac.update((ts + ".").getBytes(StandardCharsets.UTF_8));
            byte[] expected = mac.doFinal(raw);
            return MessageDigest.isEqual(expected, HexFormat.of().parseHex(sig));
        } catch (Exception e) {
            return false;
        }
    }
}
