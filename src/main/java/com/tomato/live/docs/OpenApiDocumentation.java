package com.tomato.live.docs;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiDocumentation {
    @Bean
    OpenAPI tomatoOpenApi() {
        return new OpenAPI()
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        "bearerAuth",
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"))
                .info(new Info().title("Tomato Live API").version("1.0")
                        .description("Order management, restaurant preparation, rider dispatch, tracking and support."))
                .tags(List.of(
                        new Tag().name("Accounts"), new Tag().name("Orders"),
                        new Tag().name("Restaurants"), new Tag().name("Riders"),
                        new Tag().name("Payments"), new Tag().name("Support"),
                        new Tag().name("Evaluation")));
    }

    @Bean
    OpenApiCustomizer tomatoOperationGroups() {
        return OpenApiDocumentation::groupOperations;
    }

    static void groupOperations(OpenAPI api) {
        if (api.getPaths() == null) return;
        api.getPaths().forEach((path, item) -> {
            String tag = group(path);
            if (tag == null) return;
            item.readOperations().forEach(operation -> describe(operation, tag, path));
        });
    }

    private static void describe(Operation operation, String tag, String path) {
        operation.setTags(List.of(tag));
        if (path.equals("/api/orders/{id}/track")) {
            operation.setDescription("Opens an event stream with a snapshot followed by order, location and ETA updates. "
                    + "Reconnect to receive a fresh snapshot. ETA may be unavailable when coordinates are missing.");
        } else if (path.equals("/api/riders/{id}/offers")) {
            operation.setDescription("Lists the rider's unexpired offers. Each entry contains offer_id and order_id.");
        } else if (path.equals("/api/eval/actors")) {
            operation.setDescription("Creates evaluation actors when the evaluation endpoint is enabled.");
        }
    }

    private static String group(String path) {
        if (path.startsWith("/api/auth/")) return "Accounts";
        if (path.startsWith("/api/orders")) return "Orders";
        if (path.startsWith("/api/restaurants/")) return "Restaurants";
        if (path.startsWith("/api/riders/")) return "Riders";
        if (path.startsWith("/api/payments/")) return "Payments";
        if (path.startsWith("/api/support/")) return "Support";
        if (path.startsWith("/api/eval/")) return "Evaluation";
        return null;
    }
}
