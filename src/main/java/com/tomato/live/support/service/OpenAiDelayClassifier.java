package com.tomato.live.support.service;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import java.util.*;

@Component
public class OpenAiDelayClassifier implements DelayClassifier {
    private static final Set<String> LABELS =
            Set.of(
                    "PAYMENT_PENDING",
                    "RESTAURANT_PREPARATION",
                    "RIDER_ASSIGNMENT",
                    "RIDER_TRAVEL",
                    "UNKNOWN");
    private final String endpoint;
    private final String key;
    private final String model;
    private final RestClient client;

    public OpenAiDelayClassifier(
            @Value("${AI_API_URL:}") String endpoint,
            @Value("${AI_API_KEY:}") String key,
            @Value("${AI_MODEL:gpt-4o-mini}") String model,
            @Qualifier("supportRestClientBuilder") RestClient.Builder builder) {
        this.endpoint = endpoint;
        this.key = key;
        this.model = model;
        this.client = builder.build();
    }

    public String classify(String status, String question) {
        if (endpoint.isBlank() || key.isBlank()) return "UNKNOWN";
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                return classifyOnce(status, question);
            } catch (ResourceAccessException transientFailure) {
                if (attempt == 1) return "UNKNOWN";
            } catch (HttpServerErrorException failure) {
                int code = failure.getStatusCode().value();
                if (attempt == 1 || (code != 502 && code != 503 && code != 504)) return "UNKNOWN";
            } catch (RuntimeException failure) {
                return "UNKNOWN";
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return "UNKNOWN";
            }
        }
        return "UNKNOWN";
    }

    private String classifyOnce(String status, String question) {
        List<Map<String, String>> messages =
                List.of(
                        Map.of(
                                "role",
                                "system",
                                "content",
                                "Classify delay based only on verified status. Return exactly one"
                                    + " label: PAYMENT_PENDING, RESTAURANT_PREPARATION,"
                                    + " RIDER_ASSIGNMENT, RIDER_TRAVEL, UNKNOWN. Never return"
                                    + " prose."),
                        Map.of(
                                "role",
                                "user",
                                "content",
                                "verified_status=" + status + "; question=" + question));
        Map<?, ?> payload = Map.of("model", model, "temperature", 0, "messages", messages);
        Map<?, ?> response =
                client.post()
                        .uri(endpoint)
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Authorization", "Bearer " + key)
                        .body(payload)
                        .retrieve()
                        .body(Map.class);
        Object choices = response == null ? null : response.get("choices");
        if (!(choices instanceof List<?> list) || list.isEmpty()) return "UNKNOWN";
        Object message = ((Map<?, ?>) list.getFirst()).get("message");
        String label = String.valueOf(((Map<?, ?>) message).get("content")).trim();
        return LABELS.contains(label) && compatible(status, label) ? label : "UNKNOWN";
    }

    private boolean compatible(String status, String label) {
        if (status == null) return false;
        return switch (status) {
            case "PENDING_PAYMENT" -> label.equals("PAYMENT_PENDING");
            case "PLACED", "ACCEPTED" -> label.equals("RESTAURANT_PREPARATION");
            case "READY" -> label.equals("RIDER_ASSIGNMENT");
            case "PICKED_UP" -> label.equals("RIDER_TRAVEL");
            default -> false;
        };
    }
}
