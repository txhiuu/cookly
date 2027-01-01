"use client";

import { QueryClientContext } from "@tanstack/react-query";
import { useContext } from "react";
import { RecipeCommentsSection } from "./RecipeCommentsSection";
import { RecipeReviewsSection } from "./RecipeReviewsSection";

export interface RecipeDetailCommunityPanelProps {
  recipeId: string;
  recipeTitle: string;
  recipeAuthorId?: string | null;
}

/**
 * Safely renders interactive Reviews & Comments panels inside QueryClientProvider.
 * Falls back cleanly in standalone Server/Unit tests that omit QueryClientProvider.
 */
export function RecipeDetailCommunityPanel({
  recipeId,
  recipeTitle,
  recipeAuthorId = null,
}: RecipeDetailCommunityPanelProps) {
  const queryClient = useContext(QueryClientContext);

  if (!queryClient) {
    return null;
  }

  return (
    <div className="space-y-8">
      <RecipeReviewsSection
        recipeId={recipeId}
        recipeTitle={recipeTitle}
        recipeAuthorId={recipeAuthorId}
      />
      <RecipeCommentsSection recipeId={recipeId} />
    </div>
  );
}
