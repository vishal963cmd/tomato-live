package com.tomato.live.support.service;

import com.tomato.live.tracking.service.EtaService;

import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.regex.Pattern;

@Service
public class SupportService {
    private static final Pattern ORDER_ID =
            Pattern.compile(
                    "(?i)(?:order\\s*)?([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})");
    private static final Pattern ORDER_QUESTION =
            Pattern.compile("(?i)\\b(order|delivery|late|delayed)\\b");
    private final SupportOrderReader orders;
    private final DelayClassifier classifier;
    private final EtaService eta;

    public SupportService(SupportOrderReader orders, DelayClassifier classifier, EtaService eta) {
        this.orders = orders;
        this.classifier = classifier;
        this.eta = eta;
    }

    public record Answer(
            String answer, String orderId, String status, String eta, String delayReason) {}

    public Answer ask(UUID customer, String question) {
        if (question == null || question.isBlank() || question.length() > 1000) {
            throw new IllegalArgumentException(
                    "Question is required and must be under 1000 characters");
        }
        var match = ORDER_ID.matcher(question);
        boolean explicitOrder = match.find();
        if (!explicitOrder && !ORDER_QUESTION.matcher(question).find()) {
            return new Answer(
                    "Please include your order ID so I can look up its current status.",
                    null,
                    null,
                    null,
                    "UNKNOWN");
        }
        var order =
                explicitOrder
                        ? orders.findOwned(UUID.fromString(match.group(1)), customer)
                        : orders.latestActive(customer).orElse(null);
        if (order == null) {
            return new Answer(
                    "No active order was found. Please include an order ID if you need help with a"
                        + " past order.",
                    null,
                    null,
                    null,
                    "UNKNOWN");
        }
        UUID id = order.getId();
        String status = order.getStatus().name();
        String reason = classifier.classify(status, question);
        var estimate = eta.estimate(id);
        String etaText =
                estimate.available() && estimate.etaMinutes() != null
                        ? estimate.etaMinutes() + " min (" + estimate.basis() + ")"
                        : null;
        String detail = etaText == null ? "ETA is unavailable." : etaText + ".";
        String subject = explicitOrder ? "Your order " : "Your most recent active order ";
        return new Answer(
                subject + id + " is currently " + status + ". " + detail,
                id.toString(),
                status,
                etaText,
                reason);
    }
}
