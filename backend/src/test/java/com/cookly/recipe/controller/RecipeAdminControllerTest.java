package com.cookly.recipe.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.PreconditionFailedException;
import com.cookly.common.exception.PreconditionRequiredException;
import com.cookly.recipe.dto.CreateRecipeRequest;
import com.cookly.recipe.dto.RecipeDetailResponse;
import com.cookly.recipe.dto.RecipeSearchCriteria;
import com.cookly.recipe.dto.RecipeSummaryResponse;
import com.cookly.recipe.dto.RejectRecipeRequest;
import com.cookly.recipe.dto.UpdateRecipeRequest;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.service.RecipeEtagSupport;
import com.cookly.recipe.service.RecipeService;
import com.cookly.user.entity.Role;
import com.cookly.user.entity.RoleName;
import com.cookly.user.entity.User;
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
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class RecipeAdminControllerTest {

    @Mock
    private RecipeService recipeService;

    private MockMvc mockMvc;
    private UUID adminId;

    @BeforeEach
    void setUp() {
        RecipeAdminController controller = new RecipeAdminController(recipeService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();

        adminId = UUID.randomUUID();
        User admin = new User("admin@cookly.vn", "admin", "$2a$10$hash", "Admin");
        ReflectionTestUtils.setField(admin, "id", adminId);
        Role adminRole = new Role(RoleName.ADMIN, "ADMIN");
        ReflectionTestUtils.setField(adminRole, "id", UUID.randomUUID());
        admin.assignRole(adminRole);

        CooklyUserPrincipal principal = CooklyUserPrincipal.from(admin);
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities())
        );
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldRequireAdminRoleViaClassLevelPreAuthorize() {
        PreAuthorize annotation = RecipeAdminController.class.getAnnotation(PreAuthorize.class);
        assertThat(annotation).isNotNull();
        assertThat(annotation.value()).isEqualTo("hasRole('ADMIN')");
    }

    @Test
    void shouldDelegateAllAdminRecipeEndpointsWithPrincipalAdminId() throws Exception {
        UUID recipeId = UUID.randomUUID();
        UUID authorFilterId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();

        RecipeSummaryResponse summary = new RecipeSummaryResponse(
                recipeId, "RCP-ADM", "Cơm Tấm", "com-tam", null, null, null,
                RecipeDifficulty.MEDIUM, 15, 30, 45, 2, RecipeStatus.PENDING_REVIEW,
                RecipeSourceType.USER_SUBMISSION, null, null, List.of(), null, null, Instant.now(), Instant.now(), 0L, false
        );
        RecipeDetailResponse detail = new RecipeDetailResponse(
                recipeId, "RCP-ADM", "Cơm Tấm", "com-tam", null, null, null, null,
                RecipeDifficulty.MEDIUM, 15, 30, 45, 2, RecipeStatus.PUBLISHED,
                RecipeSourceType.MANUAL, null, Instant.now(), null, Instant.now(), null, Instant.now(), Instant.now(),
                0L, List.of(), List.of(), List.of(), null, List.of()
        );
        String expectedEtag = RecipeEtagSupport.fromDetailResponse(detail);

        when(recipeService.searchAdminRecipes(any(RecipeSearchCriteria.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(summary), PageRequest.of(0, 20), 1));
        when(recipeService.getAdminRecipeDetail(recipeId)).thenReturn(detail);
        when(recipeService.createAdminRecipe(eq(adminId), any(CreateRecipeRequest.class))).thenReturn(detail);
        when(recipeService.updateAdminRecipe(eq(recipeId), eq(adminId), any(UpdateRecipeRequest.class))).thenReturn(detail);
        when(recipeService.publishRecipe(recipeId, adminId, expectedEtag)).thenReturn(detail);
        when(recipeService.rejectRecipe(eq(recipeId), eq(adminId), eq(expectedEtag), any(RejectRecipeRequest.class))).thenReturn(detail);

        mockMvc.perform(get("/api/v1/admin/recipes")
                        .param("status", "PENDING_REVIEW")
                        .param("authorId", authorFilterId.toString())
                        .param("sourceType", "USER_SUBMISSION")
                        .param("sort", "status,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].recipeCode").value("RCP-ADM"));

        ArgumentCaptor<RecipeSearchCriteria> criteriaCaptor = ArgumentCaptor.forClass(RecipeSearchCriteria.class);
        ArgumentCaptor<Pageable> pageableCaptor = ArgumentCaptor.forClass(Pageable.class);
        verify(recipeService).searchAdminRecipes(criteriaCaptor.capture(), pageableCaptor.capture());
        assertThat(criteriaCaptor.getValue().status()).isEqualTo(RecipeStatus.PENDING_REVIEW);
        assertThat(criteriaCaptor.getValue().authorId()).isEqualTo(authorFilterId);
        assertThat(criteriaCaptor.getValue().sourceType()).isEqualTo(RecipeSourceType.USER_SUBMISSION);
        assertThat(pageableCaptor.getValue().getSort()).isEqualTo(Sort.by(Sort.Order.asc("status")));

        mockMvc.perform(get("/api/v1/admin/recipes/{id}", recipeId))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, expectedEtag))
                .andExpect(jsonPath("$.data.id").value(recipeId.toString()));

        String createBody = """
                {
                  "title":"Cơm Tấm",
                  "categoryId":"%s",
                  "difficulty":"MEDIUM",
                  "prepTimeMinutes":15,
                  "cookTimeMinutes":30,
                  "servings":2
                }
                """.formatted(categoryId);
        mockMvc.perform(post("/api/v1/admin/recipes").contentType(MediaType.APPLICATION_JSON).content(createBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", endsWith("/api/v1/admin/recipes/" + recipeId)))
                .andExpect(header().string(HttpHeaders.ETAG, expectedEtag));
        verify(recipeService).createAdminRecipe(eq(adminId), any(CreateRecipeRequest.class));

        String updateBody = """
                {
                  "title":"Cơm Tấm",
                  "categoryId":"%s",
                  "difficulty":"MEDIUM",
                  "prepTimeMinutes":15,
                  "cookTimeMinutes":30,
                  "servings":2,
                  "version":0
                }
                """.formatted(categoryId);
        mockMvc.perform(put("/api/v1/admin/recipes/{id}", recipeId).contentType(MediaType.APPLICATION_JSON).content(updateBody))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, expectedEtag));
        verify(recipeService).updateAdminRecipe(eq(recipeId), eq(adminId), any(UpdateRecipeRequest.class));

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.IF_MATCH, expectedEtag))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, expectedEtag))
                .andExpect(jsonPath("$.data.status").value("PUBLISHED"));
        verify(recipeService).publishRecipe(recipeId, adminId, expectedEtag);

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.IF_MATCH, expectedEtag)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Thiếu bước chiên sườn\",\"reviewedBy\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, expectedEtag));
        verify(recipeService).rejectRecipe(eq(recipeId), eq(adminId), eq(expectedEtag), any(RejectRecipeRequest.class));

        mockMvc.perform(delete("/api/v1/admin/recipes/{id}", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verify(recipeService).softDeleteAdminRecipe(recipeId, adminId);
    }

    @Test
    void shouldRejectBlankRejectionReasonAndDisallowedSortBeforeCallingService() throws Exception {
        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"   \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        mockMvc.perform(get("/api/v1/admin/recipes").param("sort", "deletedAt,desc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("BAD_REQUEST"));

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", UUID.randomUUID())
                        .header(HttpHeaders.IF_MATCH, "\"etag-1\"")
                        .header(HttpHeaders.IF_MATCH, "\"etag-2\""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_IF_MATCH"));

        verifyNoInteractions(recipeService);
    }

    @Test
    void shouldRender428And412ErrorResponsesForConditionalModerationExceptions() throws Exception {
        UUID recipeId = UUID.randomUUID();
        when(recipeService.publishRecipe(recipeId, adminId, null))
                .thenThrow(new PreconditionRequiredException("If-Match header with a strong ETag is required"));
        when(recipeService.publishRecipe(recipeId, adminId, "\"\""))
                .thenThrow(new PreconditionFailedException("Recipe state has changed"));
        when(recipeService.rejectRecipe(eq(recipeId), eq(adminId), eq("\"stale-etag\""), any(RejectRecipeRequest.class)))
                .thenThrow(new PreconditionFailedException("Recipe state has changed"));

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.status").value(428))
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_REQUIRED"));

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/publish", recipeId)
                        .header(HttpHeaders.IF_MATCH, "\"\""))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.status").value(412))
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_FAILED"));

        mockMvc.perform(patch("/api/v1/admin/recipes/{id}/reject", recipeId)
                        .header(HttpHeaders.IF_MATCH, "\"stale-etag\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rejectionReason\":\"Cần bổ sung chi tiết\"}"))
                .andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.status").value(412))
                .andExpect(jsonPath("$.errorCode").value("PRECONDITION_FAILED"));
    }
}
