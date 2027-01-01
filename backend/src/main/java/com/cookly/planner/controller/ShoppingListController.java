package com.cookly.planner.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.common.util.PaginationUtils;
import com.cookly.config.OpenApiConfig;
import com.cookly.planner.dto.ShoppingListDtos;
import com.cookly.planner.security.PlannerRateLimitGuard;
import com.cookly.planner.service.ShoppingListService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Authenticated Shopping List REST API separating Request Idempotency ({@code generate-from-meal-plan})
 * from Explicit Regeneration ({@code regenerate}) while preserving manual items and purchased history.
 */
@RestController
@RequestMapping("/api/v1/shopping-lists")
@Validated
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Shopping Lists",
        description = "Authenticated shopping lists with unit-safe aggregation, idempotent generation, regeneration, and manual items"
)
public class ShoppingListController {

    private static final int MAX_LIST_PAGE_SIZE = 50;
    private static final Sort DEFAULT_SORT = Sort.by(
            Sort.Order.desc("createdAt"),
            Sort.Order.desc("id")
    );
    private static final Set<String> ALLOWED_SORT_FIELDS = Set.of("createdAt", "updatedAt", "name", "id");

    private final ShoppingListService shoppingListService;
    private final PlannerRateLimitGuard rateLimitGuard;

    public ShoppingListController(
            ShoppingListService shoppingListService,
            PlannerRateLimitGuard rateLimitGuard
    ) {
        this.shoppingListService = shoppingListService;
        this.rateLimitGuard = rateLimitGuard;
    }

