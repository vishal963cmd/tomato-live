package com.tomato.live.payment.service;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Provider-independent payment gateway abstraction. External provider implementations must be wired
 * as a Spring bean when live payment initiation is enabled.
 */
public interface PaymentGateway {
    record InitiationResult(String provider, String reference, String checkoutUrl) {}

    InitiationResult initiate(UUID orderId, BigDecimal amount, String currency);
}
