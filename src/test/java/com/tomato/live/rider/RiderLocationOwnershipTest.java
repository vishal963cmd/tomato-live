package com.tomato.live.rider;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.tomato.live.rider.controller.RiderLocationController;
import com.tomato.live.rider.service.RiderLocationService;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.time.Instant;
import java.util.UUID;

class RiderLocationOwnershipTest {
    @Test
    void rejectsCrossRiderLocationReadAndUpdateAndAllowsOwner() {
        UUID riderId = UUID.randomUUID();
        UUID otherRiderId = UUID.randomUUID();
        Instant seenAt = Instant.now();
        RiderLocationService service =
                new RiderLocationService(null, null) {
                    @Override
                    public CurrentLocation current(UUID rider) {
                        assertEquals(riderId, rider);
                        return new CurrentLocation(37.0, -122.0, seenAt, true);
                    }

                    @Override
                    public void update(
                            UUID rider,
                            double lat,
                            double lng,
                            double heading,
                            double speed,
                            Instant timestamp) {
                        assertEquals(riderId, rider);
                    }
                };
        RiderLocationController controller = new RiderLocationController(service);

        Authentication otherAuth =
                new UsernamePasswordAuthenticationToken(otherRiderId.toString(), null);
        assertThrows(AccessDeniedException.class, () -> controller.current(riderId, otherAuth));
        assertThrows(
                AccessDeniedException.class,
                () ->
                        controller.update(
                                riderId,
                                new RiderLocationController.LocationRequest(
                                        37.0, -122.0, 90.0, 5.0, seenAt),
                                otherAuth));

        Authentication ownerAuth =
                new UsernamePasswordAuthenticationToken(riderId.toString(), null);
        var current = controller.current(riderId, ownerAuth);
        assertEquals(37.0, current.lat());
        assertEquals(-122.0, current.lng());
        assertTrue(current.online());

        var result =
                controller.update(
                        riderId,
                        new RiderLocationController.LocationRequest(
                                37.0, -122.0, 90.0, 5.0, seenAt),
                        ownerAuth);
        assertTrue(result.success());
    }
}
