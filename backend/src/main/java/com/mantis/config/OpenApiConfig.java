package com.mantis.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3 contract for the JSON web API. The raw document is served at
 * {@code /v3/api-docs} and Swagger UI at {@code /swagger-ui.html}. SOAP endpoints remain
 * documented separately in docs/API_COMPATIBILITY.md.
 */
@Configuration
public class OpenApiConfig {
    public static final String BEARER_SCHEME = "bearerAuth";

    @Bean
    OpenAPI mantisOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("BugTracker (MantisBT-compatible) API")
                        .version("1.0.0")
                        .description("JSON API used by the Angular UI plus the Mantis-compatible REST/SOAP layer. "
                                + "Authenticate at POST /api/auth/login and send the JWT as 'Authorization: Bearer <token>'."))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME,
                        new SecurityScheme()
                                .name(BEARER_SCHEME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME));
    }
}
