"use client";

import {
  ChevronLeft,
  ChevronRight,
  LogIn,
  RefreshCw,
  Star,
  Trash2,
} from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useState, type FormEvent } from "react";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { ReportTargetButton } from "@/components/moderation/ReportTargetButton";
import { useOptionalAuth } from "@/components/providers/AuthProvider";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { Heading } from "@/components/ui/typography";
import { UserAvatar } from "@/components/ui/user-avatar";
import { MAX_REVIEW_COMMENT_LENGTH } from "@/features/interaction/interaction-api";
import type {
  RecipeReviewResponse,
  ReviewSortOption,
} from "@/features/interaction/types";
import {
  useCreateRecipeReviewMutation,
  useDeleteMyRecipeReviewMutation,
  useRecipeReviewsQuery,
  useUpdateMyRecipeReviewMutation,
} from "@/features/interaction/use-interaction-query";
import {
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";

export interface RecipeReviewsSectionProps {
  recipeId: string;
  recipeTitle: string;
  recipeAuthorId?: string | null;
}

function formatDateVi(isoDate: string): string {
  const parsed = new Date(isoDate);
  if (Number.isNaN(parsed.getTime())) {
    return "";
  }
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(parsed);
}

function formatAverageRating(val: number | string | undefined): string {
  const numeric = typeof val === "string" ? Number.parseFloat(val) : val;
  if (typeof numeric !== "number" || !Number.isFinite(numeric)) {
    return "0.0";
  }
  return numeric.toFixed(1);
}

interface ReviewComposerProps {
  recipeTitle: string;
  myReview: RecipeReviewResponse | null;
  isSubmitting: boolean;
  isDeleting: boolean;
  onCreate: (input: { rating: number; comment: string | null }) => Promise<void>;
  onUpdate: (input: {
    rating: number;
    comment: string | null;
    version: number;
  }) => Promise<void>;
  onRequestDelete: () => void;
  onReloadLatest: () => void;
}

function ReviewComposer({
  recipeTitle,
  myReview,
  isSubmitting,
  isDeleting,
  onCreate,
  onUpdate,
  onRequestDelete,
  onReloadLatest,
}: ReviewComposerProps) {
  const [selectedRating, setSelectedRating] = useState<number>(
    myReview?.rating ?? 5,
  );
  const [commentDraft, setCommentDraft] = useState<string>(
    myReview?.comment ?? "",
  );
  const [formError, setFormError] = useState<string | null>(null);
  const [conflictDetected, setConflictDetected] = useState(false);

  const isMutating = isSubmitting || isDeleting;

  const handleSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (isMutating) {
      return;
    }

    const validationErr = validatePlainTextInput(commentDraft, {
      fieldLabel: "Nhận xét đánh giá",
      required: false,
      maxLength: MAX_REVIEW_COMMENT_LENGTH,
    });
    if (validationErr) {
      setFormError(validationErr);
      return;
    }

    setFormError(null);
    setConflictDetected(false);

    try {
      if (myReview) {
        await onUpdate({
          rating: selectedRating,
          comment: commentDraft.trim() || null,
          version: myReview.version,
        });
      } else {
        await onCreate({
          rating: selectedRating,
          comment: commentDraft.trim() || null,
        });
      }
    } catch (err) {
      const apiErr = normalizeApiError(err);
      if (apiErr.errorCode === BACKEND_ERROR_CODES.REVIEW_VERSION_CONFLICT) {
        setConflictDetected(true);
      }
      setFormError(getUserFriendlyErrorMessage(err));
    }
  };

  return (
    <form
      onSubmit={handleSubmit}
      className="space-y-3.5 rounded-[var(--radius-card)] border border-border bg-surface-tint p-4 sm:p-5"
      noValidate
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <p className="text-sm font-semibold text-text-primary">
          {myReview
            ? "Cập nhật đánh giá của bạn"
            : `Đánh giá món "${recipeTitle}"`}
        </p>
        <span className="text-xs font-medium text-sage-ink tabular-nums">
          {selectedRating}/5 sao
        </span>
      </div>

      <fieldset className="space-y-1.5">
        <legend className="text-xs font-medium text-text-muted">
          Chọn số sao đánh giá *
        </legend>
        <div className="flex flex-wrap items-center gap-2">
          {[1, 2, 3, 4, 5].map((star) => {
            const active = star <= selectedRating;
            return (
              <button
                key={star}
                type="button"
                disabled={isMutating}
                aria-label={`${star} sao`}
                aria-pressed={selectedRating === star}
                onClick={() => setSelectedRating(star)}
                className={
                  active
                    ? "inline-flex h-11 w-11 items-center justify-center rounded-[var(--radius-control)] border border-butter bg-butter-tint text-on-butter transition-colors cursor-pointer"
                    : "inline-flex h-11 w-11 items-center justify-center rounded-[var(--radius-control)] border border-border bg-surface text-text-secondary transition-colors hover:border-sage cursor-pointer"
                }
              >
                <Star
                  className="h-5 w-5"
                  fill={active ? "currentColor" : "none"}
                  aria-hidden="true"
                />
              </button>
            );
          })}
        </div>
      </fieldset>

      <div className="space-y-1.5">
        <div className="flex items-center justify-between gap-2">
          <label
            htmlFor="my-review-comment"
            className="text-xs font-medium text-text-primary"
          >
            Nhận xét của bạn (tùy chọn)
          </label>
          <span className="text-xs text-text-muted tabular-nums">
            {commentDraft.length}/{MAX_REVIEW_COMMENT_LENGTH}
          </span>
        </div>
        <Textarea
          id="my-review-comment"
          rows={3}
          value={commentDraft}
          maxLength={MAX_REVIEW_COMMENT_LENGTH}
          invalid={Boolean(formError)}
          disabled={isMutating}
          placeholder="Chia sẻ trải nghiệm nấu nướng, độ vừa miệng hoặc mẹo điều chỉnh gia vị (không HTML)..."
          onChange={(event) => {
            setCommentDraft(event.target.value);
            setFormError(null);
          }}
        />
      </div>

      {formError && (
        <FeedbackBanner
          tone="error"
          message={formError}
          action={
            conflictDetected ? (
              <Button
                type="button"
                variant="outline"
                size="sm"
                onClick={() => {
                  setConflictDetected(false);
                  setFormError(null);
                  onReloadLatest();
                }}
              >
                Tải lại đánh giá mới nhất
              </Button>
            ) : undefined
          }
        />
      )}

      <div className="flex flex-wrap items-center gap-2.5">
        <Button
          type="submit"
          variant="primary"
          className="min-h-11"
          isLoading={isSubmitting}
          loadingLabel="Đang lưu..."
        >
          {myReview ? "Cập nhật đánh giá" : "Gửi đánh giá"}
        </Button>

        {myReview && (
          <Button
            type="button"
            variant="danger"
            className="min-h-11"
            disabled={isMutating}
            leftIcon={<Trash2 className="h-4 w-4" aria-hidden="true" />}
            onClick={onRequestDelete}
          >
            Xóa đánh giá
          </Button>
        )}
      </div>
    </form>
  );
}

