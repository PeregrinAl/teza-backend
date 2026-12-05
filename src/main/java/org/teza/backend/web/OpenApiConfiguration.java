package org.teza.backend.web;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Set;

@Configuration
class OpenApiConfiguration {
    @Bean
    OpenAPI api() {
        return new OpenAPI().info(new Info().title("teza API").version("v1"))
                .components(new Components().addSecuritySchemes("csrfToken", new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-CSRF-TOKEN")
                        .description("After login, copy token from GET /api/v1/auth/csrf. Session cookie is also required.")));
    }

    @Bean
    OpenApiCustomizer csrfHeader() {
        var writes = Set.of(PathItem.HttpMethod.POST, PathItem.HttpMethod.PUT,
                PathItem.HttpMethod.PATCH, PathItem.HttpMethod.DELETE);
        return api -> {
            // These endpoints are implemented by Spring Security filters, not controllers.
            api.getPaths().addPathItem("/api/v1/auth/login", new PathItem().post(new Operation()
                    .operationId("login").addTagsItem("auth-controller")
                    .requestBody(new RequestBody().required(true).content(new Content().addMediaType(
                            "application/x-www-form-urlencoded", new MediaType().schema(new ObjectSchema()
                                    .addProperty("username", new StringSchema()).addProperty("password", new StringSchema())
                                    .addRequiredItem("username").addRequiredItem("password")))))
                    .responses(new ApiResponses()
                    .addApiResponse("204", new ApiResponse().description("Authenticated (Accept: application/json)"))
                    .addApiResponse("302", new ApiResponse().description("HTML client redirected to Swagger"))
                    .addApiResponse("401", new ApiResponse().description("Invalid credentials"))
                    .addApiResponse("403", new ApiResponse().description("Invalid CSRF token")))));
            api.getPaths().addPathItem("/api/v1/auth/logout", new PathItem().post(new Operation()
                    .operationId("logout").addTagsItem("auth-controller")
                    .responses(new ApiResponses().addApiResponse("204", new ApiResponse().description("Session revoked"))
                            .addApiResponse("403", new ApiResponse().description("Invalid CSRF token")))));
            api.getPaths().values().forEach(path -> path.readOperationsMap().forEach((method, operation) -> {
            if (writes.contains(method)) {
                operation.addSecurityItem(new SecurityRequirement().addList("csrfToken"));
            }
            }));
        };
    }
}
