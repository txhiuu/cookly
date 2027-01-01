package com.cookly.interaction.controller;

import com.cookly.auth.security.CooklyUserPrincipal;
import com.cookly.common.exception.GlobalExceptionHandler;
import com.cookly.common.exception.TooManyRequestsException;
import com.cookly.interaction.dto.CommentDeletionMode;
import com.cookly.interaction.dto.CommentDeletionResponse;
import com.cookly.interaction.dto.CreateRecipeCommentRequest;
import com.cookly.interaction.dto.RecipeCommentResponse;
import com.cookly.interaction.dto.UpdateRecipeCommentRequest;
import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.interaction.security.InteractionRateLimitGuard;
import com.cookly.interaction.service.CommentService;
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
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.endsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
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
class CommentControllerUnitTest {

    @Mock
    private CommentService commentService;
    @Mock
    private InteractionRateLimitGuard interactionRateLimitGuard;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        CommentController controller = new CommentController(commentService, interactionRateLimitGuard);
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
    void shouldAllowGuestListingAndRejectUnauthenticatedCommentMutations() throws Exception {
        UUID recipeId = UUID.randomUUID();
        UUID commentId = UUID.randomUUID();

        when(commentService.listRecipeComments(eq(recipeId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 10), 0));

        mockMvc.perform(get("/api/v1/recipes/{recipeId}/comments", recipeId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.page").value(0));

        mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Xin công thức"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("UNAUTHORIZED"));

        mockMvc.perform(put("/api/v1/comments/{commentId}", commentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Edit", "version": 0}
                                """))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(delete("/api/v1/comments/{commentId}", commentId))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(interactionRateLimitGuard);
    }

    @Test
    void shouldInvokeRateLimitBeforeMutationsAndValidatePayloads() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID recipeId = UUID.randomUUID();
        UUID commentId = UUID.randomUUID();
        authenticateAs(userId);

        RecipeCommentResponse created = new RecipeCommentResponse(
                commentId,
                recipeId,
                null,
                new UserSummaryResponse(userId, "minh", "Minh", null, null),
                "Ngon quá!",
                CommentLifecycleStatus.ACTIVE,
                false,
                null,
                0L,
                Instant.now(),
                Instant.now(),
                List.of()
        );
        when(commentService.createComment(eq(recipeId), eq(userId), any(CreateRecipeCommentRequest.class)))
                .thenReturn(created);

        mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Ngon quá!"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, endsWith("/api/v1/recipes/" + recipeId + "/comments")))
                .andExpect(jsonPath("$.data.content").value("Ngon quá!"));

        InOrder order = inOrder(interactionRateLimitGuard, commentService);
        order.verify(interactionRateLimitGuard).guardInteractionWrite(eq(userId), any(HttpServletRequest.class));
        order.verify(commentService).createComment(eq(recipeId), eq(userId), any(CreateRecipeCommentRequest.class));

        when(commentService.deleteComment(commentId, userId))
                .thenReturn(new CommentDeletionResponse(
                        commentId,
                        recipeId,
                        CommentLifecycleStatus.DELETED_PLACEHOLDER,
                        CommentDeletionMode.PLACEHOLDER,
                        true
                ));

        mockMvc.perform(delete("/api/v1/comments/{commentId}", commentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.deletedMode").value("PLACEHOLDER"))
                .andExpect(jsonPath("$.data.placeholder").value(true));

        // Blank content -> 400 VALIDATION_ERROR
        mockMvc.perform(post("/api/v1/recipes/{recipeId}/comments", recipeId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "   "}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));

        // Rate limit on edit -> 429 + Retry-After
        doThrow(new TooManyRequestsException(30))
                .when(interactionRateLimitGuard).guardInteractionWrite(eq(userId), any(HttpServletRequest.class));

        mockMvc.perform(put("/api/v1/comments/{commentId}", commentId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"content": "Updated", "version": 0}
                                """))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));

        verify(commentService, never()).updateComment(any(), any(), any(UpdateRecipeCommentRequest.class));
    }

    private static void authenticateAs(UUID userId) {
        User user = new User("minh@cookly.vn", "minh", "$2a$10$hash", "Minh");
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
