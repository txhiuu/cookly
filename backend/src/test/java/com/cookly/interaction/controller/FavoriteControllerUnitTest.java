package com.cookly.interaction.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.TooManyRequestsException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.interaction.dto.FavoriteRecipeItemResponse;
import com.cookly.interaction.dto.FavoriteToggleResponse;
import com.cookly.interaction.security.InteractionRateLimitGuard;
import com.cookly.interaction.service.FavoriteService;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class FavoriteControllerUnitTest {

    @Mock
    private FavoriteService favoriteService;

    @Mock
    private InteractionRateLimitGuard interactionRateLimitGuard;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        FavoriteController controller = new FavoriteController(favoriteService, interactionRateLimitGuard);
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
    void shouldRejectUnauthenticatedFavoriteRequests() throws Exception {
        UUID recipeId = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/favorites"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        mockMvc.perform(post("/api/v1/favorites/{recipeId}", recipeId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        mockMvc.perform(delete("/api/v1/favorites/{recipeId}", recipeId))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        verifyNoInteractions(favoriteService, interactionRateLimitGuard);
    }

    @Test
    void shouldListAddAndRemoveFavoritesWithValidationAndRateLimiting() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID recipeId = UUID.randomUUID();
        setAuthenticatedPrincipal(userId);

        RecipeSummaryResponse summary = new RecipeSummaryResponse(
                recipeId, "RCP-01", "Phở Bò", "pho-bo", "Đậm đà", null, null,
                RecipeDifficulty.MEDIUM, 20, 40, 60, 4, RecipeStatus.PUBLISHED,
                RecipeSourceType.MANUAL, null, 480, List.of(), Instant.now(), null,
                Instant.now(), Instant.now(), 0L, false, 3L, new BigDecimal("0.00"), 0, Boolean.TRUE
        );
        FavoriteRecipeItemResponse item = new FavoriteRecipeItemResponse(UUID.randomUUID(), Instant.now(), true, summary);

        when(favoriteService.listFavorites(eq(userId), eq(true), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(item), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/favorites")
                        .param("page", "0")
                        .param("size", "20")
                        .param("includeUnavailable", "true")
                        .param("sort", "createdAt,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].recipeAvailable").value(true))
                .andExpect(jsonPath("$.data[0].recipe.viewerFavorited").value(true))
                .andExpect(jsonPath("$.data[0].recipe.favoriteCount").value(3));

        mockMvc.perform(get("/api/v1/favorites").param("size", "51"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        mockMvc.perform(post("/api/v1/favorites/not-a-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        when(favoriteService.addFavorite(userId, recipeId))
                .thenReturn(new FavoriteToggleResponse(recipeId, true, 4L));
        when(favoriteService.removeFavorite(userId, recipeId))
                .thenReturn(new FavoriteToggleResponse(recipeId, false, 3L));

        mockMvc.perform(post("/api/v1/favorites/{recipeId}", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(true))
                .andExpect(jsonPath("$.data.favoriteCount").value(4));

        mockMvc.perform(delete("/api/v1/favorites/{recipeId}", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.favorited").value(false))
                .andExpect(jsonPath("$.data.favoriteCount").value(3));

        InOrder order = inOrder(interactionRateLimitGuard, favoriteService);
        order.verify(interactionRateLimitGuard).guardInteractionWrite(eq(userId), any(HttpServletRequest.class));
        order.verify(favoriteService).addFavorite(userId, recipeId);
        order.verify(interactionRateLimitGuard).guardInteractionWrite(eq(userId), any(HttpServletRequest.class));
        order.verify(favoriteService).removeFavorite(userId, recipeId);

        when(favoriteService.addFavorite(userId, recipeId))
                .thenThrow(new UnprocessableEntityException("RECIPE_NOT_PUBLIC", "Not public"));
        mockMvc.perform(post("/api/v1/favorites/{recipeId}", recipeId))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errorCode").value("RECIPE_NOT_PUBLIC"));

        doThrow(new TooManyRequestsException(15))
                .when(interactionRateLimitGuard).guardInteractionWrite(eq(userId), any(HttpServletRequest.class));
        mockMvc.perform(post("/api/v1/favorites/{recipeId}", recipeId))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errorCode").value("RATE_LIMIT_EXCEEDED"));
        verify(favoriteService).listFavorites(eq(userId), eq(true), any(Pageable.class));
    }

    private void setAuthenticatedPrincipal(UUID userId) {
        User user = new User("chef@cookly.vn", "chef_minh", "$2a$10$hash", "Đầu Bếp Minh");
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
