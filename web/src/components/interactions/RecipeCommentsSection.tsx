"use client";

import { useState } from "react";
import type { CommentSortOption } from "@/features/interaction/types";
import {
  useCreateRecipeCommentMutation,
  useDeleteRecipeCommentMutation,
  useRecipeCommentsQuery,
  useUpdateRecipeCommentMutation,
} from "@/features/interaction/use-interaction-query";
import { ThreadedCommentList } from "./ThreadedCommentList";

export interface RecipeCommentsSectionProps {
  recipeId: string;
}

export function RecipeCommentsSection({
  recipeId,
}: RecipeCommentsSectionProps) {
  const [page, setPage] = useState(0);
  const [sort, setSort] = useState<CommentSortOption>("createdAt,desc");

  const commentsQuery = useRecipeCommentsQuery({
    recipeId,
    params: { page, size: 10, sort },
  });

  const createMutation = useCreateRecipeCommentMutation(recipeId);
  const updateMutation = useUpdateRecipeCommentMutation(recipeId);
  const deleteMutation = useDeleteRecipeCommentMutation(recipeId);

  return (
    <section id="recipe-comments" aria-label="Thảo luận công thức" className="scroll-mt-20">
      <ThreadedCommentList
        heading="Thảo luận công thức"
        eyebrow="OPD-03 · Bình luận 2 cấp (Comment + Reply)"
        description="Hỏi đáp cách sơ chế, điều chỉnh gia vị hoặc chia sẻ mẹo bếp."
        reportTargetType="COMMENT"
        comments={commentsQuery.data?.items ?? []}
        meta={commentsQuery.data?.meta}
        sort={sort}
        page={page}
        isLoading={commentsQuery.isLoading}
        isError={commentsQuery.isError}
        error={commentsQuery.error}
        onRetry={() => void commentsQuery.refetch()}
        onSortChange={(nextSort) => {
          setSort(nextSort);
          setPage(0);
        }}
        onPageChange={setPage}
        onCreateComment={(input) => createMutation.mutateAsync(input)}
        onUpdateComment={(input) =>
          updateMutation.mutateAsync({
            commentId: input.commentId,
            payload: { content: input.content, version: input.version },
          })
        }
        onDeleteComment={(commentId) => deleteMutation.mutateAsync(commentId)}
      />
    </section>
  );
}
