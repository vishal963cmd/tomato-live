package com.tomato.live.support.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration
public class SupportClientConfig {
    @Bean(destroyMethod = "close")
    HttpClient supportHttpClient(
            @Value("${app.support.connect-timeout-ms:2000}") long connectTimeout) {
        if (connectTimeout < 1)
            throw new IllegalArgumentException("Invalid support connection timeout");
        return HttpClient.newBuilder().connectTimeout(Duration.ofMillis(connectTimeout)).build();
    }

    @Bean("supportRestClientBuilder")
    RestClient.Builder supportRestClientBuilder(
            HttpClient supportHttpClient,
            @Value("${app.support.read-timeout-ms:5000}") long readTimeout) {
        if (readTimeout < 1) throw new IllegalArgumentException("Invalid support read timeout");
        var factory = new JdkClientHttpRequestFactory(supportHttpClient);
        factory.setReadTimeout(Duration.ofMillis(readTimeout));
        return RestClient.builder().requestFactory(factory);
    }
}
