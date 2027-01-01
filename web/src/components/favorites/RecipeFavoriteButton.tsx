"use client";

import { QueryClientContext } from "@tanstack/react-query";
import { Bookmark, Heart } from "lucide-react";
import { AppRouterContext } from "next/dist/shared/lib/app-router-context.shared-runtime";
import { useContext, useEffect, useState } from "react";
import { useOptionalAuth } from "@/components/providers/AuthProvider";
import {
  addFavorite,
  fetchFavorites,
  removeFavorite,
} from "@/features/favorites/favorites-api";
import type { FavoriteToggleResponse } from "@/features/favorites/types";
import type { PublicRecipeDetail } from "@/features/recipes/types";
import { apiClient, type ApiResponse } from "@/lib/api-client";
import { cn } from "@/lib/cn";
import { getUserFriendlyErrorMessage } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";

export interface RecipeFavoriteButtonProps {
  recipeId: string;
  recipeTitle: string;
  initialFavorited?: boolean | null;
  initialFavoriteCount?: number;
  variant?: "pill" | "icon";
  className?: string;
  onUpdated?: (outcome: FavoriteToggleResponse) => void;
  onGuestRedirect?: (loginHref: string) => void;
}

interface FavoriteLocalSnapshot {
  recipeId: string;
  userId: string | null;
  favorited: boolean;
  favoriteCount: number;
}

