package com.cookly.interaction.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.dto.PageMeta;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.TooManyRequestsException;
import com.cookly.interaction.dto.CreateRecipeReviewRequest;
import com.cookly.interaction.dto.RecipeReviewListResponse;
import com.cookly.interaction.dto.RecipeReviewResponse;
import com.cookly.interaction.dto.RecipeReviewSummaryResponse;
import com.cookly.interaction.dto.UpdateRecipeReviewRequest;
import com.cookly.interaction.entity.ReviewModerationStatus;
import com.cookly.interaction.security.InteractionRateLimitGuard;
import com.cookly.interaction.service.ReviewService;
import com.cookly.user.dto.UserSummaryResponse;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RecipeReviewControllerUnitTest {

    @Mock
    private ReviewService reviewService;
    @Mock
    private InteractionRateLimitGuard interactionRateLimitGuard;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        RecipeReviewController controller = new RecipeReviewController(reviewService, interactionRateLimitGuard);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldAllowGuestReadAndRejectUnauthenticatedMutations() throws Exception {
        UUID recipeId = UUID.randomUUID();
        RecipeReviewSummaryResponse summary = new RecipeReviewSummaryResponse(
                recipeId,
                new BigDecimal("4.50"),
                2,
                Map.of("5", 1L, "4", 1L, "3", 0L, "2", 0L, "1", 0L)
        );
        when(reviewService.getRecipeReviews(eq(recipeId), isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new RecipeReviewListResponse(summary, null, List.of(), new PageMeta(0, 10, 0L, 0, false)));

        mockMvc.perform(get("/api/v1/recipes/{recipeId}/reviews", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.averageRating").value(4.5))
                .andExpect(jsonPath("$.data.myReview").doesNotExist());

        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 5, "comment": "Delicious"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        mockMvc.perform(put("/api/v1/recipes/{recipeId}/reviews/me", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 4, "comment": "Updated", "version": 0}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/v1/recipes/{recipeId}/reviews/me", recipeId))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(interactionRateLimitGuard);
    }

    @Test
    void shouldGuardRateLimitBeforeServiceAndReturnCreatedLocationAndValidationErrors() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID recipeId = UUID.randomUUID();
        authenticateAs(userId);

        RecipeReviewSummaryResponse summary = new RecipeReviewSummaryResponse(
                recipeId,
                new BigDecimal("5.00"),
                1,
                Map.of("5", 1L, "4", 0L, "3", 0L, "2", 0L, "1", 0L)
        );
        RecipeReviewResponse createdDto = new RecipeReviewResponse(
                UUID.randomUUID(),
                recipeId,
                new UserSummaryResponse(userId, "lan", "Lan", null, null),
                5,
                "Tuyệt vời",
                ReviewModerationStatus.VISIBLE,
                0L,
                Instant.now(),
                Instant.now(),
                summary
        );
        when(reviewService.createReview(eq(recipeId), eq(userId), any(CreateRecipeReviewRequest.class)))
                .thenReturn(createdDto);

        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 5, "comment": "Tuyệt vời"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, endsWith("/api/v1/recipes/" + recipeId + "/reviews")))
                .andExpect(jsonPath("$.data.rating").value(5))
                .andExpect(jsonPath("$.data.summary.reviewCount").value(1));

        InOrder order = inOrder(interactionRateLimitGuard, reviewService);
        order.verify(interactionRateLimitGuard).guardInteractionWrite(eq(userId), any(HttpServletRequest.class));
        order.verify(reviewService).createReview(eq(recipeId), eq(userId), any(CreateRecipeReviewRequest.class));

        // Bean validation: rating out of 1..5 -> 400 VALIDATION_ERROR
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/reviews", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 6, "comment": "Invalid"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Rate limit exceeded -> 429 + Retry-After
        doThrow(new TooManyRequestsException(45))
                .when(interactionRateLimitGuard).guardInteractionWrite(eq(userId), any(HttpServletRequest.class));

        mockMvc.perform(put("/api/v1/recipes/{recipeId}/reviews/me", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"rating": 4, "comment": "Edit", "version": 0}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "45"))
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));

        verify(reviewService, org.mockito.Mockito.never())
                .updateMyReview(any(), any(), any(UpdateRecipeReviewRequest.class));
    }

    private static void authenticateAs(UUID userId) {
        User user = new User("user@cookly.vn", "lan", "$2a$10$hash", "Lan");
        ReflectionTestUtils.setField(user, "id", userId);
        Role role = new Role(RoleName.USER, "USER");
        ReflectionTestUtils.setField(role, "id", UUID.randomUUID());
        user.assignRole(role);
        CooklyUserPrincipal principal = CooklyUserPrincipal.from(user);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities())
        );
    }
}
