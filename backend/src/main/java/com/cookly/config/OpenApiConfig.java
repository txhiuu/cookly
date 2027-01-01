package com.cookly.config;

import com.cookly.common.dto.ErrorResponse;
import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.core.converter.ResolvedSchema;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * OpenAPI 3 / Swagger UI configuration defining the {@code bearerAuth} HTTP Bearer JWT scheme
 * and enforcing per-operation security requirements matching {@link SecurityConfig} without
 * attaching global Bearer requirements to public or cookie-only endpoints.
 */
@Configuration
public class OpenApiConfig {

    public static final String BEARER_AUTH_SCHEME_NAME = "bearerAuth";

    private static final String ADMIN_PATH_PREFIX = "/api/v1/admin";
    private static final String ACTUATOR_PREFIX = "/actuator";

    private static final String COOKIE_CSRF_NOTE =
            "Web Cookie Security Note: Web clients using HttpOnly cookies must bootstrap via GET /api/v1/auth/csrf "
                    + "(or preserve an active AUTH_SESSION cookie), send matching X-CSRF-TOKEN (Signed Double-Submit HMAC-SHA256) "
                    + "and an allowlisted Origin/Referer. Swagger UI Bearer Authorize attaches Authorization: Bearer only and does not cover Web Cookie + CSRF flows.";

    private static final String ADMIN_ROLE_NOTE =
            "Authorization Requirement: Requires authenticated JWT with authority ROLE_ADMIN (HTTP 403 FORBIDDEN otherwise).";

    private static final Set<String> PUBLIC_STATELESS_OPERATIONS = Set.of(
            "GET /api/v1/health",
            "GET /api/v1/categories",
            "GET /api/v1/categories/{slug}",
            "GET /api/v1/ingredients",
            "GET /api/v1/recipes",
            "GET /api/v1/recipes/{slugOrId}",
            "GET /api/v1/recipes/{id}/cooking-mode",
            "GET /api/v1/recipes/{recipeId}/reviews",
            "GET /api/v1/recipes/{recipeId}/comments",
            "GET /api/v1/community/posts",
            "GET /api/v1/community/posts/{postId}",
            "GET /api/v1/community/posts/{postId}/comments",
            "POST /api/v1/recipes/search/smart-ingredients",
            "POST /api/v1/auth/email/verify",
            "POST /api/v1/auth/email/resend",
            "POST /api/v1/auth/password/forgot",
            "POST /api/v1/auth/password/reset"
    );

    private static final Set<String> PUBLIC_COOKIE_OR_BODY_OPERATIONS = Set.of(
            "GET /api/v1/auth/csrf",
            "POST /api/v1/auth/register",
            "POST /api/v1/auth/login",
            "POST /api/v1/auth/refresh",
            "POST /api/v1/auth/oauth/google"
    );

    private static final Set<String> BEARER_AND_OPTIONAL_COOKIE_OPERATIONS = Set.of(
            "POST /api/v1/auth/logout",
            "POST /api/v1/auth/logout-all",
            "POST /api/v1/auth/password/change"
    );

    private static final Set<String> RATE_LIMITED_OPERATIONS = Set.of(
            "POST /api/v1/auth/register",
            "POST /api/v1/auth/login",
            "POST /api/v1/auth/refresh",
            "POST /api/v1/auth/email/verify",
            "POST /api/v1/auth/email/resend",
            "POST /api/v1/auth/password/forgot",
            "POST /api/v1/auth/password/reset",
            "POST /api/v1/auth/password/change",
            "POST /api/v1/auth/oauth/google",
            "POST /api/v1/auth/logout",
            "POST /api/v1/auth/logout-all",
            "POST /api/v1/recipes/search/smart-ingredients",
            "POST /api/v1/recipes",
            "PUT /api/v1/recipes/{id}",
            "POST /api/v1/recipes/{id}/submit-review",
            "DELETE /api/v1/recipes/{id}",
            "POST /api/v1/recipes/{recipeId}/reviews",
            "PUT /api/v1/recipes/{recipeId}/reviews/me",
            "DELETE /api/v1/recipes/{recipeId}/reviews/me",
            "POST /api/v1/recipes/{recipeId}/comments",
            "PUT /api/v1/comments/{commentId}",
            "DELETE /api/v1/comments/{commentId}",
            "POST /api/v1/community/posts",
            "PUT /api/v1/community/posts/{postId}",
            "DELETE /api/v1/community/posts/{postId}",
            "POST /api/v1/community/posts/{postId}/comments",
            "PUT /api/v1/community/comments/{commentId}",
            "DELETE /api/v1/community/comments/{commentId}",
            "POST /api/v1/reports",
            "POST /api/v1/media/images",
            "POST /api/v1/admin/imports/preview",
            "POST /api/v1/admin/imports/{batchId}/confirm",
            "PUT /api/v1/meal-plans/{planId}/slots",
            "POST /api/v1/shopping-lists",
            "POST /api/v1/shopping-lists/generate-from-meal-plan",
            "POST /api/v1/shopping-lists/{listId}/regenerate"
    );

