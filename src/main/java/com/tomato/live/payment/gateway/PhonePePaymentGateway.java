package com.tomato.live.payment.gateway;

import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import com.phonepe.sdk.pg.payments.v2.models.request.StandardCheckoutPayRequest;
import com.phonepe.sdk.pg.payments.v2.models.response.StandardCheckoutPayResponse;
import com.tomato.live.payment.service.PaymentGateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

@Service
@ConditionalOnProperty(prefix = "app.phonepe", name = "enabled", havingValue = "true")
public class PhonePePaymentGateway implements PaymentGateway {

    private final StandardCheckoutClient client;
    private final String redirectUrl;

    public PhonePePaymentGateway(
            StandardCheckoutClient client,
            @Value("${app.phonepe.redirect-url}") String redirectUrl) {
        this.client = client;
        this.redirectUrl = redirectUrl;
    }

    @Override
    public InitiationResult initiate(
            UUID orderId,
            BigDecimal amount,
            String currency) {

        if (!"INR".equalsIgnoreCase(currency)) {
            throw new IllegalArgumentException("PhonePe checkout supports INR in this integration");
        }

        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Invalid payment amount");
        }

        long amountInPaise = amount
                .setScale(2, RoundingMode.UNNECESSARY)
                .movePointRight(2)
                .longValueExact();

        // Stable merchant order ID for this order.
        String merchantOrderId = orderId.toString();

        StandardCheckoutPayRequest request =
                StandardCheckoutPayRequest.builder()
                        .merchantOrderId(merchantOrderId)
                        .amount(amountInPaise)
                        .redirectUrl(redirectUrl)
                        .build();

        StandardCheckoutPayResponse response = client.pay(request);

        if (response == null || response.getRedirectUrl() == null
                || response.getRedirectUrl().isBlank()) {
            throw new IllegalStateException("PhonePe did not return a checkout URL");
        }

        return new InitiationResult(
                "PHONEPE",
                merchantOrderId,
                response.getRedirectUrl()
        );
    }
}