package com.cookly.recipe.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.recipe.dto.ModerationLogResponse;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.ModerationAction;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.service.RecipeService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RecipeAdminModerationExtensionsControllerTest {

    @Mock
    private RecipeService recipeService;

    private MockMvc mockMvc;
    private UUID adminId;
    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @BeforeEach
    void setUp() {
        RecipeAdminController controller = new RecipeAdminController(recipeService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        adminId = UUID.randomUUID();
        CooklyUserPrincipal principal = mock(CooklyUserPrincipal.class);
        lenient().when(principal.getId()).thenReturn(adminId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))
                )
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldDelegateIncludeDeletedArchiveUnarchiveRestoreAndModerationLogsEndpoints() throws Exception {
        UUID recipeId = UUID.randomUUID();
        RecipeSummaryResponse deletedSummary = new RecipeSummaryResponse(
                recipeId, "RCP-DEL", "Bún Bò", "bun-bo", null, null, null,
                RecipeDifficulty.MEDIUM, 15, 30, 45, 2, RecipeStatus.DRAFT,
                RecipeSourceType.MANUAL, null, null, List.of(), null, null,
                Instant.now(), Instant.now(), 2L, true
        );
        RecipeDetailResponse archivedDetail = new RecipeDetailResponse(
                recipeId, "RCP-DEL", "Bún Bò", "bun-bo", null, null, null, null,
                RecipeDifficulty.MEDIUM, 15, 30, 45, 2, RecipeStatus.ARCHIVED,
                RecipeSourceType.MANUAL, null, Instant.now(), null, null, Instant.now(),
                Instant.now(), Instant.now(), 3L, List.of(), List.of(), List.of(), null, List.of()
        );
        ModerationLogResponse logEntry = new ModerationLogResponse(
                UUID.randomUUID(), recipeId, null, ModerationAction.ARCHIVE,
                RecipeStatus.PUBLISHED, RecipeStatus.ARCHIVED, null, Instant.now()
        );

        when(recipeService.searchAdminRecipes(any(RecipeSearchCriteria.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(deletedSummary), PageRequest.of(0, 20), 1));
        when(recipeService.archiveRecipe(recipeId, adminId)).thenReturn(archivedDetail);
        when(recipeService.unarchiveRecipe(recipeId, adminId)).thenReturn(archivedDetail);
        when(recipeService.restoreRecipe(recipeId, adminId)).thenReturn(archivedDetail);
        when(recipeService.getModerationLogs(recipeId, PageRequest.of(0, 10)))
                .thenReturn(new PageImpl<>(List.of(logEntry), PageRequest.of(0, 10), 1));

        mockMvc.perform(get("/api/v1/admin/recipes").param("includeDeleted", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].deleted").value(true));

        ArgumentCaptor<RecipeSearchCriteria> criteriaCaptor = ArgumentCaptor.forClass(RecipeSearchCriteria.class);
        verify(recipeService).searchAdminRecipes(criteriaCaptor.capture(), any(Pageable.class));
        assertThat(criteriaCaptor.getValue().includeDeleted()).isTrue();

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/archive", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ARCHIVED"))
                .andExpect(jsonPath("$.data.version").value(3));
        verify(recipeService).archiveRecipe(recipeId, adminId);

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/unarchive", recipeId))
                .andExpect(status().isOk());
        verify(recipeService).unarchiveRecipe(recipeId, adminId);

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/restore", recipeId))
                .andExpect(status().isOk());
        verify(recipeService).restoreRecipe(recipeId, adminId);

        mockMvc.perform(get("/api/v1/admin/recipes/{id}/moderation-logs", recipeId)
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].action").value("ARCHIVE"))
                .andExpect(jsonPath("$.meta.totalElements").value(1));
        verify(recipeService).getModerationLogs(recipeId, PageRequest.of(0, 10));
    }

    @Test
    void shouldValidateRequiredNonNegativeVersionOnUpdateRecipeRequest() {
        UUID categoryId = UUID.randomUUID();
        UpdateRecipeRequest missingVersion = new UpdateRecipeRequest(
                "Phở Bò", null, null, null, categoryId, RecipeDifficulty.EASY,
                10, 20, 2, null, null, null, null, null, null
        );
        Set<ConstraintViolation<UpdateRecipeRequest>> missingViolations = validator.validate(missingVersion);
        assertThat(missingViolations).anyMatch(v -> v.getPropertyPath().toString().equals("version"));

        UpdateRecipeRequest negativeVersion = new UpdateRecipeRequest(
                "Phở Bò", null, null, null, categoryId, RecipeDifficulty.EASY,
                10, 20, 2, null, null, null, null, null, -1L
        );
        Set<ConstraintViolation<UpdateRecipeRequest>> negViolations = validator.validate(negativeVersion);
        assertThat(negViolations).anyMatch(v -> v.getPropertyPath().toString().equals("version"));

        UpdateRecipeRequest zeroVersion = new UpdateRecipeRequest(
                "Phở Bò", null, null, null, categoryId, RecipeDifficulty.EASY,
                10, 20, 2, null, null, null, null, null, 0L
        );
        assertThat(validator.validate(zeroVersion)).isEmpty();
    }
}
