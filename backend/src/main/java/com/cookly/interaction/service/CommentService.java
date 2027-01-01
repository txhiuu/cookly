package com.cookly.interaction.service;

import com.cookly.interaction.dto.CommentDeletionResponse;
import com.cookly.interaction.dto.CreateRecipeCommentRequest;
import com.cookly.interaction.dto.RecipeCommentResponse;
import com.cookly.interaction.dto.UpdateRecipeCommentRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Application service contract for 2-level recipe comments and replies.
 */
public interface CommentService {

    Page<RecipeCommentResponse> listRecipeComments(UUID recipeId, Pageable pageable);

    RecipeCommentResponse createComment(UUID recipeId, UUID currentUserId, CreateRecipeCommentRequest request);

    RecipeCommentResponse updateComment(UUID commentId, UUID currentUserId, UpdateRecipeCommentRequest request);

    CommentDeletionResponse deleteComment(UUID commentId, UUID currentUserId);
}
