package com.tomato.live.payment.service;

import java.util.UUID;

/**
 * Provider-independent payment status reconciliation abstraction for polling external payment state
 * when an order is awaiting payment.
 */
public interface PaymentReconciler {
    String reconcile(UUID orderId);
}
