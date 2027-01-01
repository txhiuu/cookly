"use client";

import {
  AlertTriangle,
  BookmarkCheck,
  BookmarkX,
  Clock,
  Flame,
  LogIn,
  Search,
  Trash2,
  UserPlus,
  Users,
} from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge, StatusBadge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { RecipeCardSkeleton, Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import type { FavoriteSortOption } from "@/features/favorites/types";
import {
  useFavoritesListQuery,
  useToggleFavoriteMutation,
} from "@/features/favorites/use-favorites-query";
import { buildRecipeDetailHref } from "@/features/recipes/recipe-detail-helpers";
import { getUserFriendlyErrorMessage } from "@/lib/errors";

const FAVORITES_PAGE_SIZE = 12;

function formatSavedDateVi(isoDate: string): string {
  const parsed = new Date(isoDate);
  if (Number.isNaN(parsed.getTime())) {
    return "Chưa rõ";
  }
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(parsed);
}

export function FavoritesView() {
  const { user, isAuthenticated, isHydrating } = useAuth();
  const [page, setPage] = useState(0);
  const [includeUnavailable, setIncludeUnavailable] = useState(true);
  const [sort, setSort] = useState<FavoriteSortOption>("createdAt,desc");
  const [removingRecipeId, setRemovingRecipeId] = useState<string | null>(null);
  const [feedback, setFeedback] = useState<{
    variant: "success" | "danger";
    title: string;
    message: string;
  } | null>(null);

  const favoritesQuery = useFavoritesListQuery({
    page,
    size: FAVORITES_PAGE_SIZE,
    includeUnavailable,
    sort,
  });
  const toggleMutation = useToggleFavoriteMutation();

  const handleFilterChange = (nextIncludeUnavailable: boolean) => {
    setIncludeUnavailable(nextIncludeUnavailable);
    setPage(0);
    setFeedback(null);
  };

  const handleSortChange = (nextSort: FavoriteSortOption) => {
    setSort(nextSort);
    setPage(0);
  };

  const handleRemoveFavorite = async (
    recipeId: string,
    recipeTitle: string,
  ) => {
    if (removingRecipeId) {
      return;
    }
    setFeedback(null);
    setRemovingRecipeId(recipeId);
    try {
      await toggleMutation.mutateAsync({
        recipeId,
        nextFavorited: false,
      });
      setFeedback({
        variant: "success",
        title: "Đã bỏ lưu công thức",
        message: `Đã xóa "${recipeTitle}" khỏi danh sách công thức yêu thích của bạn.`,
      });
    } catch (error) {
      setFeedback({
        variant: "danger",
        title: "Không thể bỏ lưu công thức",
        message: getUserFriendlyErrorMessage(error),
      });
    } finally {
      setRemovingRecipeId(null);
    }
  };

  if (isHydrating) {
    return (
      <section
        aria-busy="true"
        aria-label="Đang tải danh sách công thức đã lưu"
        className="py-10 sm:py-14"
      >
        <Container className="space-y-6">
          <div className="space-y-3">
            <Skeleton className="h-5 w-40" />
            <Skeleton className="h-10 w-72" />
            <Skeleton className="h-5 w-96 max-w-full" />
          </div>
          <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
            <RecipeCardSkeleton />
            <RecipeCardSkeleton />
            <RecipeCardSkeleton />
            <RecipeCardSkeleton />
          </div>
        </Container>
      </section>
    );
  }

  if (!isAuthenticated || !user) {
    return (
      <section className="py-12 sm:py-16">
        <Container size="narrow">
          <Card variant="elevated">
            <CardContent className="space-y-5 p-6 text-center sm:p-10">
              <div className="mx-auto inline-flex h-12 w-12 items-center justify-center rounded-full bg-surface-tint text-sage-ink">
                <BookmarkCheck className="h-6 w-6" aria-hidden="true" />
              </div>

              <div className="space-y-2">
                <Heading variant="h1" as="h1">
                  Công thức đã lưu
                </Heading>
                <Text variant="body" muted>
                  Đăng nhập tài khoản Cookly để lưu lại những món ngon yêu
                  thích và đồng bộ trên mọi phiên làm việc.
                </Text>
              </div>

              <div className="flex flex-col items-stretch justify-center gap-3 pt-2 sm:flex-row sm:items-center">
                <Link
                  href="/login?redirect=%2Ffavorites"
                  className={buttonVariants({ variant: "primary", size: "md" })}
                >
                  <LogIn className="h-4 w-4" aria-hidden="true" />
                  Đăng nhập
                </Link>
                <Link
                  href="/register?redirect=%2Ffavorites"
                  className={buttonVariants({ variant: "outline", size: "md" })}
                >
                  <UserPlus className="h-4 w-4" aria-hidden="true" />
                  Đăng ký tài khoản
                </Link>
              </div>
            </CardContent>
          </Card>
        </Container>
      </section>
    );
  }

  const items = favoritesQuery.data?.items ?? [];
  const meta = favoritesQuery.data?.meta;
  const totalPages = meta?.totalPages ?? 0;

  return (
    <section className="py-10 sm:py-14">
      <Container className="space-y-8">
        <div className="flex flex-col gap-4 md:flex-row md:items-end md:justify-between">
          <div>
            <p className="typo-section text-terracotta-ink">Bộ sưu tập cá nhân</p>
            <Heading variant="display" as="h1" className="mt-1">
              Công thức đã lưu
            </Heading>
            <Text variant="body" muted className="mt-2 max-w-2xl">
              Lưu giữ các công thức tâm đắc để vào bếp nhanh chóng mỗi ngày.
              {typeof meta?.totalElements === "number" && (
                <> Hiện có {meta.totalElements} công thức trong danh sách.</>
              )}
            </Text>
          </div>

          <div className="flex flex-wrap items-center gap-3">
            <div
              role="group"
              aria-label="Lọc trạng thái công thức đã lưu"
              className="inline-flex rounded-[var(--radius-button)] border border-border bg-surface p-1"
            >
              <button
                type="button"
                onClick={() => handleFilterChange(true)}
                aria-pressed={includeUnavailable}
                className={
                  includeUnavailable
                    ? "rounded-lg bg-sage px-3 py-1.5 text-xs font-medium text-sage-text"
                    : "rounded-lg px-3 py-1.5 text-xs font-medium text-text-muted hover:text-text-primary"
                }
              >
                Tất cả đã lưu
              </button>
              <button
                type="button"
                onClick={() => handleFilterChange(false)}
                aria-pressed={!includeUnavailable}
                className={
                  !includeUnavailable
                    ? "rounded-lg bg-sage px-3 py-1.5 text-xs font-medium text-sage-text"
                    : "rounded-lg px-3 py-1.5 text-xs font-medium text-text-muted hover:text-text-primary"
                }
              >
                Chỉ món đang mở
              </button>
            </div>

            <div className="w-48">
              <label htmlFor="favorites-sort-select" className="sr-only">
                Sắp xếp danh sách đã lưu
              </label>
              <Select
                id="favorites-sort-select"
                value={sort}
                onChange={(event) =>
                  handleSortChange(event.target.value as FavoriteSortOption)
                }
              >
                <option value="createdAt,desc">Mới lưu gần nhất</option>
                <option value="createdAt,asc">Lưu sớm nhất</option>
              </Select>
            </div>
          </div>
        </div>

        {feedback && (
          <FeedbackBanner
            tone={feedback.variant === "danger" ? "error" : feedback.variant}
            title={feedback.title}
            message={feedback.message}
          />
        )}

        {favoritesQuery.isLoading ? (
          <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
            <RecipeCardSkeleton />
            <RecipeCardSkeleton />
            <RecipeCardSkeleton />
            <RecipeCardSkeleton />
          </div>
        ) : favoritesQuery.isError ? (
          <ErrorState
            title="Chưa thể tải danh sách công thức đã lưu"
            message={getUserFriendlyErrorMessage(favoritesQuery.error)}
            action={
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => void favoritesQuery.refetch()}
              >
                Thử lại
              </Button>
            }
          />
        ) : items.length === 0 ? (
          <EmptyState
            title={
              includeUnavailable
                ? "Bạn chưa lưu công thức nào"
                : "Không có công thức khả dụng nào trong bộ lọc này"
            }
            description={
              includeUnavailable
                ? "Hãy khám phá kho công thức Cookly và nhấn Lưu công thức để thêm những món bạn muốn trổ tài."
                : "Một số công thức bạn từng lưu có thể đang được tác giả hoặc quản trị viên tạm ẩn."
            }
            action={
              <div className="flex flex-wrap items-center justify-center gap-3">
                <Link
                  href="/explore"
                  className={buttonVariants({ variant: "primary", size: "sm" })}
                >
                  <Search className="h-4 w-4" aria-hidden="true" />
                  Khám phá công thức
                </Link>
                {!includeUnavailable && (
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    onClick={() => handleFilterChange(true)}
                  >
                    Hiện cả công thức tạm ẩn
                  </Button>
                )}
              </div>
            }
          />
        ) : (
          <div className="space-y-8">
            <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3 xl:grid-cols-4">
              {items.map((item) => {
                const { recipe, recipeAvailable } = item;
                const detailHref = recipeAvailable
                  ? buildRecipeDetailHref(recipe.slug)
                  : null;
                const displayMinutes =
                  recipe.totalTimeMinutes > 0
                    ? recipe.totalTimeMinutes
                    : recipe.cookTimeMinutes;
                const isRemoving = removingRecipeId === recipe.id;

                return (
                  <article
                    key={item.favoriteId}
                    aria-label={recipe.title}
                    className="h-full"
                  >
                    <Card
                      variant="surface"
                      className="flex h-full flex-col overflow-hidden"
                    >
                      {detailHref ? (
                        <Link
                          href={detailHref}
                          aria-label={recipe.title}
                          className="group block flex-1 rounded-t-[var(--radius-card)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
                        >
                          <div className="p-3 pb-0">
                            <CloudinaryImage
                              src={recipe.coverImageUrl}
                              alt={recipe.title}
                              aspectRatio="4/3"
                              sizes="(max-width: 640px) 100vw, (max-width: 1024px) 50vw, 25vw"
                              fallbackLabel={`Chưa có ảnh bìa cho ${recipe.title}`}
                            />
                          </div>

                          <CardContent className="p-4 pb-0 sm:p-5 sm:pb-0">
                            <div className="flex flex-wrap items-center gap-1.5">
                              {recipe.category?.name && (
                                <Badge variant="sage">
                                  {recipe.category.name}
                                </Badge>
                              )}
                              <StatusBadge status={recipe.difficulty} />
                            </div>

                            <Heading
                              variant="h3"
                              as="h2"
                              className="mt-3 line-clamp-2 transition-colors group-hover:text-sage-ink"
                            >
                              {recipe.title}
                            </Heading>

                            {recipe.summary && (
                              <Text
                                variant="body-sm"
                                muted
                                className="mt-2 line-clamp-2"
                              >
                                {recipe.summary}
                              </Text>
                            )}
                          </CardContent>
                        </Link>
                      ) : (
                        <div className="flex-1">
                          <div className="p-3 pb-0 opacity-75">
                            <CloudinaryImage
                              src={recipe.coverImageUrl}
                              alt={recipe.title}
                              aspectRatio="4/3"
                              sizes="(max-width: 640px) 100vw, (max-width: 1024px) 50vw, 25vw"
                              fallbackLabel={`Chưa có ảnh bìa cho ${recipe.title}`}
                            />
                          </div>

                          <CardContent className="p-4 pb-0 sm:p-5 sm:pb-0">
                            <div className="flex flex-wrap items-center gap-1.5">
                              <Badge variant="butter">
                                <AlertTriangle
                                  className="mr-1 h-3 w-3"
                                  aria-hidden="true"
                                />
                                Công thức tạm ẩn hoặc đã gỡ
                              </Badge>
                            </div>

                            <Heading
                              variant="h3"
                              as="h2"
                              className="mt-3 line-clamp-2 text-text-muted"
                            >
                              {recipe.title}
                            </Heading>

                            <Text variant="body-sm" muted className="mt-2">
                              Công thức này hiện không còn hiển thị công khai.
                              Bạn có thể bỏ lưu khỏi danh sách.
                            </Text>
                          </CardContent>
                        </div>
                      )}

                      <CardContent className="p-4 pt-0 sm:p-5 sm:pt-0">
                        <div className="mt-4 space-y-3 border-t border-border pt-3">
                          <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-text-muted tabular-nums">
                            <div className="flex flex-wrap items-center gap-x-3 gap-y-1">
                              <span className="inline-flex items-center gap-1">
                                <Clock
                                  className="h-3.5 w-3.5 text-sage-ink"
                                  aria-hidden="true"
                                />
                                {displayMinutes} phút
                              </span>
                              <span className="inline-flex items-center gap-1">
                                <Users
                                  className="h-3.5 w-3.5 text-sage-ink"
                                  aria-hidden="true"
                                />
                                {recipe.servings} phần
                              </span>
                              {recipe.calories !== null && (
                                <span className="inline-flex items-center gap-1">
                                  <Flame
                                    className="h-3.5 w-3.5 text-terracotta-ink"
                                    aria-hidden="true"
                                  />
                                  {recipe.calories} kcal
                                </span>
                              )}
                            </div>
                          </div>

                          <div className="flex items-center justify-between gap-2">
                            <span className="text-xs text-text-muted">
                              Đã lưu {formatSavedDateVi(item.favoritedAt)}
                            </span>

                            <Button
                              type="button"
                              variant="ghost"
                              size="sm"
                              disabled={isRemoving}
                              onClick={() =>
                                void handleRemoveFavorite(
                                  recipe.id,
                                  recipe.title,
                                )
                              }
                              aria-label={`Bỏ lưu công thức ${recipe.title}`}
                              className="text-danger-ink hover:bg-danger-tint"
                            >
                              {isRemoving ? (
                                "Đang bỏ..."
                              ) : (
                                <>
                                  {recipeAvailable ? (
                                    <BookmarkX
                                      className="h-3.5 w-3.5"
                                      aria-hidden="true"
                                    />
                                  ) : (
                                    <Trash2
                                      className="h-3.5 w-3.5"
                                      aria-hidden="true"
                                    />
                                  )}
                                  Bỏ lưu
                                </>
                              )}
                            </Button>
                          </div>
                        </div>
                      </CardContent>
                    </Card>
                  </article>
                );
              })}
            </div>

            {totalPages > 1 && (
              <nav
                aria-label="Phân trang công thức đã lưu"
                className="flex flex-wrap items-center justify-between gap-3 border-t border-border pt-6"
              >
                <Text variant="body-sm" muted>
                  Trang {page + 1} / {totalPages}
                </Text>
                <div className="flex items-center gap-2">
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    disabled={page === 0}
                    onClick={() => setPage((prev) => Math.max(0, prev - 1))}
                  >
                    Trang trước
                  </Button>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    disabled={!meta?.hasNext}
                    onClick={() => setPage((prev) => prev + 1)}
                  >
                    Trang sau
                  </Button>
                </div>
              </nav>
            )}
          </div>
        )}
      </Container>
    </section>
  );
}
