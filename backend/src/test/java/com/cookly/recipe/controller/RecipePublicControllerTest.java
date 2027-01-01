package com.cookly.recipe.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.ResourceNotFoundException;
import com.cookly.recipe.dto.CookingModeResponse;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.SmartIngredientSearchRequest;
import com.cookly.recipe.dto.SmartIngredientSearchResult;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RecipePublicControllerTest {

    @Mock
    private RecipeService recipeService;

    @Mock
    private RecipeRateLimitGuard recipeRateLimitGuard;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        RecipePublicController controller = new RecipePublicController(recipeService, recipeRateLimitGuard);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldListPublishedRecipesMappingFiltersAndRejectingDisallowedSortOrNegativeParams() throws Exception {
        RecipeSummaryResponse summary = new RecipeSummaryResponse(
                UUID.randomUUID(), "RCP-01", "Phở Bò", "pho-bo", "Đậm đà", null, null,
                RecipeDifficulty.MEDIUM, 20, 40, 60, 4, RecipeStatus.PUBLISHED,
                RecipeSourceType.MANUAL, null, 480, List.of(), Instant.now(), null, Instant.now(), Instant.now(), 0L, false
        );
        when(recipeService.searchPublishedRecipes(any(RecipeSearchCriteria.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/recipes")
                        .param("q", "pho")
                        .param("category", "mon-nuoc")
                        .param("difficulty", "MEDIUM")
                        .param("maxCookTime", "45")
                        .param("maxCalories", "600")
                        .param("minProteinG", "20.5")
                        .param("maxCarbsG", "40")
                        .param("maxFatG", "15")
                        .param("hasNutrition", "true")
                        .param("tag", "bua-sang")
                        .param("status", "DRAFT")
                        .param("page", "0")
                        .param("size", "10")
                        .param("sort", "cookTimeMinutes,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data[0].slug").value("pho-bo"))
                .andExpect(jsonPath("$.meta.totalElements").value(1));

        ArgumentCaptor<RecipeSearchCriteria> criteriaCaptor = ArgumentCaptor.forClass(RecipeSearchCriteria.class);
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(recipeService).searchPublishedRecipes(criteriaCaptor.capture(), pageableCaptor.capture());

        RecipeSearchCriteria criteria = criteriaCaptor.getValue();
        assertThat(criteria.q()).isEqualTo("pho");
        assertThat(criteria.category()).isEqualTo("mon-nuoc");
        assertThat(criteria.difficulty()).isEqualTo(RecipeDifficulty.MEDIUM);
        assertThat(criteria.maxCookTime()).isEqualTo(45);
        assertThat(criteria.maxCalories()).isEqualTo(600);
        assertThat(criteria.minProteinG()).isEqualByComparingTo("20.5");
        assertThat(criteria.maxCarbsG()).isEqualByComparingTo("40");
        assertThat(criteria.maxFatG()).isEqualByComparingTo("15");
        assertThat(criteria.hasNutrition()).isTrue();
        assertThat(criteria.tag()).isEqualTo("bua-sang");
        // Client-supplied ?status=DRAFT must never reach searchPublishedRecipes
        assertThat(criteria.status()).isNull();
        assertThat(criteria.authorId()).isNull();
        assertThat(criteria.sourceType()).isNull();
        assertThat(pageableCaptor.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.asc("cookTimeMinutes")));

        mockMvc.perform(get("/api/v1/recipes").param("sort", "deletedAt,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        var listMethod = RecipePublicController.class.getMethod(
                "listPublishedRecipes",
                String.class, String.class, RecipeDifficulty.class, Integer.class, Integer.class,
                BigDecimal.class, BigDecimal.class, BigDecimal.class, Boolean.class, String.class,
                int.class, int.class, CooklyUserPrincipal.class, HttpServletRequest.class
        );
        var paramAnns = listMethod.getParameterAnnotations();
        assertThat(java.util.Arrays.stream(paramAnns[5]).anyMatch(jakarta.validation.constraints.DecimalMin.class::isInstance)).isTrue();
        assertThat(java.util.Arrays.stream(paramAnns[6]).anyMatch(jakarta.validation.constraints.DecimalMin.class::isInstance)).isTrue();
        assertThat(java.util.Arrays.stream(paramAnns[7]).anyMatch(jakarta.validation.constraints.DecimalMin.class::isInstance)).isTrue();
    }

    @Test
    void shouldRouteDetailLookupCleanlyForGuestSlugGuestUuidAndAuthenticatedOwnerUuid() throws Exception {
        UUID recipeId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        RecipeDetailResponse detail = new RecipeDetailResponse(
                recipeId, "RCP-01", "Phở Bò", "pho-bo", null, null, null, null,
                RecipeDifficulty.EASY, 10, 20, 30, 2, RecipeStatus.PUBLISHED, RecipeSourceType.MANUAL,
                null, null, null, Instant.now(), null, Instant.now(), Instant.now(),
                0L, List.of(), List.of(), List.of(), null, List.of()
        );

        when(recipeService.getPublishedRecipeDetail("pho-bo")).thenReturn(detail);
        when(recipeService.getPublishedRecipeDetail("pho-bo", ownerId)).thenReturn(detail);
        when(recipeService.getPublishedRecipeDetail("missing-slug")).thenThrow(new ResourceNotFoundException("Recipe not found"));
        when(recipeService.getUserRecipeDetail(recipeId, ownerId)).thenReturn(detail);

        mockMvc.perform(get("/api/v1/recipes/pho-bo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.slug").value("pho-bo"));
        verify(recipeService).getPublishedRecipeDetail("pho-bo");

        mockMvc.perform(get("/api/v1/recipes/missing-slug"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        User owner = new User("owner@cookly.vn", "owner", "$2a$10$hash", "Owner");
        ReflectionTestUtils.setField(owner, "id", ownerId);
        Role userRole = new Role(RoleName.USER, "USER");
        ReflectionTestUtils.setField(userRole, "id", UUID.randomUUID());
        owner.assignRole(userRole);
        CooklyUserPrincipal principal = CooklyUserPrincipal.from(owner);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities())
        );

        mockMvc.perform(get("/api/v1/recipes/{slugOrId}", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(recipeId.toString()));
        verify(recipeService).getUserRecipeDetail(recipeId, ownerId);

        // Slug lookup even when authenticated routes to public published lookup (passing viewer ID for hydration) to prevent private slug probing
        mockMvc.perform(get("/api/v1/recipes/pho-bo"))
                .andExpect(status().isOk());
        verify(recipeService).getPublishedRecipeDetail("pho-bo");
        verify(recipeService).getPublishedRecipeDetail("pho-bo", ownerId);
    }

    @Test
    void shouldHandleCookingModeBadUuidWithout500AndGuardSmartIngredientSearch() throws Exception {
        UUID recipeId = UUID.randomUUID();
        CookingModeResponse cookingMode = new CookingModeResponse(
                recipeId, "RCP-01", "Trứng Chiên", "trung-chien", 5, 5, 10, 1, null, List.of(), List.of()
        );
        when(recipeService.getCookingMode(recipeId)).thenReturn(cookingMode);

        mockMvc.perform(get("/api/v1/recipes/not-a-uuid/cooking-mode"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        mockMvc.perform(get("/api/v1/recipes/{id}/cooking-mode", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recipeId").value(recipeId.toString()));

        SmartIngredientSearchResult match = new SmartIngredientSearchResult(
                new RecipeSummaryResponse(
                        recipeId, "RCP-01", "Trứng Chiên", "trung-chien", null, null, null,
                        RecipeDifficulty.EASY, 5, 5, 10, 1, RecipeStatus.PUBLISHED,
                        RecipeSourceType.MANUAL, null, null, List.of(), Instant.now(), null, Instant.now(), Instant.now(), 0L, false
                ),
                1, 1, 0, new BigDecimal("1.0000"), List.of("Trứng gà"), List.of(),
                List.of(new com.cookly.recipe.dto.AliasResolutionItem("Trứng ta", recipeId, "Trứng gà", "Trứng ta")),
                List.of("Nấm truffle hiếm")
        );
        when(recipeService.smartSearchPublishedRecipes(any(SmartIngredientSearchRequest.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(match), PageRequest.of(0, 20), 1));

        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ingredientNames\":[\"Trứng gà\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].matchedCount").value(1))
                .andExpect(jsonPath("$.data[0].resolvedByAliases[0].canonicalName").value("Trứng gà"))
                .andExpect(jsonPath("$.data[0].unrecognizedInputs[0]").value("Nấm truffle hiếm"))
                .andExpect(jsonPath("$.meta.totalElements").value(1));

        InOrder order = inOrder(recipeRateLimitGuard, recipeService);
        order.verify(recipeRateLimitGuard).guardSmartIngredientSearch(any(HttpServletRequest.class));
        order.verify(recipeService).smartSearchPublishedRecipes(any(SmartIngredientSearchRequest.class), eq(PageRequest.of(0, 20)));

        var smartMethod = RecipePublicController.class.getMethod(
                "smartSearchPublishedRecipes",
                SmartIngredientSearchRequest.class, int.class, int.class, CooklyUserPrincipal.class, HttpServletRequest.class
        );
        jakarta.validation.constraints.Max maxSizeAnn = java.util.Arrays.stream(smartMethod.getParameterAnnotations()[2])
                .filter(jakarta.validation.constraints.Max.class::isInstance)
                .map(jakarta.validation.constraints.Max.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(maxSizeAnn.value()).isEqualTo(50L);

        // Invalid empty smart search body rejected 400
        mockMvc.perform(post("/api/v1/recipes/search/smart-ingredients")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ingredientIds\":[],\"ingredientNames\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        verifyNoMoreInteractions(recipeRateLimitGuard, recipeService);
    }
}