export function RecipeFavoriteButton({
  recipeId,
  recipeTitle,
  initialFavorited = null,
  initialFavoriteCount = 0,
  variant = "pill",
  className,
  onUpdated,
  onGuestRedirect,
}: RecipeFavoriteButtonProps) {
  const auth = useOptionalAuth();
  const queryClient = useContext(QueryClientContext);
  const router = useContext(AppRouterContext);

  const isAuthenticated = Boolean(auth?.isAuthenticated && auth.user);
  const userId = auth?.user?.id ?? null;

  const [overrideState, setOverrideState] =
    useState<FavoriteLocalSnapshot | null>(null);
  const [hydratedState, setHydratedState] =
    useState<FavoriteLocalSnapshot | null>(null);
  const [isPending, setIsPending] = useState(false);
  const [errorMessage, setErrorMessage] = useState<string | null>(null);

  // Synchronize live viewer status after client session hydration when SSR HTML had no Bearer token.
  useEffect(() => {
    if (
      !isAuthenticated ||
      !userId ||
      !queryClient ||
      typeof initialFavorited === "boolean"
    ) {
      return;
    }

    let cancelled = false;

    const syncFromViewerDetail = async () => {
      try {
        const res = await queryClient.fetchQuery({
          queryKey: [...queryKeys.recipes.detail(recipeId), userId] as const,
          queryFn: async ({ signal }) => {
            const response = await apiClient.get<
              ApiResponse<PublicRecipeDetail>
            >(`/recipes/${encodeURIComponent(recipeId)}`, { signal });
            return response.data?.data ?? null;
          },
          staleTime: 30_000,
        });
        if (!cancelled && res) {
          setHydratedState({
            recipeId,
            userId,
            favorited: Boolean(res.viewerFavorited),
            favoriteCount:
              typeof res.favoriteCount === "number"
                ? Math.max(0, res.favoriteCount)
                : Math.max(0, initialFavoriteCount),
          });
        }
      } catch {
        // Non-fatal hydration fallback; explicit click still executes server toggle.
      }
    };

    const syncFromCachedCards = async () => {
      try {
        const viewerList = await queryClient.fetchQuery({
          queryKey: queryKeys.favorites.viewerIds(userId),
          queryFn: ({ signal }) =>
            fetchFavorites(
              { page: 0, size: 50, includeUnavailable: false },
              signal,
            ),
          staleTime: 60_000,
        });
        if (cancelled || !viewerList?.items) {
          return;
        }
        const matched = viewerList.items.find(
          (item) => item.recipe?.id === recipeId,
        );
        setHydratedState({
          recipeId,
          userId,
          favorited: Boolean(matched),
          favoriteCount:
            matched && typeof matched.recipe?.favoriteCount === "number"
              ? Math.max(0, matched.recipe.favoriteCount)
              : Math.max(0, initialFavoriteCount),
        });
      } catch {
        // Non-fatal hydration fallback
      }
    };

    if (variant === "pill") {
      void syncFromViewerDetail();
    } else {
      void syncFromCachedCards();
    }

    return () => {
      cancelled = true;
    };
  }, [
    initialFavoriteCount,
    initialFavorited,
    isAuthenticated,
    queryClient,
    recipeId,
    userId,
    variant,
  ]);

  const activeOverride =
    overrideState &&
    overrideState.recipeId === recipeId &&
    overrideState.userId === userId
      ? overrideState
      : null;
  const activeHydrated =
    isAuthenticated &&
    hydratedState &&
    hydratedState.recipeId === recipeId &&
    hydratedState.userId === userId
      ? hydratedState
      : null;

  const baseCount = Number.isFinite(initialFavoriteCount)
    ? Math.max(0, initialFavoriteCount)
    : 0;
  const favorited = !isAuthenticated
    ? false
    : activeOverride
      ? activeOverride.favorited
      : activeHydrated
        ? activeHydrated.favorited
        : Boolean(initialFavorited);
  const favoriteCount = Math.max(
    0,
    activeOverride
      ? activeOverride.favoriteCount
      : activeHydrated
        ? activeHydrated.favoriteCount
        : baseCount,
  );

  const handleToggle = async () => {
    if (isPending) {
      return;
    }

    if (!isAuthenticated) {
      const currentTarget =
        typeof window !== "undefined"
          ? `${window.location.pathname}${window.location.search}`
          : "/";
      const loginHref = `/login?redirect=${encodeURIComponent(currentTarget || "/")}`;
      if (onGuestRedirect) {
        onGuestRedirect(loginHref);
      } else if (router) {
        router.push(loginHref);
      }
      return;
    }

    const targetState = !favorited;
    setErrorMessage(null);
    setIsPending(true);
    try {
      const outcome = targetState
        ? await addFavorite(recipeId)
        : await removeFavorite(recipeId);
      setOverrideState({
        recipeId,
        userId,
        favorited: outcome.favorited,
        favoriteCount: Math.max(0, outcome.favoriteCount),
      });
      onUpdated?.(outcome);

      if (queryClient && userId) {
        await queryClient.invalidateQueries({
          queryKey: queryKeys.favorites.all(userId),
        });
        await queryClient.invalidateQueries({
          queryKey: [...queryKeys.recipes.detail(recipeId), userId],
        });
      }
    } catch (error) {
      setErrorMessage(getUserFriendlyErrorMessage(error));
    } finally {
      setIsPending(false);
    }
  };

  if (variant === "icon") {
    return (
      <button
        type="button"
        onClick={() => void handleToggle()}
        disabled={isPending}
        aria-pressed={isAuthenticated ? favorited : false}
        aria-label={
          favorited
            ? `Bỏ lưu công thức: ${recipeTitle}`
            : `Lưu công thức: ${recipeTitle}`
        }
        title={
          isAuthenticated
            ? favorited
              ? "Bỏ lưu công thức"
              : "Lưu công thức"
            : "Đăng nhập để lưu công thức"
        }
        className={cn(
          "inline-flex h-9 items-center gap-1.5 rounded-full border px-2.5 text-xs font-medium shadow-xs transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta disabled:cursor-not-allowed disabled:opacity-60",
          favorited
            ? "border-terracotta/50 bg-terracotta/15 text-terracotta-ink"
            : "border-border bg-surface/95 text-text-primary hover:border-sage hover:bg-surface-tint",
          className,
        )}
      >
        <Heart
          className={cn(
            "h-3.5 w-3.5",
            favorited ? "fill-terracotta text-terracotta-ink" : "text-text-muted",
          )}
          aria-hidden="true"
        />
        <span className="tabular-nums">{favoriteCount}</span>
      </button>
    );
  }

  return (
    <div className={cn("inline-flex flex-col items-start gap-1.5", className)}>
      <button
        type="button"
        onClick={() => void handleToggle()}
        disabled={isPending}
        aria-pressed={isAuthenticated ? favorited : false}
        className={cn(
          "inline-flex min-h-11 items-center justify-center gap-2 rounded-[var(--radius-button)] border px-4 py-2 text-sm font-medium transition-colors focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta disabled:cursor-not-allowed disabled:opacity-60",
          favorited
            ? "border-terracotta/45 bg-terracotta/15 text-terracotta-ink hover:bg-terracotta/25"
            : "border-border bg-surface text-text-primary hover:border-sage hover:bg-surface-tint",
        )}
      >
        <Bookmark
          className={cn(
            "h-4 w-4 shrink-0",
            favorited ? "fill-terracotta text-terracotta-ink" : "text-sage-ink",
          )}
          aria-hidden="true"
        />
        <span>{favorited ? "Đã lưu" : "Lưu công thức"}</span>
        <span
          className="rounded-full bg-background px-2 py-0.5 text-xs tabular-nums text-text-muted"
          aria-label={`${favoriteCount} lượt lưu`}
        >
          {favoriteCount}
        </span>
      </button>

      {errorMessage && (
        <p role="alert" className="text-xs font-medium text-danger-ink">
          {errorMessage}
        </p>
      )}
    </div>
  );
}
