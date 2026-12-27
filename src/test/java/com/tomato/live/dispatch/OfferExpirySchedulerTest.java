package com.tomato.live.dispatch;

import com.tomato.live.dispatch.service.DispatchService;
import com.tomato.live.dispatch.worker.OfferExpiryScheduler;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class OfferExpirySchedulerTest {
    @Test void failedOrderDoesNotBlockLaterPages() {
        UUID first = UUID.randomUUID(), second = UUID.randomUUID(), third = UUID.randomUUID();
        var attempted = new ArrayList<UUID>();
        var dispatch = new DispatchService(null) {
            @Override public List<UUID> recoveryPage(UUID after, int size) {
                if (after == null) return List.of(first, second);
                assertEquals(second, after);
                return List.of(third);
            }
            @Override public boolean offerNext(UUID order) {
                attempted.add(order);
                if (order.equals(first)) throw new IllegalStateException("fixture failure");
                return true;
            }
        };
        new OfferExpiryScheduler(dispatch, 2).expire();
        assertEquals(List.of(first, second, third), attempted);
    }
}
