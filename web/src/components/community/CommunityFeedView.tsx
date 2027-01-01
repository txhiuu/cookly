"use client";

import {
  AlertTriangle,
  BookOpen,
  ChevronLeft,
  ChevronRight,
  ExternalLink,
  ImageIcon,
  LogIn,
  MessageSquare,
  Pencil,
  Plus,
  RefreshCw,
  Trash2,
} from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useRef, useState } from "react";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { ReportTargetButton } from "@/components/moderation/ReportTargetButton";
import { useOptionalAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import { UserAvatar } from "@/components/ui/user-avatar";
import { DEFAULT_COMMUNITY_PAGE_SIZE } from "@/features/community/community-api";
import type { CommunityPostResponse } from "@/features/community/types";
import {
  useCommunityPostsQuery,
  useDeleteCommunityPostMutation,
  usePublishedRecipesForCommunityQuery,
} from "@/features/community/use-community-query";
import { buildRecipeDetailHref } from "@/features/recipes/recipe-detail-helpers";
import { getUserFriendlyErrorMessage } from "@/lib/errors";
import { CommunityPostFormModal } from "./CommunityPostFormModal";

export interface CommunityFeedViewProps {
  initialRecipeId?: string | null;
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

export function CommunityFeedView({
  initialRecipeId = null,
}: CommunityFeedViewProps) {
  const router = useRouter();
  const auth = useOptionalAuth();
  const currentUser = auth?.isAuthenticated ? auth.user : null;

  const [recipeFilter, setRecipeFilter] = useState<string>(initialRecipeId ?? "");
  const [sort, setSort] = useState<"createdAt,desc" | "createdAt,asc">(
    "createdAt,desc",
  );
  const [page, setPage] = useState(0);

  const [createModalOpen, setCreateModalOpen] = useState(false);
  const [editingPost, setEditingPost] = useState<CommunityPostResponse | null>(
    null,
  );
  const [deletingPost, setDeletingPost] =
    useState<CommunityPostResponse | null>(null);
  const [guestPromptOpen, setGuestPromptOpen] = useState(false);
  const [banner, setBanner] = useState<{
    tone: "success" | "error";
    message: string;
  } | null>(null);

  const composeBtnRef = useRef<HTMLButtonElement | null>(null);

  const postsQuery = useCommunityPostsQuery({
    recipeId: recipeFilter || null,
    page,
    size: DEFAULT_COMMUNITY_PAGE_SIZE,
    sort,
  });

  const publishedRecipesQuery = usePublishedRecipesForCommunityQuery();
  const deleteMutation = useDeleteCommunityPostMutation();

  const handleRecipeFilterChange = (nextRecipeId: string) => {
    setRecipeFilter(nextRecipeId);
    setPage(0);
    if (nextRecipeId) {
      router.replace(`/community?recipeId=${encodeURIComponent(nextRecipeId)}`, {
        scroll: false,
      });
    } else {
      router.replace("/community", { scroll: false });
    }
  };

  const handleConfirmDelete = async () => {
    if (!deletingPost || deleteMutation.isPending) {
      return;
    }
    try {
      await deleteMutation.mutateAsync(deletingPost.id);
      setDeletingPost(null);
      setBanner({
        tone: "success",
        message: "Đã xóa bài chia sẻ thành phẩm của bạn.",
      });
    } catch (err) {
      setDeletingPost(null);
      setBanner({
        tone: "error",
        message: getUserFriendlyErrorMessage(err),
      });
    }
  };

  const items = postsQuery.data?.items ?? [];
  const meta = postsQuery.data?.meta;
  const totalPages = meta?.totalPages ?? 0;
  const publishedRecipes = publishedRecipesQuery.data ?? [];

  return (
    <section className="py-8 sm:py-12">
      <Container className="space-y-6">
        <div className="flex flex-wrap items-end justify-between gap-4 border-b border-border pb-6">
          <div className="max-w-2xl">
            <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
              OPD-01 · Chia sẻ thành phẩm gắn với Công thức
            </p>
            <Heading as="h1" variant="display" className="mt-1.5">
              Góc Thành Phẩm Cộng Đồng
            </Heading>
            <Text variant="body" muted className="mt-2 text-text-muted">
              Không gian chia sẻ hình ảnh món ngon do bạn thực hiện và kinh
              nghiệm bếp nhà gắn trực tiếp với từng công thức trên Cookly.
            </Text>
          </div>

          <Button
            ref={composeBtnRef}
            type="button"
            variant="primary"
            className="min-h-11"
            leftIcon={<Plus className="h-4 w-4" aria-hidden="true" />}
            onClick={() => {
              if (!currentUser) {
                setGuestPromptOpen(true);
                return;
              }
              setGuestPromptOpen(false);
              setCreateModalOpen(true);
            }}
          >
            Chia sẻ thành phẩm
          </Button>
        </div>

        {guestPromptOpen && !currentUser && (
          <FeedbackBanner
            tone="info"
            title="Đăng nhập để chia sẻ thành phẩm"
            message="Chỉ thành viên đã đăng nhập mới có thể đăng bài chia sẻ thành phẩm và tải ảnh lên."
            action={
              <Link
                href="/login?redirect=%2Fcommunity"
                className={buttonVariants({
                  variant: "primary",
                  size: "sm",
                  className: "min-h-10",
                })}
              >
                <LogIn className="h-4 w-4" aria-hidden="true" />
                <span>Đăng nhập ngay</span>
              </Link>
            }
          />
        )}

        {banner && (
          <FeedbackBanner tone={banner.tone} message={banner.message} />
        )}

        {/* Filter & Sort Controls */}
        <Card variant="tint">
          <CardContent className="flex flex-col gap-4 p-4 sm:flex-row sm:items-end sm:justify-between sm:p-5">
            <div className="w-full sm:max-w-sm">
              <label
                htmlFor="community-recipe-filter"
                className="mb-1.5 block text-xs font-semibold text-text-primary"
              >
                Lọc theo công thức gốc
              </label>
              <Select
                id="community-recipe-filter"
                value={recipeFilter}
                onChange={(event) => handleRecipeFilterChange(event.target.value)}
              >
                <option value="">Tất cả bài chia sẻ</option>
                {recipeFilter &&
                  !publishedRecipes.some((r) => r.id === recipeFilter) && (
                    <option value={recipeFilter}>
                      Công thức đang chọn ({recipeFilter.slice(0, 8)}…)
                    </option>
                  )}
                {publishedRecipes.map((rec) => (
                  <option key={rec.id} value={rec.id}>
                    {rec.title}
                  </option>
                ))}
              </Select>
            </div>

            <div className="flex flex-wrap items-end gap-3">
              <div className="w-48">
                <label
                  htmlFor="community-sort"
                  className="mb-1.5 block text-xs font-semibold text-text-primary"
                >
                  Sắp xếp
                </label>
                <Select
                  id="community-sort"
                  value={sort}
                  onChange={(event) => {
                    setSort(
                      event.target.value as "createdAt,desc" | "createdAt,asc",
                    );
                    setPage(0);
                  }}
                  options={[
                    { value: "createdAt,desc", label: "Mới nhất trước" },
                    { value: "createdAt,asc", label: "Cũ nhất trước" },
                  ]}
                />
              </div>

              {recipeFilter && (
                <Button
                  type="button"
                  variant="outline"
                  className="min-h-11"
                  onClick={() => handleRecipeFilterChange("")}
                >
                  Bỏ lọc công thức
                </Button>
              )}
            </div>
          </CardContent>
        </Card>

        {/* Feed States */}
        {postsQuery.isLoading ? (
          <div
            aria-busy="true"
            aria-label="Đang tải danh sách bài chia sẻ"
            className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3"
          >
            {[1, 2, 3].map((idx) => (
              <Card key={idx} variant="surface">
                <CardContent className="space-y-3 p-4">
                  <Skeleton rounded="lg" className="aspect-4/3 w-full" />
                  <Skeleton className="h-5 w-3/4" />
                  <Skeleton className="h-4 w-full" />
                  <Skeleton className="h-4 w-1/2" />
                </CardContent>
              </Card>
            ))}
          </div>
        ) : postsQuery.isError ? (
          <ErrorState
            title="Không tải được góc cộng đồng"
            message={getUserFriendlyErrorMessage(postsQuery.error)}
            action={
              <Button
                type="button"
                variant="outline"
                size="sm"
                leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
                onClick={() => void postsQuery.refetch()}
              >
                Thử lại
              </Button>
            }
          />
        ) : items.length === 0 ? (
          <EmptyState
            icon={<BookOpen className="h-6 w-6" />}
            title={
              recipeFilter
                ? "Chưa có bài chia sẻ nào cho công thức này"
                : "Chưa có bài chia sẻ cộng đồng nào"
            }
            description="Hãy nấu thử một công thức Cookly yêu thích và đăng tải thành phẩm đầu tiên của bạn."
            action={
              recipeFilter ? (
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  onClick={() => handleRecipeFilterChange("")}
                >
                  Xem tất cả bài chia sẻ
                </Button>
              ) : undefined
            }
          />
        ) : (
          <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
            {items.map((post) => {
              const sortedImages = [...post.images].sort(
                (a, b) => a.displayOrder - b.displayOrder,
              );
              const firstImage = sortedImages[0] ?? null;
              const authorName =
                post.author?.fullName ||
                post.author?.username ||
                "Thành viên Cookly";
              const isOwner = Boolean(
                currentUser?.id && post.author?.id === currentUser.id,
              );
              const recipeHref = post.recipeAvailable
                ? buildRecipeDetailHref(post.recipeSlug ?? post.recipeId)
                : null;
              const createdLabel = formatDateVi(post.createdAt);

              return (
                <Card
                  key={post.id}
                  variant="surface"
                  className="flex h-full flex-col overflow-hidden"
                >
                  <div className="p-3 pb-0">
                    <Link
                      href={`/community/${encodeURIComponent(post.id)}`}
                      className="block rounded-[var(--radius-control)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
                    >
                      <CloudinaryImage
                        src={firstImage?.imageUrl ?? null}
                        alt={post.title || `Thành phẩm ${post.recipeTitle}`}
                        aspectRatio="4/3"
                        sizes="(max-width: 640px) 100vw, (max-width: 1024px) 50vw, 33vw"
                        fallbackLabel={
                          post.title || `Chia sẻ món ${post.recipeTitle}`
                        }
                      />
                    </Link>
                  </div>

                  <CardContent className="flex flex-1 flex-col justify-between gap-4 p-4 sm:p-5">
                    <div className="space-y-3">
                      <div className="flex items-center justify-between gap-2">
                        <div className="flex min-w-0 items-center gap-2">
                          <UserAvatar
                            fullName={authorName}
                            avatarUrl={post.author?.avatarUrl}
                            size="sm"
                          />
                          <div className="min-w-0">
                            <p className="truncate text-sm font-semibold text-text-primary">
                              {authorName}
                            </p>
                            {createdLabel && (
                              <p className="text-xs text-text-muted tabular-nums">
                                {createdLabel}
                              </p>
                            )}
                          </div>
                        </div>
                        {post.editedAt && (
                          <Badge variant="neutral">Đã chỉnh sửa</Badge>
                        )}
                      </div>

                      <div>
                        <Link
                          href={`/community/${encodeURIComponent(post.id)}`}
                          className="group block focus-visible:outline-2 focus-visible:outline-terracotta"
                        >
                          <Heading
                            as="h2"
                            variant="h3"
                            className="line-clamp-2 transition-colors group-hover:text-sage-ink"
                          >
                            {post.title?.trim() || `Thành phẩm: ${post.recipeTitle}`}
                          </Heading>
                        </Link>
                        <p className="mt-1.5 line-clamp-3 text-sm leading-relaxed text-text-muted">
                          {post.content}
                        </p>
                      </div>

                      {/* Linked Recipe Chip + Honest recipeAvailable State */}
                      <div className="flex flex-wrap items-center justify-between gap-2 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2 text-xs">
                        {recipeHref ? (
                          <Link
                            href={recipeHref}
                            className="inline-flex min-w-0 items-center gap-1.5 font-semibold text-sage-ink hover:underline"
                          >
                            <span className="truncate">{post.recipeTitle}</span>
                            <ExternalLink
                              className="h-3 w-3 shrink-0"
                              aria-hidden="true"
                            />
                          </Link>
                        ) : (
                          <span className="truncate font-medium text-text-primary">
                            {post.recipeTitle}
                          </span>
                        )}

                        {post.recipeAvailable ? (
                          <Badge variant="sage">Công thức công khai</Badge>
                        ) : (
                          <Badge variant="butter">
                            <AlertTriangle
                              className="h-3 w-3"
                              aria-hidden="true"
                            />
                            <span>Công thức không còn công khai</span>
                          </Badge>
                        )}
                      </div>
                    </div>

                    <div className="space-y-3 border-t border-border pt-3">
                      <div className="flex flex-wrap items-center gap-4 text-xs text-text-muted tabular-nums">
                        <span className="inline-flex items-center gap-1">
                          <MessageSquare
                            className="h-3.5 w-3.5 text-sage-ink"
                            aria-hidden="true"
                          />
                          {post.commentCount} bình luận
                        </span>
                        <span className="inline-flex items-center gap-1">
                          <ImageIcon
                            className="h-3.5 w-3.5 text-sage-ink"
                            aria-hidden="true"
                          />
                          {sortedImages.length} ảnh
                        </span>
                      </div>

                      <div className="flex flex-wrap items-center gap-2">
                        <Link
                          href={`/community/${encodeURIComponent(post.id)}`}
                          className={buttonVariants({
                            variant: "outline",
                            size: "sm",
                            className: "min-h-10",
                          })}
                        >
                          Xem chi tiết
                        </Link>

                        {isOwner && (
                          <>
                            <Button
                              type="button"
                              variant="outline"
                              size="sm"
                              className="min-h-10"
                              leftIcon={
                                <Pencil className="h-3.5 w-3.5" aria-hidden="true" />
                              }
                              onClick={() => setEditingPost(post)}
                            >
                              Sửa
                            </Button>
                            <Button
                              type="button"
                              variant="danger"
                              size="sm"
                              className="min-h-10"
                              leftIcon={
                                <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                              }
                              onClick={() => setDeletingPost(post)}
                            >
                              Xóa
                            </Button>
                          </>
                        )}

                        <ReportTargetButton
                          targetType="COMMUNITY_POST"
                          targetId={post.id}
                          targetLabel={post.title || post.recipeTitle}
                          targetOwnerId={post.author?.id ?? null}
                          ownContentLabel="Bài của bạn"
                          size="sm"
                          className="min-h-10"
                        />
                      </div>
                    </div>
                  </CardContent>
                </Card>
              );
            })}
          </div>
        )}

        {totalPages > 1 && (
          <nav
            aria-label="Phân trang góc cộng đồng"
            className="flex items-center justify-between gap-3 border-t border-border pt-4"
          >
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11"
              disabled={page <= 0}
              leftIcon={<ChevronLeft className="h-4 w-4" aria-hidden="true" />}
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

        {createModalOpen && (
          <CommunityPostFormModal
            isOpen={createModalOpen}
            mode="create"
            initialRecipeId={recipeFilter || null}
            returnFocusRef={composeBtnRef}
            onClose={() => setCreateModalOpen(false)}
            onSaved={(created) => {
              setBanner({
                tone: "success",
                message: "Đã đăng bài chia sẻ thành phẩm mới thành công.",
              });
              router.push(`/community/${encodeURIComponent(created.id)}`);
            }}
          />
        )}

        {editingPost && (
          <CommunityPostFormModal
            key={`${editingPost.id}:${editingPost.version}`}
            isOpen={Boolean(editingPost)}
            mode="edit"
            initialPost={editingPost}
            onClose={() => setEditingPost(null)}
            onSaved={() => {
              setBanner({
                tone: "success",
                message: "Đã cập nhật bài chia sẻ thành công.",
              });
            }}
            onConflictReload={() => {
              setEditingPost(null);
              void postsQuery.refetch();
            }}
          />
        )}

        <ConfirmDialog
          isOpen={Boolean(deletingPost)}
          title="Xóa bài chia sẻ thành phẩm?"
          description="Bài viết này sẽ ngừng hiển thị trên góc cộng đồng."
          confirmLabel="Xác nhận xóa"
          confirmLoadingLabel="Đang xóa..."
          tone="danger"
          isConfirming={deleteMutation.isPending}
          onCancel={() => {
            if (!deleteMutation.isPending) {
              setDeletingPost(null);
            }
          }}
          onConfirm={() => void handleConfirmDelete()}
        />
      </Container>
    </section>
  );
}
