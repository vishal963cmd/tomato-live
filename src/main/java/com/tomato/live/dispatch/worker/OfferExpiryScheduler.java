package com.tomato.live.dispatch.worker;

import com.tomato.live.dispatch.service.DispatchService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.UUID;

@Component
public class OfferExpiryScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(OfferExpiryScheduler.class);
    private final DispatchService dispatch;
    private final int pageSize;

    public OfferExpiryScheduler(
            DispatchService dispatch,
            @Value("${app.dispatch.recovery-page-size:100}") int pageSize) {
        if (pageSize < 1 || pageSize > 5000)
            throw new IllegalArgumentException("Invalid recovery page size");
        this.dispatch = dispatch;
        this.pageSize = pageSize;
    }

    @Scheduled(fixedDelayString = "${app.dispatch.expiry-scan-ms:1000}")
    public void expire() {
        // Each offer uses its own transaction and releases its rider lock before the next order.
        UUID after = null;
        while (true) {
            var page = dispatch.recoveryPage(after, pageSize);
            if (page.isEmpty()) return;
            for (UUID order : page) {
                try {
                    dispatch.offerNext(order);
                } catch (RuntimeException failure) {
                    LOG.warn("Dispatch recovery failed; retrying on a later scan ({})", failure.getClass().getSimpleName());
                }
            }
            after = page.getLast();
            if (page.size() < pageSize) return;
        }
    }
}
