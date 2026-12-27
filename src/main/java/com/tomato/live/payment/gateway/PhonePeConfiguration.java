package com.tomato.live.payment.gateway;

import com.phonepe.sdk.pg.Env;
import com.phonepe.sdk.pg.payments.v2.StandardCheckoutClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConditionalOnProperty(prefix = "app.phonepe", name = "enabled", havingValue = "true")
public class PhonePeConfiguration {

    @Bean
    public StandardCheckoutClient standardCheckoutClient(
            @Value("${app.phonepe.client-id}") String clientId,
            @Value("${app.phonepe.client-secret}") String clientSecret,
            @Value("${app.phonepe.client-version:1}") Integer clientVersion,
            @Value("${app.phonepe.environment:SANDBOX}") String environment) {

        if (clientId == null || clientId.isBlank() || clientSecret == null || clientSecret.isBlank()) {
            throw new IllegalStateException("PhonePe credentials are missing");
        }
        if (clientVersion == null || clientVersion < 1) {
            throw new IllegalStateException("PhonePe client version must be positive");
        }

        String normalized = environment == null ? "SANDBOX" : environment.trim().toUpperCase();
        Env env = "PROD".equals(normalized) ? Env.PRODUCTION : Env.valueOf(normalized);

        return StandardCheckoutClient.getInstance(
                clientId,
                clientSecret,
                clientVersion,
                env
        );
    }
}