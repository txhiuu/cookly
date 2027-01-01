package com.cookly.community.service;

import com.cookly.community.dto.CommunityCommentDeletionResponse;
import com.cookly.community.dto.CommunityCommentResponse;
import com.cookly.community.dto.CommunityPostResponse;
import com.cookly.community.dto.CreateCommunityCommentRequest;
import com.cookly.community.dto.CreateCommunityPostRequest;
import com.cookly.community.dto.UpdateCommunityCommentRequest;
import com.cookly.community.dto.UpdateCommunityPostRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

/**
 * Public showcase discovery, authoring, media-binding, and 2-level comment service for Community Showcase.
 */
public interface CommunityService {

    Page<CommunityPostResponse> getPosts(UUID recipeIdOrNull, Pageable pageable);

    CommunityPostResponse getPostById(UUID postId);

    CommunityPostResponse createPost(UUID currentUserId, boolean isAdmin, CreateCommunityPostRequest request);

    CommunityPostResponse updatePost(UUID postId, UUID currentUserId, boolean isAdmin, UpdateCommunityPostRequest request);

    void deletePost(UUID postId, UUID currentUserId, boolean isAdmin);

    Page<CommunityCommentResponse> listPostComments(UUID postId, Pageable pageable);

    CommunityCommentResponse createPostComment(UUID postId, UUID currentUserId, CreateCommunityCommentRequest request);

    CommunityCommentResponse updatePostComment(UUID commentId, UUID currentUserId, UpdateCommunityCommentRequest request);

    CommunityCommentDeletionResponse deletePostComment(UUID commentId, UUID currentUserId);
}