export function RecipeReviewsSection({
  recipeId,
  recipeTitle,
  recipeAuthorId = null,
}: RecipeReviewsSectionProps) {
  const auth = useOptionalAuth();
  const pathname = usePathname();
  const currentUser = auth?.isAuthenticated ? auth.user : null;
  const isAuthor = Boolean(
    currentUser?.id && recipeAuthorId && currentUser.id === recipeAuthorId,
  );
  const returnTo =
    typeof window !== "undefined" && window.location.search
      ? `${pathname || "/"}${window.location.search}`
      : pathname || "/";
  const loginHref = `/login?redirect=${encodeURIComponent(returnTo)}`;

  const [ratingFilter, setRatingFilter] = useState<number | null>(null);
  const [sort, setSort] = useState<ReviewSortOption>("createdAt,desc");
  const [page, setPage] = useState(0);
  const [reloadNonce, setReloadNonce] = useState(0);
  const [banner, setBanner] = useState<{
    tone: "success" | "error";
    message: string;
  } | null>(null);
  const [confirmDeleteOpen, setConfirmDeleteOpen] = useState(false);

  const reviewsQuery = useRecipeReviewsQuery({
    recipeId,
    viewerUserId: currentUser?.id ?? null,
    params: { page, size: 10, rating: ratingFilter, sort },
  });

  const createMutation = useCreateRecipeReviewMutation(recipeId);
  const updateMutation = useUpdateMyRecipeReviewMutation(recipeId);
  const deleteMutation = useDeleteMyRecipeReviewMutation(recipeId);

  const myReview: RecipeReviewResponse | null =
    reviewsQuery.data?.myReview ?? null;
  const myReviewKey = myReview
    ? `${myReview.id}:${myReview.version}:${reloadNonce}`
    : `new:${reloadNonce}`;

  const handleDeleteMyReview = async () => {
    if (deleteMutation.isPending || !myReview) {
      return;
    }
    setBanner(null);
    try {
      await deleteMutation.mutateAsync();
      setConfirmDeleteOpen(false);
      setReloadNonce((n) => n + 1);
      setBanner({
        tone: "success",
        message: "Đã xóa đánh giá của bạn khỏi công thức.",
      });
    } catch (err) {
      setConfirmDeleteOpen(false);
      setBanner({
        tone: "error",
        message: getUserFriendlyErrorMessage(err),
      });
    }
  };

  const summary = reviewsQuery.data?.summary;
  const visibleCount = summary?.reviewCount ?? 0;
  const averageText = formatAverageRating(summary?.averageRating);
  const distribution = summary?.distribution ?? {};
  const items = reviewsQuery.data?.items ?? [];
  const meta = reviewsQuery.data?.meta;
  const totalPages = meta?.totalPages ?? 0;

  return (
    <section
      id="recipe-reviews"
      aria-labelledby="recipe-reviews-heading"
      className="scroll-mt-20"
    >
      <Card variant="surface">
        <CardContent className="space-y-6 p-5 sm:p-6">
          <div className="flex flex-wrap items-end justify-between gap-4 border-b border-border pb-4">
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
                OPD-02 · Đánh giá &amp; Xếp hạng
              </p>
              <Heading
                as="h2"
                variant="h2"
                id="recipe-reviews-heading"
                className="mt-1"
              >
                Đánh giá từ người nấu ({visibleCount})
              </Heading>
            </div>

            <div className="flex flex-wrap items-center gap-2">
              <div
                className="flex flex-wrap items-center gap-1.5"
                role="group"
                aria-label="Lọc đánh giá theo số sao"
              >
                {[null, 5, 4, 3, 2, 1].map((star) => {
                  const active = ratingFilter === star;
                  return (
                    <Button
                      key={star === null ? "all" : String(star)}
                      type="button"
                      size="sm"
                      variant={active ? "primary" : "outline"}
                      className="min-h-10 px-3 tabular-nums"
                      aria-pressed={active}
                      onClick={() => {
                        setRatingFilter(star);
                        setPage(0);
                      }}
                    >
                      {star === null ? "Tất cả" : `${star}★`}
                    </Button>
                  );
                })}
              </div>

              <div className="w-44">
                <Select
                  aria-label="Sắp xếp đánh giá"
                  value={sort}
                  onChange={(event) => {
                    setSort(event.target.value as ReviewSortOption);
                    setPage(0);
                  }}
                  options={[
                    { value: "createdAt,desc", label: "Mới nhất" },
                    { value: "createdAt,asc", label: "Cũ nhất" },
                    { value: "rating,desc", label: "Điểm cao nhất" },
                    { value: "rating,asc", label: "Điểm thấp nhất" },
                  ]}
                />
              </div>
            </div>
          </div>

          <div className="grid gap-6 lg:grid-cols-12">
            {/* Rating Breakdown Column */}
            <div className="lg:col-span-4">
              <div className="rounded-[var(--radius-card)] border border-border bg-surface-tint p-5">
                <div className="flex items-baseline gap-2">
                  <span className="font-serif text-4xl font-semibold text-text-primary tabular-nums">
                    {averageText}
                  </span>
                  <span className="text-sm text-text-muted tabular-nums">
                    / 5.0
                  </span>
                </div>
                <p className="mt-1 text-xs font-medium text-text-muted tabular-nums">
                  {visibleCount} đánh giá hợp lệ đang hiển thị
                </p>

                <div className="mt-4 space-y-2">
                  {[5, 4, 3, 2, 1].map((star) => {
                    const count = Number(distribution[String(star)] ?? 0);
                    const percent =
                      visibleCount > 0
                        ? Math.round((count / visibleCount) * 100)
                        : 0;
                    return (
                      <div
                        key={star}
                        className="flex items-center gap-2.5 text-xs text-text-primary tabular-nums"
                      >
                        <span className="w-8 font-medium">{star} ★</span>
                        <div className="h-2.5 flex-1 overflow-hidden rounded-full bg-border">
                          <div
                            className="h-full rounded-full bg-sage transition-all"
                            style={{ width: `${percent}%` }}
                          />
                        </div>
                        <span className="w-7 text-right text-text-muted">
                          {count}
                        </span>
                      </div>
                    );
                  })}
                </div>

                <p className="mt-4 border-t border-border pt-3 text-xs leading-relaxed text-text-muted">
                  Điểm trung bình chỉ tính trên các đánh giá công khai. Báo cáo
                  vi phạm không tự động ẩn hay trừ sao khi Quản trị viên chưa
                  kết luận.
                </p>
              </div>
            </div>

            {/* Review Form & List Column */}
            <div className="space-y-4 lg:col-span-8">
              {banner && (
                <FeedbackBanner tone={banner.tone} message={banner.message} />
              )}

              {!currentUser ? (
                <FeedbackBanner
                  tone="info"
                  title="Đăng nhập để viết đánh giá"
                  message="Mỗi tài khoản có thể chấm 1–5 sao và để lại nhận xét cho công thức này."
                  action={
                    <Link
                      href={loginHref}
                      className={buttonVariants({
                        variant: "primary",
                        size: "sm",
                        className: "min-h-10",
                      })}
                    >
                      <LogIn className="h-4 w-4" aria-hidden="true" />
                      <span>Đăng nhập</span>
                    </Link>
                  }
                />
              ) : isAuthor ? (
                <FeedbackBanner
                  tone="info"
                  title="Bạn là tác giả công thức này"
                  message="Tác giả không thể tự đánh giá (422 SELF_REVIEW_NOT_ALLOWED) hoặc tự báo cáo công thức của chính mình."
                />
              ) : !reviewsQuery.isLoading && !reviewsQuery.isError ? (
                <ReviewComposer
                  key={myReviewKey}
                  recipeTitle={recipeTitle}
                  myReview={myReview}
                  isSubmitting={
                    createMutation.isPending || updateMutation.isPending
                  }
                  isDeleting={deleteMutation.isPending}
                  onCreate={async (input) => {
                    setBanner(null);
                    await createMutation.mutateAsync(input);
                    setBanner({
                      tone: "success",
                      message: "Đã gửi đánh giá của bạn thành công.",
                    });
                  }}
                  onUpdate={async (input) => {
                    setBanner(null);
                    await updateMutation.mutateAsync(input);
                    setBanner({
                      tone: "success",
                      message:
                        "Đã cập nhật đánh giá của bạn và tính lại điểm trung bình.",
                    });
                  }}
                  onRequestDelete={() => setConfirmDeleteOpen(true)}
                  onReloadLatest={() => {
                    setReloadNonce((n) => n + 1);
                    void reviewsQuery.refetch();
                  }}
                />
              ) : null}

              {reviewsQuery.isLoading ? (
                <div aria-busy="true" className="space-y-3">
                  {[1, 2].map((idx) => (
                    <div
                      key={idx}
                      className="space-y-2 rounded-[var(--radius-card)] border border-border p-4"
                    >
                      <Skeleton className="h-5 w-40" />
                      <Skeleton className="h-4 w-full" />
                    </div>
                  ))}
                </div>
              ) : reviewsQuery.isError ? (
                <ErrorState
                  title="Không tải được đánh giá"
                  message={getUserFriendlyErrorMessage(reviewsQuery.error)}
                  action={
                    <Button
                      type="button"
                      variant="outline"
                      size="sm"
                      leftIcon={
                        <RefreshCw className="h-4 w-4" aria-hidden="true" />
                      }
                      onClick={() => void reviewsQuery.refetch()}
                    >
                      Thử lại
                    </Button>
                  }
                />
              ) : items.length === 0 ? (
                <EmptyState
                  icon={<Star className="h-6 w-6" />}
                  title={
                    ratingFilter !== null
                      ? `Chưa có đánh giá ${ratingFilter} sao`
                      : "Chưa có đánh giá nào"
                  }
                  description={
                    ratingFilter !== null
                      ? "Thử bỏ bộ lọc số sao để xem các đánh giá khác."
                      : "Hãy là người đầu tiên chấm sao và chia sẻ cảm nhận về công thức này."
                  }
                />
              ) : (
                <div className="space-y-3">
                  {items.map((review) => {
                    const reviewerName =
                      review.user?.fullName ||
                      review.user?.username ||
                      "Thành viên Cookly";
                    const createdLabel = formatDateVi(review.createdAt);
                    return (
                      <article
                        key={review.id}
                        className="rounded-[var(--radius-card)] border border-border bg-surface p-4 sm:p-5"
                      >
                        <div className="flex flex-wrap items-start justify-between gap-2.5">
                          <div className="flex min-w-0 items-center gap-2.5">
                            <UserAvatar
                              fullName={reviewerName}
                              avatarUrl={review.user?.avatarUrl}
                              size="sm"
                            />
                            <div className="min-w-0">
                              <p className="truncate text-sm font-semibold text-text-primary">
                                {reviewerName}
                              </p>
                              <div className="flex flex-wrap items-center gap-2 text-xs text-text-muted tabular-nums">
                                <span
                                  aria-label={`Đánh giá ${review.rating} trên 5 sao`}
                                  className="font-semibold text-terracotta-ink"
                                >
                                  {"★".repeat(review.rating)}
                                  {"☆".repeat(Math.max(0, 5 - review.rating))}
                                </span>
                                {createdLabel && <span>· {createdLabel}</span>}
                              </div>
                            </div>
                          </div>

                          <ReportTargetButton
                            targetType="REVIEW"
                            targetId={review.id}
                            targetLabel={`Đánh giá của ${reviewerName}`}
                            targetOwnerId={review.user?.id ?? null}
                            ownContentLabel="Đánh giá của bạn"
                            size="sm"
                            className="min-h-10"
                          />
                        </div>

                        {review.comment ? (
                          <p className="mt-3 whitespace-pre-line text-sm leading-relaxed text-text-primary">
                            {review.comment}
                          </p>
                        ) : (
                          <p className="mt-2.5 text-xs italic text-text-muted">
                            Người dùng chỉ chấm điểm sao (không kèm nhận xét).
                          </p>
                        )}
                      </article>
                    );
                  })}
                </div>
              )}

              {totalPages > 1 && (
                <nav
                  aria-label="Phân trang đánh giá"
                  className="flex items-center justify-between gap-3 border-t border-border pt-4"
                >
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11"
                    disabled={page <= 0}
                    leftIcon={
                      <ChevronLeft className="h-4 w-4" aria-hidden="true" />
                    }
                    onClick={() => setPage((p) => Math.max(0, p - 1))}
                  >
                    Trang trước
                  </Button>
                  <span className="text-xs font-medium text-text-muted tabular-nums">
                    Trang {page + 1} / {totalPages}
                  </span>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-11"
                    disabled={!meta?.hasNext}
                    onClick={() => setPage((p) => p + 1)}
                  >
                    <span>Trang sau</span>
                    <ChevronRight className="h-4 w-4" aria-hidden="true" />
                  </Button>
                </nav>
              )}
            </div>
          </div>

          <ConfirmDialog
            isOpen={confirmDeleteOpen}
            title="Xóa đánh giá của bạn?"
            description="Đánh giá này sẽ được xóa mềm và điểm trung bình công thức sẽ tự động được tính lại. Sau khi xóa, bạn có thể gửi đánh giá mới nếu muốn."
            confirmLabel="Xác nhận xóa"
            confirmLoadingLabel="Đang xóa..."
            tone="danger"
            isConfirming={deleteMutation.isPending}
            onCancel={() => {
              if (!deleteMutation.isPending) {
                setConfirmDeleteOpen(false);
              }
            }}
            onConfirm={() => void handleDeleteMyReview()}
          />
        </CardContent>
      </Card>
    </section>
  );
}
