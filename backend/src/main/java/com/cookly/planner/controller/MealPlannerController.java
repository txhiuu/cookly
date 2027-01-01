package com.cookly.planner.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.ApiResponse;
import com.cookly.common.dto.ErrorResponse;
import com.cookly.common.exception.UnauthorizedException;
import com.cookly.config.OpenApiConfig;
import com.cookly.planner.dto.MealPlannerDtos;
import com.cookly.planner.security.PlannerRateLimitGuard;
import com.cookly.planner.service.MealPlannerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Authenticated ISO Weekly Meal Planner REST API ({@code OPD-06} / {@code ADR-042}).
 */
@RestController
@RequestMapping("/api/v1/meal-plans")
@PreAuthorize("isAuthenticated()")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME_NAME)
@Tag(
        name = "Meal Planner",
        description = "Authenticated ISO weekly meal planning (Monday-Sunday, LocalDate, BREAKFAST/LUNCH/DINNER slots)"
)
public class MealPlannerController {

    private final MealPlannerService mealPlannerService;
    private final PlannerRateLimitGuard rateLimitGuard;

    public MealPlannerController(
            MealPlannerService mealPlannerService,
            PlannerRateLimitGuard rateLimitGuard
    ) {
        this.mealPlannerService = mealPlannerService;
        this.rateLimitGuard = rateLimitGuard;
    }

    @GetMapping
    @Operation(summary = "List authenticated user's meal plans")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Meal plans retrieved"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Account locked or disabled", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<List<MealPlannerDtos.MealPlanSummaryResponse>>> listMealPlans(
            @AuthenticationPrincipal CooklyUserPrincipal principal
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok(ApiResponse.ok("Meal plans retrieved successfully", mealPlannerService.listMealPlans(userId)));
    }

    @GetMapping("/current")
    @Operation(
            summary = "Get or initialize default meal plan for ISO week / date window",
            description = "Defaults to the current Monday-Sunday ISO week using calendar LocalDate (YYYY-MM-DD, <= 31 days)."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Current meal plan and entries returned"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid date range or > 31 days", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<MealPlannerDtos.MealPlanCurrentResponse>> getCurrentMealPlan(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @Parameter(description = "Start calendar date (YYYY-MM-DD)", example = "2026-12-28")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @Parameter(description = "End calendar date (YYYY-MM-DD)", example = "2027-01-03")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "Current meal plan retrieved successfully",
                mealPlannerService.getCurrentMealPlan(userId, fromDate, toDate)
        ));
    }

    @PostMapping
    @Operation(summary = "Create a new meal plan owned by caller")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Meal plan created"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid title or date range", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<MealPlannerDtos.MealPlanSummaryResponse>> createMealPlan(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @RequestBody MealPlannerDtos.CreateMealPlanRequest request
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Meal plan created successfully", mealPlannerService.createMealPlan(userId, request)));
    }

    @GetMapping("/{planId}/entries")
    @Operation(summary = "List meal plan entries across date range (max 31 days)")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Entries retrieved with availability flags"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "INVALID_DATE_RANGE or MEAL_PLAN_TOO_LONG", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "IDOR ownership rejection", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "MEAL_PLAN_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<MealPlannerDtos.MealPlanEntriesResponse>> getEntries(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID planId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate toDate
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "Meal plan entries retrieved successfully",
                mealPlannerService.getEntriesInRange(userId, planId, fromDate, toDate)
        ));
    }

    @PutMapping("/{planId}/slots")
    @Operation(
            summary = "Assign or replace a published recipe in a (planDate, mealSlot)",
            description = "Enforces PUBLISHED && deletedAt == null recipes (422 RECIPE_NOT_PUBLIC) and unique slot occupancy (409 MEAL_SLOT_ALREADY_OCCUPIED unless replaceIfOccupied=true)."
    )
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Occupied slot replaced"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Recipe assigned to empty slot"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation or INVALID_MEAL_SLOT error", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "IDOR ownership rejection or forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "MEAL_PLAN_NOT_FOUND or RECIPE_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "MEAL_SLOT_ALREADY_OCCUPIED", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "RECIPE_NOT_PUBLIC", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "429", description = "Rate limit exceeded; check Retry-After header (RATE_LIMIT_EXCEEDED)", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<MealPlannerDtos.MealPlanEntryResponse>> upsertSlot(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID planId,
            @RequestBody MealPlannerDtos.UpsertMealSlotRequest request,
            HttpServletRequest httpServletRequest
    ) {
        UUID userId = requirePrincipalId(principal);
        rateLimitGuard.guardPlannerWrite(userId, httpServletRequest);
        MealPlannerDtos.MealSlotMutationResult result = mealPlannerService.upsertSlot(userId, planId, request);
        if (result.created()) {
            return ResponseEntity.status(HttpStatus.CREATED)
                    .body(ApiResponse.ok("Meal slot assigned successfully", result.entry()));
        }
        return ResponseEntity.ok(ApiResponse.ok("Meal slot replaced successfully", result.entry()));
    }

    @PatchMapping("/{planId}/entries/{entryId}")
    @Operation(summary = "Update servings, notes, slot, or published recipe on an existing meal entry")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Entry updated"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Not found", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "MEAL_SLOT_ALREADY_OCCUPIED", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "RECIPE_NOT_PUBLIC", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<MealPlannerDtos.MealPlanEntryResponse>> updateEntry(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID planId,
            @PathVariable UUID entryId,
            @RequestBody MealPlannerDtos.UpdateMealPlanEntryRequest request
    ) {
        UUID userId = requirePrincipalId(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "Meal plan entry updated successfully",
                mealPlannerService.updateEntry(userId, planId, entryId, request)
        ));
    }

    @DeleteMapping("/{planId}/entries/{entryId}")
    @Operation(summary = "Remove a recipe entry from a meal slot")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Entry removed"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "MEAL_PLAN_NOT_FOUND or MEAL_PLAN_ENTRY_NOT_FOUND", content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    public ResponseEntity<ApiResponse<Void>> deleteEntry(
            @AuthenticationPrincipal CooklyUserPrincipal principal,
            @PathVariable UUID planId,
            @PathVariable UUID entryId
    ) {
        UUID userId = requirePrincipalId(principal);
        mealPlannerService.deleteEntry(userId, planId, entryId);
        return ResponseEntity.ok(ApiResponse.ok("Meal plan entry removed successfully"));
    }

    private static UUID requirePrincipalId(CooklyUserPrincipal principal) {
        if (principal == null || principal.getId() == null) {
            throw new UnauthorizedException("Authentication is required");
        }
        return principal.getId();
    }
}
