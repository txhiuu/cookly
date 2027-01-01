package com.cookly.interaction.service;

import com.cookly.category.entity.Category;
import com.cookly.common.exception.BadRequestException;
import com.cookly.common.exception.ConflictException;
import com.cookly.common.exception.ForbiddenException;
import com.cookly.common.exception.UnprocessableEntityException;
import com.cookly.interaction.dto.CommentDeletionMode;
import com.cookly.interaction.dto.CommentDeletionResponse;
import com.cookly.interaction.dto.CreateRecipeCommentRequest;
import com.cookly.interaction.dto.RecipeCommentResponse;
import com.cookly.interaction.dto.UpdateRecipeCommentRequest;
import com.cookly.interaction.entity.Comment;
import com.cookly.interaction.entity.CommentLifecycleStatus;
import com.cookly.interaction.repository.CommentRepository;
import com.cookly.recipe.entity.Recipe;
import com.cookly.recipe.entity.RecipeDifficulty;
import com.cookly.recipe.entity.RecipeSourceType;
import com.cookly.recipe.entity.RecipeStatus;
import com.cookly.recipe.repository.RecipeRepository;
import com.cookly.user.entity.User;
import com.cookly.user.mapper.UserMapper;
import com.cookly.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CommentServiceUnitTest {

    @Mock
    private CommentRepository commentRepository;
    @Mock
    private RecipeRepository recipeRepository;
    @Mock
    private UserRepository userRepository;

    private CommentServiceImpl commentService;

    private UUID recipeId;
    private UUID otherRecipeId;
    private UUID userAId;
    private UUID userBId;
    private User userA;
    private User userB;
    private Recipe recipe;
    private Recipe otherRecipe;

    @BeforeEach
    void setUp() {
        InteractionTargetSupport targetSupport = new InteractionTargetSupport(userRepository, recipeRepository);
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-30T11:00:00Z"), ZoneOffset.UTC);
        commentService = new CommentServiceImpl(commentRepository, targetSupport, new UserMapper(), fixedClock);

        recipeId = UUID.randomUUID();
        otherRecipeId = UUID.randomUUID();
        userAId = UUID.randomUUID();
        userBId = UUID.randomUUID();

        userA = new User("a@cookly.vn", "chef_a", "$2a$10$hash", "Chef A");
        ReflectionTestUtils.setField(userA, "id", userAId);
        userB = new User("b@cookly.vn", "chef_b", "$2a$10$hash", "Chef B");
        ReflectionTestUtils.setField(userB, "id", userBId);

        Category cat = new Category("CAT", "Món chính", "mon-chinh", null, null, null, 0, true);
        recipe = new Recipe("R-1", "Cơm Tấm", "com-tam", cat, userA, RecipeDifficulty.EASY, 10, 20, 2, RecipeSourceType.MANUAL);
        ReflectionTestUtils.setField(recipe, "id", recipeId);
        recipe.setStatus(RecipeStatus.PUBLISHED);

        otherRecipe = new Recipe("R-2", "Bánh Mì", "banh-mi", cat, userA, RecipeDifficulty.EASY, 5, 10, 1, RecipeSourceType.MANUAL);
        ReflectionTestUtils.setField(otherRecipe, "id", otherRecipeId);
        otherRecipe.setStatus(RecipeStatus.PUBLISHED);
    }

    @Test
    void shouldMaskPlaceholderAndHiddenRootsWhilePreservingRepliesInOneBatchQuery() {
        when(recipeRepository.findByIdAndDeletedAtIsNull(recipeId)).thenReturn(Optional.of(recipe));

        UUID rootId = UUID.randomUUID();
        Comment placeholderRoot = new Comment(recipe, userA, null, "Original secret deleted");
        ReflectionTestUtils.setField(placeholderRoot, "id", rootId);
        placeholderRoot.markDeletedPlaceholder();

        UUID replyId = UUID.randomUUID();
        Comment childReply = new Comment(recipe, userB, placeholderRoot, "Helpful follow-up reply");
        ReflectionTestUtils.setField(childReply, "id", replyId);

        when(commentRepository.findRootCommentsByRecipeId(eq(recipeId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(placeholderRoot), PageRequest.of(0, 10), 1));
        when(commentRepository.findActiveRepliesByParentIdIn(List.of(rootId)))
                .thenReturn(List.of(childReply));

        Page<RecipeCommentResponse> page = commentService.listRecipeComments(recipeId, PageRequest.of(0, 10));
        assertThat(page.getContent()).hasSize(1);
        RecipeCommentResponse rootDto = page.getContent().getFirst();
        assertThat(rootDto.placeholder()).isTrue();
        assertThat(rootDto.content()).isNull();
        assertThat(rootDto.author()).isNull();
        assertThat(rootDto.lifecycleStatus()).isEqualTo(CommentLifecycleStatus.DELETED_PLACEHOLDER);
        assertThat(rootDto.replies()).hasSize(1);
        assertThat(rootDto.replies().getFirst().content()).isEqualTo("Helpful follow-up reply");
        verify(commentRepository).findActiveRepliesByParentIdIn(List.of(rootId));
    }

    @Test
    void shouldEnforceSameRecipeDepthAndAvailabilityRulesOnReplyCreate() {
        when(userRepository.findByIdAndDeletedAtIsNull(userBId)).thenReturn(Optional.of(userB));
        when(recipeRepository.findByIdAndDeletedAtIsNull(recipeId)).thenReturn(Optional.of(recipe));

        UUID wrongParentId = UUID.randomUUID();
        Comment foreignRoot = new Comment(otherRecipe, userA, null, "Other recipe comment");
        ReflectionTestUtils.setField(foreignRoot, "id", wrongParentId);
        when(commentRepository.findByIdForUpdate(wrongParentId)).thenReturn(Optional.of(foreignRoot));

        assertThatThrownBy(() -> commentService.createComment(
                recipeId,
                userBId,
                new CreateRecipeCommentRequest("Mismatch reply", wrongParentId)
        ))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "COMMENT_PARENT_TARGET_MISMATCH");

        UUID rootId = UUID.randomUUID();
        Comment root = new Comment(recipe, userA, null, "Root comment");
        ReflectionTestUtils.setField(root, "id", rootId);

        UUID level1Id = UUID.randomUUID();
        Comment level1 = new Comment(recipe, userA, root, "Level 1 reply");
        ReflectionTestUtils.setField(level1, "id", level1Id);
        when(commentRepository.findByIdForUpdate(level1Id)).thenReturn(Optional.of(level1));

        assertThatThrownBy(() -> commentService.createComment(
                recipeId,
                userBId,
                new CreateRecipeCommentRequest("Level 2 attempt", level1Id)
        ))
                .isInstanceOf(BadRequestException.class)
                .hasFieldOrPropertyWithValue("errorCode", "COMMENT_MAX_DEPTH_EXCEEDED");

        Comment hiddenRoot = new Comment(recipe, userA, null, "Hidden root");
        ReflectionTestUtils.setField(hiddenRoot, "id", rootId);
        hiddenRoot.hideByModeration(userB, "Abuse", Instant.now());
        when(commentRepository.findByIdForUpdate(rootId)).thenReturn(Optional.of(hiddenRoot));

        assertThatThrownBy(() -> commentService.createComment(
                recipeId,
                userBId,
                new CreateRecipeCommentRequest("Reply to hidden", rootId)
        ))
                .isInstanceOf(UnprocessableEntityException.class)
                .hasFieldOrPropertyWithValue("errorCode", "COMMENT_PARENT_UNAVAILABLE");
    }

    @Test
    void shouldEnforceOwnershipVersioningAndPlaceholderCollapseOnEditAndDelete() {
        when(userRepository.findByIdAndDeletedAtIsNull(userAId)).thenReturn(Optional.of(userA));
        when(userRepository.findByIdAndDeletedAtIsNull(userBId)).thenReturn(Optional.of(userB));

        UUID rootId = UUID.randomUUID();
        Comment root = new Comment(recipe, userA, null, "Original root");
        ReflectionTestUtils.setField(root, "id", rootId);
        ReflectionTestUtils.setField(root, "version", 1L);

        when(commentRepository.findByIdForUpdate(rootId)).thenReturn(Optional.of(root));

        // Non-owner edit -> 403
        assertThatThrownBy(() -> commentService.updateComment(rootId, userBId, new UpdateRecipeCommentRequest("Hack", 1L)))
                .isInstanceOf(ForbiddenException.class);

        // Stale version -> 409 COMMENT_VERSION_CONFLICT
        assertThatThrownBy(() -> commentService.updateComment(rootId, userAId, new UpdateRecipeCommentRequest("Update", 0L)))
                .isInstanceOf(ConflictException.class)
                .hasFieldOrPropertyWithValue("errorCode", "COMMENT_VERSION_CONFLICT");

        // Owner delete root with active replies -> DELETED_PLACEHOLDER with content=null
        when(commentRepository.findById(rootId)).thenReturn(Optional.of(root));
        when(commentRepository.existsByParent_IdAndDeletedAtIsNullAndLifecycleStatus(rootId, CommentLifecycleStatus.ACTIVE))
                .thenReturn(true);
        when(commentRepository.saveAndFlush(root)).thenReturn(root);

        CommentDeletionResponse placeholderOutcome = commentService.deleteComment(rootId, userAId);
        assertThat(placeholderOutcome.deletedMode()).isEqualTo(CommentDeletionMode.PLACEHOLDER);
        assertThat(placeholderOutcome.placeholder()).isTrue();
        assertThat(root.getContent()).isNull();

        // Deleting last reply collapses DELETED_PLACEHOLDER root cleanly to DELETED
        UUID replyId = UUID.randomUUID();
        Comment reply = new Comment(recipe, userB, root, "Last reply");
        ReflectionTestUtils.setField(reply, "id", replyId);
        when(commentRepository.findById(replyId)).thenReturn(Optional.of(reply));
        when(commentRepository.findByIdForUpdate(replyId)).thenReturn(Optional.of(reply));
        when(commentRepository.existsByParent_IdAndDeletedAtIsNullAndLifecycleStatus(rootId, CommentLifecycleStatus.ACTIVE))
                .thenReturn(false);
        when(commentRepository.saveAndFlush(any(Comment.class))).thenAnswer(inv -> inv.getArgument(0));

        CommentDeletionResponse replyOutcome = commentService.deleteComment(replyId, userBId);
        assertThat(replyOutcome.deletedMode()).isEqualTo(CommentDeletionMode.REMOVED);
        assertThat(reply.isDeleted()).isTrue();
        assertThat(root.getLifecycleStatus()).isEqualTo(CommentLifecycleStatus.DELETED);
    }
}
