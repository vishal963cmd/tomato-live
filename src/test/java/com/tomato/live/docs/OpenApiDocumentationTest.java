package com.tomato.live.docs;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.PathItem;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OpenApiDocumentationTest {
    @Test void groupsRoutesAndDescribesTracking() {
        var tracking = new Operation();
        var orders = new Operation();
        var paths = new Paths();
        paths.addPathItem("/api/orders/{id}/track", new PathItem().get(tracking));
        paths.addPathItem("/api/orders", new PathItem().post(orders));
        OpenApiDocumentation.groupOperations(new OpenAPI().paths(paths));
        assertEquals(java.util.List.of("Orders"), tracking.getTags());
        assertTrue(tracking.getDescription().contains("snapshot"));
        assertEquals(java.util.List.of("Orders"), orders.getTags());
    }
}