    @GetMapping
    @Operation(summary = "List authenticated user's active shopping lists")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Shopping lists retrieved"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid pagination or sort", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<ShoppingListDtos.ShoppingListSummaryResponse>>> listShoppingLists(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @Parameter(description = "Zero-based page index (>= 0)", example = "0")
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "Page index must be greater than or equal to 0")
            int page,
            @Parameter(description = "Page size (1..50)", example = "20")
            @RequestParam(defaultValue = "" + PaginationUtils.DEFAULT_PAGE_SIZE)
            @Min(value = 1, message = "Page size must be at least 1")
            @Max(value = MAX_LIST_PAGE_SIZE, message = "Page size must not exceed " + MAX_LIST_PAGE_SIZE)
            int size,
            @Parameter(description = "Sort field and direction", example = "createdAt,desc")
            @RequestParam(required = false) String sort,
            HttpServletRequest httpServletRequest
    ) {
        UUID userId = requirePrincipalId(principal);
        Sort resolvedSort = PaginationUtils.parseSort(
                httpServletRequest.getParameterValues("sort"),
                DEFAULT_SORT,
                ALLOWED_SORT_FIELDS,
                "shoppingList"
        );
        Page<ShoppingListDtos.ShoppingListSummaryResponse> resultPage = shoppingListService.listShoppingLists(
                userId,
                PageRequest.of(page, size, resolvedSort)
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Shopping lists retrieved successfully",
                resultPage.getContent(),
                PageMeta.from(resultPage)
        ));
    }

    @GetMapping("/{listId}")
    @Operation(summary = "Get shopping list detail grouped by ingredientGroup with items and skipped entries")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Shopping list detail retrieved"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "IDOR ownership rejection", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "SHOPPING_LIST_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ShoppingListDtos.ShoppingListDetailResponse>> getShoppingList(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID listId
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "Shopping list retrieved successfully",
                shoppingListService.getShoppingList(userId, listId)
        ));
    }

    @PostMapping
    @Operation(summary = "Create a manual shopping list")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Shopping list created"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header (RATE_LIMIT_EXCEEDED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ShoppingListDtos.ShoppingListDetailResponse>> createShoppingList(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @RequestBody ShoppingListDtos.CreateShoppingListRequest request,
            HttpServletRequest httpServletRequest
    ) {
        UUID userId = requirePrincipalId(principal);
        rateLimitGuard.guardPlannerWrite(userId, httpServletRequest);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(
                        "Shopping list created successfully",
                        shoppingListService.createManualShoppingList(userId, request)
                ));
    }

    @PostMapping("/generate-from-meal-plan")
    @Operation(
            summary = "Generate a shopping list from a meal plan date range with request-level idempotency",
            description = "Returns 201 when newly created, 200 when replayed with matching idempotencyKey + SHA-256 payload hash, and 409 IDEMPOTENCY_KEY_PAYLOAD_MISMATCH when reusing the same key with a different payload."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Idempotent replay returned existing list"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Shopping list generated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "INVALID_DATE_RANGE / MEAL_PLAN_TOO_LONG / validation error", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "MEAL_PLAN_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "IDEMPOTENCY_KEY_PAYLOAD_MISMATCH", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "EMPTY_MEAL_PLAN_RANGE", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header (RATE_LIMIT_EXCEEDED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ShoppingListDtos.ShoppingListDetailResponse>> generateFromMealPlan(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @RequestBody ShoppingListDtos.GenerateShoppingListFromMealPlanRequest request,
            HttpServletRequest httpServletRequest
    ) {
        UUID userId = requirePrincipalId(principal);
        rateLimitGuard.guardPlannerWrite(userId, httpServletRequest);
        ShoppingListDtos.GenerateShoppingListResult result = shoppingListService.generateFromMealPlan(userId, request);
        if (result.replayed()) {
            return ResponseEntity.ok(ApiResponse.ok("Idempotent shopping list replay retrieved", result.shoppingList()));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Shopping list generated from meal plan", result.shoppingList()));
    }

    @PostMapping("/{listId}/regenerate")
    @Operation(
            summary = "Explicitly reconcile a meal-plan-linked shopping list with current meal plan entries",
            description = "Preserves MANUAL items 100%, preserves isChecked on matching GENERATED items, removes unchecked orphaned GENERATED items, and transitions checked orphaned GENERATED items to STALE_FROM_PLAN."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Shopping list regenerated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "INVALID_DATE_RANGE / MEAL_PLAN_TOO_LONG", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "SHOPPING_LIST_NOT_FOUND or MEAL_PLAN_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "MEAL_PLAN_LINK_REQUIRED", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header (RATE_LIMIT_EXCEEDED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ShoppingListDtos.ShoppingListDetailResponse>> regenerateShoppingList(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID listId,
            @RequestBody(required = false) ShoppingListDtos.RegenerateShoppingListRequest request,
            HttpServletRequest httpServletRequest
    ) {
        UUID userId = requirePrincipalId(principal);
        rateLimitGuard.guardPlannerWrite(userId, httpServletRequest);
        return ResponseEntity.ok(ApiResponse.ok(
                "Shopping list regenerated from meal plan",
                shoppingListService.regenerateShoppingList(userId, listId, request)
        ));
    }

    @PostMapping("/{listId}/items")
    @Operation(summary = "Add a MANUAL shopping item to an owned list")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Manual item added"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "SHOPPING_LIST_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ShoppingListDtos.ShoppingListItemResponse>> addManualItem(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID listId,
            @RequestBody ShoppingListDtos.CreateManualShoppingListItemRequest request
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(
                        "Shopping list item added successfully",
                        shoppingListService.addManualItem(userId, listId, request)
                ));
    }

    @PatchMapping("/{listId}/items/{itemId}")
    @Operation(summary = "Toggle isChecked or edit a MANUAL shopping item")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Item updated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<ShoppingListDtos.ShoppingListItemResponse>> updateItem(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID listId,
            @PathVariable UUID itemId,
            @RequestBody ShoppingListDtos.UpdateShoppingListItemRequest request
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "Shopping list item updated successfully",
                shoppingListService.updateItem(userId, listId, itemId, request)
        ));
    }

    @DeleteMapping("/{listId}/items/{itemId}")
    @Operation(summary = "Delete a shopping item (including MANUAL or STALE_FROM_PLAN items)")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Item deleted"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<Void>> deleteItem(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID listId,
            @PathVariable UUID itemId
    ) {
        UUID userId = requirePrincipalId(principal);
        shoppingListService.deleteItem(userId, listId, itemId);
        return ResponseEntity.ok(ApiResponse.ok("Shopping list item deleted successfully"));
    }

    @DeleteMapping("/{listId}")
    @Operation(summary = "Soft-delete an owned shopping list")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Shopping list soft-deleted"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "SHOPPING_LIST_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<Void>> deleteShoppingList(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID listId
    ) {
        UUID userId = requirePrincipalId(principal);
        shoppingListService.deleteShoppingList(userId, listId);
        return ResponseEntity.ok(ApiResponse.ok("Shopping list deleted successfully"));
    }

    private static UUID requirePrincipalId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }
}
