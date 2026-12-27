package com.tomato.live.order.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class OrderPricing {
    private static final BigDecimal MAX_TOTAL = new BigDecimal("9999999999.99");

    private OrderPricing() {}

    static BigDecimal total(List<OrderService.Line> lines, Map<UUID, BigDecimal> prices) {
        BigDecimal total = BigDecimal.ZERO;
        for (OrderService.Line line : lines) {
            BigDecimal price = prices.get(line.menuItemId());
            if (price == null || price.signum() < 0) {
                throw new IllegalArgumentException("Menu item unavailable for restaurant");
            }
            total = total.add(price.multiply(BigDecimal.valueOf(line.quantity())));
        }
        total = total.setScale(2, RoundingMode.HALF_UP);
        if (total.compareTo(MAX_TOTAL) > 0) {
            throw new IllegalArgumentException("Order total exceeds the supported amount");
        }
        return total;
    }
}