    @Bean
    public OpenAPI cooklyOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Cookly REST API")
                        .version("v1")
                        .description("""
                                Cookly – Smart Recipe & Cooking Platform (Mỗi ngày một món ngon).

                                Authentication & Authorization Tiers:
                                - Public (GUEST): `/api/v1/health`, `/api/v1/auth/csrf`, public discovery GET endpoints (`/api/v1/categories`, `/api/v1/categories/{slug}`, `/api/v1/ingredients`, `/api/v1/recipes`, `/api/v1/recipes/{slugOrId}`, `/api/v1/recipes/{id}/cooking-mode`, `/api/v1/recipes/{recipeId}/reviews`, `/api/v1/recipes/{recipeId}/comments`, `/api/v1/community/posts/**`), public `POST /api/v1/recipes/search/smart-ingredients`, and public auth flows (`/register`, `/login`, `/refresh`, `/email/*`, `/password/forgot`, `/password/reset`, `/oauth/google`) do NOT require a Bearer token.
                                - Authenticated (USER / ADMIN): Protected endpoints (such as `/api/v1/auth/me`, `/logout`, `/logout-all`, `/password/change`, `/api/v1/media/**`, and authenticated resource APIs) require `Authorization: Bearer <JWT>` (`bearerAuth`), verified against live PostgreSQL user status (`ACTIVE` & non-deleted) and authorities.
                                - Admin (ADMIN): Endpoints under `/api/v1/admin/**` require `bearerAuth` AND `ROLE_ADMIN`.
                                - Web Cookie + Signed Double-Submit CSRF Boundary: Web cookie flows require `HttpOnly` Host-only cookies (`__Host-cookly_sid`, `__Host-cookly_csrf_token` in production; `cookly_sid`, `cookly_csrf_token` in local HTTP dev), `cookly_refresh_token`, header `X-CSRF-TOKEN`, and an allowlisted `Origin`/`Referer`. Swagger UI `Authorize` applies `bearerAuth` only and does NOT replace Web Cookie + CSRF security.
                                """))
                .components(new Components()
                        .addSecuritySchemes(
                                BEARER_AUTH_SCHEME_NAME,
                                new SecurityScheme()
                                        .name(BEARER_AUTH_SCHEME_NAME)
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description("JWT Access Token via HTTP `Authorization: Bearer <token>` header. Swagger UI Authorize only injects the Bearer header and does not manage Web HttpOnly Cookies or X-CSRF-TOKEN.")
                        ));
    }

    /**
     * Marks operations that declare an explicit empty {@code @SecurityRequirements} or
     * {@code @PreAuthorize("hasRole('ADMIN')")} so the OpenAPI pass preserves exact intent.
     */
    @Bean
    public OperationCustomizer cooklyAnnotationSecurityOperationCustomizer() {
        return (operation, handlerMethod) -> {
            SecurityRequirements methodSecurity = AnnotatedElementUtils.findMergedAnnotation(
                    handlerMethod.getMethod(), SecurityRequirements.class);
            SecurityRequirements typeSecurity = AnnotatedElementUtils.findMergedAnnotation(
                    handlerMethod.getBeanType(), SecurityRequirements.class);
            boolean explicitlyEmptySecurity =
                    (methodSecurity != null && methodSecurity.value().length == 0)
                            || (typeSecurity != null && typeSecurity.value().length == 0);
            if (explicitlyEmptySecurity) {
                operation.setSecurity(List.of());
            }

            PreAuthorize preAuthorize = AnnotatedElementUtils.findMergedAnnotation(
                    handlerMethod.getMethod(), PreAuthorize.class);
            if (preAuthorize == null) {
                preAuthorize = AnnotatedElementUtils.findMergedAnnotation(
                        handlerMethod.getBeanType(), PreAuthorize.class);
            }
            if (preAuthorize != null && preAuthorize.value().contains("ADMIN")) {
                appendDescriptionNote(operation, ADMIN_ROLE_NOTE);
                ensureForbiddenErrorResponse(operation);
            }
            return operation;
        };
    }

    /**
     * Aligns every documented OpenAPI operation with {@link SecurityConfig} URL authorization rules.
     */
    @Bean
    public OpenApiCustomizer cooklySecurityOpenApiCustomizer() {
        return openApi -> {
            // Never apply a global Bearer requirement across all endpoints.
            openApi.setSecurity(null);
            if (openApi.getPaths() == null) {
                return;
            }
            ensureErrorResponseSchemaIfNeeded(openApi);
            openApi.getPaths().forEach((path, pathItem) -> {
                if (pathItem == null) {
                    return;
                }
                for (Map.Entry<PathItem.HttpMethod, Operation> entry : pathItem.readOperationsMap().entrySet()) {
                    customizeOperationSecurity(entry.getKey(), path, entry.getValue());
                }
            });
        };
    }

    private static void ensureErrorResponseSchemaIfNeeded(OpenAPI openApi) {
        Components components = openApi.getComponents();
        if (components == null) {
            components = new Components();
            openApi.setComponents(components);
        }
        if (components.getSchemas() != null && components.getSchemas().containsKey("ErrorResponse")) {
            return;
        }
        ResolvedSchema resolved = ModelConverters.getInstance().readAllAsResolvedSchema(ErrorResponse.class);
        if (resolved.schema != null) {
            components.addSchemas("ErrorResponse", resolved.schema);
        }
        if (resolved.referencedSchemas != null) {
            Components targetComponents = components;
            resolved.referencedSchemas.forEach((name, schema) -> {
                if (targetComponents.getSchemas() == null || !targetComponents.getSchemas().containsKey(name)) {
                    targetComponents.addSchemas(name, schema);
                }
            });
        }
    }

    private static void customizeOperationSecurity(
            PathItem.HttpMethod method,
            String path,
            Operation operation
    ) {
        if (operation == null) {
            return;
        }
        String key = method.name() + " " + path;

        if (RATE_LIMITED_OPERATIONS.contains(key)) {
            ensureTooManyRequestsErrorResponse(operation);
        }

        if (PUBLIC_STATELESS_OPERATIONS.contains(key) || path.startsWith("/actuator/health")) {
            operation.setSecurity(null);
            return;
        }

        if (PUBLIC_COOKIE_OR_BODY_OPERATIONS.contains(key)) {
            operation.setSecurity(null);
            appendDescriptionNote(operation, COOKIE_CSRF_NOTE);
            return;
        }

        // Respect explicitly public endpoints annotated with empty @SecurityRequirements({})
        if (operation.getSecurity() != null && operation.getSecurity().isEmpty()) {
            operation.setSecurity(null);
            return;
        }

        operation.setSecurity(List.of(new SecurityRequirement().addList(BEARER_AUTH_SCHEME_NAME)));
        ensureUnauthorizedErrorResponse(operation);

        if (BEARER_AND_OPTIONAL_COOKIE_OPERATIONS.contains(key)) {
            appendDescriptionNote(operation, COOKIE_CSRF_NOTE);
            ensureForbiddenErrorResponse(operation);
        }

        if (path.startsWith(ADMIN_PATH_PREFIX) || path.startsWith(ACTUATOR_PREFIX)) {
            appendDescriptionNote(operation, ADMIN_ROLE_NOTE);
            ensureForbiddenErrorResponse(operation);
        }
    }

    private static void appendDescriptionNote(Operation operation, String note) {
        String existing = operation.getDescription();
        if (existing == null || existing.isBlank()) {
            operation.setDescription(note);
        } else if (!existing.contains(note)) {
            operation.setDescription(existing + "\n\n" + note);
        }
    }

    private static void ensureUnauthorizedErrorResponse(Operation operation) {
        ensureErrorResponse(
                operation,
                "401",
                "Missing, invalid, or expired Bearer JWT access token (UNAUTHORIZED / INVALID_ACCESS_TOKEN)"
        );
    }

    private static void ensureForbiddenErrorResponse(Operation operation) {
        ensureErrorResponse(
                operation,
                "403",
                "Insufficient role/authority, locked/disabled account, or failed CSRF/Origin validation (FORBIDDEN / ACCOUNT_LOCKED / ACCOUNT_DISABLED / CSRF_TOKEN_INVALID / ORIGIN_NOT_ALLOWED)"
        );
    }

    private static void ensureTooManyRequestsErrorResponse(Operation operation) {
        ensureErrorResponse(
                operation,
                "429",
                "Rate limit exceeded; check Retry-After header in seconds (RATE_LIMIT_EXCEEDED)"
        );
    }

    private static void ensureErrorResponse(Operation operation, String statusCode, String description) {
        ApiResponses responses = operation.getResponses();
        if (responses == null) {
            responses = new ApiResponses();
            operation.setResponses(responses);
        }
        if (!responses.containsKey(statusCode)) {
            responses.addApiResponse(statusCode, new ApiResponse()
                    .description(description)
                    .content(new Content().addMediaType(
                            org.springframework.http.MediaType.APPLICATION_JSON_VALUE,
                            new io.swagger.v3.oas.models.media.MediaType().schema(
                                    new Schema<>().$ref("#/components/schemas/ErrorResponse")
                            )
                    )));
        }
    }
}
