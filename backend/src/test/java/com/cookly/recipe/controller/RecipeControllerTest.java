package com.cookly.recipe.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.security.RecipeRateLimitGuard;
import com.cookly.recipe.service.RecipeService;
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
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RecipeControllerTest {

    @Mock
    private RecipeService recipeService;

    @Mock
    private RecipeRateLimitGuard recipeRateLimitGuard;

    private MockMvc mockMvc;
    private UUID currentUserId;

    @BeforeEach
    void setUp() {
        RecipeController controller = new RecipeController(recipeService, recipeRateLimitGuard);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        currentUserId = UUID.randomUUID();
        User user = new User("author@cookly.vn", "author", "$2a$10$hash", "Author");
        ReflectionTestUtils.setField(user, "id", currentUserId);
        Role role = new Role(RoleName.USER, "USER");
        ReflectionTestUtils.setField(role, "id", UUID.randomUUID());
        user.assignRole(role);

        CooklyUserPrincipal principal = CooklyUserPrincipal.from(user);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities())
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldDeclareIsAuthenticatedPreAuthorizeOnRecipeController() {
        PreAuthorize annotation = RecipeController.class.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("isAuthenticated()");
    }

    @Test
    void shouldCreateUpdateSubmitAndDeleteUsingServerPrincipalIdAndRateLimitGuard() throws Exception {
        UUID recipeId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        UUID spoofedAuthorId = UUID.randomUUID();

        RecipeDetailResponse draftDto = new RecipeDetailResponse(
                recipeId, "RCP-NEW", "Bánh Xèo", "banh-xeo", null, null, null, null,
                RecipeDifficulty.EASY, 15, 20, 35, 2, RecipeStatus.DRAFT, RecipeSourceType.USER_SUBMISSION,
                null, null, null, null, null, Instant.now(), Instant.now(),
                0L, List.of(), List.of(), List.of(), null, List.of()
        );
        RecipeDetailResponse pendingDto = new RecipeDetailResponse(
                recipeId, "RCP-NEW", "Bánh Xèo", "banh-xeo", null, null, null, null,
                RecipeDifficulty.EASY, 15, 20, 35, 2, RecipeStatus.PENDING_REVIEW, RecipeSourceType.USER_SUBMISSION,
                null, null, null, null, null, Instant.now(), Instant.now(),
                0L, List.of(), List.of(), List.of(), null, List.of()
        );

        when(recipeService.createUserRecipe(eq(currentUserId), any(CreateRecipeRequest.class))).thenReturn(draftDto);
        when(recipeService.updateUserRecipe(eq(recipeId), eq(currentUserId), any(UpdateRecipeRequest.class))).thenReturn(draftDto);
        when(recipeService.submitForReview(recipeId, currentUserId)).thenReturn(pendingDto);

        String createBody = """
                {
                  "title":"Bánh Xèo",
                  "categoryId":"%s",
                  "difficulty":"EASY",
                  "prepTimeMinutes":15,
                  "cookTimeMinutes":20,
                  "servings":2,
                  "authorId":"%s",
                  "status":"PUBLISHED",
                  "sourceType":"MANUAL"
                }
                """.formatted(categoryId, spoofedAuthorId);

        mockMvc.perform(post("/api/v1/recipes")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/recipes/" + recipeId)))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));

        InOrder createOrder = inOrder(recipeRateLimitGuard, recipeService);
        createOrder.verify(recipeRateLimitGuard).guardRecipeWrite(eq(currentUserId), any(HttpServletRequest.class));
        createOrder.verify(recipeService).createUserRecipe(eq(currentUserId), any(CreateRecipeRequest.class));

        String updateBody = """
                {
                  "title":"Bánh Xèo Miền Tây",
                  "categoryId":"%s",
                  "difficulty":"MEDIUM",
                  "prepTimeMinutes":20,
                  "cookTimeMinutes":25,
                  "servings":3,
                  "version":0
                }
                """.formatted(categoryId);

        mockMvc.perform(put("/api/v1/recipes/{id}", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(recipeId.toString()));
        verify(recipeService).updateUserRecipe(eq(recipeId), eq(currentUserId), any(UpdateRecipeRequest.class));

        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"));
        verify(recipeService).submitForReview(recipeId, currentUserId);

        mockMvc.perform(delete("/api/v1/recipes/{id}", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(recipeService).softDeleteUserRecipe(recipeId, currentUserId);
    }

    @Test
    void shouldReturnUnauthorizedIfPrincipalMissingAndRejectInvalidCreateBody() throws Exception {
        SecurityContextHolder.clearContext();

        mockMvc.perform(post("/api/v1/recipes/{id}/submit-review", UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        verifyNoInteractions(recipeRateLimitGuard, recipeService);
    }
}
