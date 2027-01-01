"use client";

import {
  AlertTriangle,
  ArrowLeft,
  CalendarDays,
  ExternalLink,
  Pencil,
  RefreshCw,
  Trash2,
} from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { ThreadedCommentList } from "@/components/interactions/ThreadedCommentList";
import { ReportTargetButton } from "@/components/moderation/ReportTargetButton";
import { useOptionalAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Container } from "@/components/ui/container";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading } from "@/components/ui/typography";
import { UserAvatar } from "@/components/ui/user-avatar";
import {
  useCommunityPostCommentsQuery,
  useCommunityPostDetailQuery,
  useCreateCommunityCommentMutation,
  useDeleteCommunityCommentMutation,
  useDeleteCommunityPostMutation,
  useUpdateCommunityCommentMutation,
} from "@/features/community/use-community-query";
import type { CommentSortOption } from "@/features/interaction/types";
import { buildRecipeDetailHref } from "@/features/recipes/recipe-detail-helpers";
import { getUserFriendlyErrorMessage, normalizeApiError } from "@/lib/errors";
import { CommunityPostFormModal } from "./CommunityPostFormModal";

export interface CommunityPostDetailViewProps {
  postId: string;
}

function formatDateTimeVi(isoDate: string): string {
  const parsed = new Date(isoDate);
  if (Number.isNaN(parsed.getTime())) {
    return "";
  }
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(parsed);
}

export function CommunityPostDetailView({
  postId,
}: CommunityPostDetailViewProps) {
  const router = useRouter();
  const auth = useOptionalAuth();
  const currentUser = auth?.isAuthenticated ? auth.user : null;

  const [commentPage, setCommentPage] = useState(0);
  const [commentSort, setCommentSort] =
    useState<CommentSortOption>("createdAt,desc");
  const [selectedImageIdx, setSelectedImageIdx] = useState(0);
  const [isEditing, setIsEditing] = useState(false);
  const [confirmDeleteOpen, setConfirmDeleteOpen] = useState(false);
  const [banner, setBanner] = useState<{
    tone: "success" | "error";
    message: string;
  } | null>(null);

  const postQuery = useCommunityPostDetailQuery(postId);
  const commentsQuery = useCommunityPostCommentsQuery(
    postId,
    { page: commentPage, size: 10, sort: commentSort },
    { enabled: Boolean(postQuery.data) },
  );

  const deletePostMutation = useDeleteCommunityPostMutation();
  const createCommentMutation = useCreateCommunityCommentMutation(postId);
  const updateCommentMutation = useUpdateCommunityCommentMutation(postId);
  const deleteCommentMutation = useDeleteCommunityCommentMutation(postId);

  if (postQuery.isLoading) {
    return (
      <section aria-busy="true" className="py-8 sm:py-12">
        <Container className="space-y-6">
          <Skeleton className="h-6 w-48" />
          <div className="grid gap-6 lg:grid-cols-12">
            <div className="lg:col-span-7">
              <Skeleton rounded="lg" className="aspect-4/3 w-full" />
            </div>
            <div className="space-y-4 lg:col-span-5">
              <Skeleton className="h-8 w-3/4" />
              <Skeleton className="h-24 w-full" />
              <Skeleton className="h-20 w-full" />
            </div>
          </div>
        </Container>
      </section>
    );
  }

  if (postQuery.isError || !postQuery.data) {
    const apiErr = normalizeApiError(postQuery.error);
    const isNotFound = apiErr.status === 404;
    return (
      <section className="py-12 sm:py-16">
        <Container size="narrow">
          <ErrorState
            title={
              isNotFound
                ? "Bài chia sẻ không tồn tại hoặc đã bị ẩn"
                : "Không tải được bài chia sẻ"
            }
            message={
              isNotFound
                ? "Bài viết này có thể đã bị tác giả xóa hoặc đang bị ẩn do vi phạm tiêu chuẩn cộng đồng."
                : getUserFriendlyErrorMessage(postQuery.error)
            }
            action={
              <div className="flex flex-wrap items-center gap-3">
                <Link
                  href="/community"
                  className={buttonVariants({ variant: "primary", size: "sm" })}
                >
                  Quay lại Cộng đồng
                </Link>
                {!isNotFound && (
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    leftIcon={
                      <RefreshCw className="h-4 w-4" aria-hidden="true" />
                    }
                    onClick={() => void postQuery.refetch()}
                  >
                    Thử lại
                  </Button>
                )}
              </div>
            }
          />
        </Container>
      </section>
    );
  }

  const post = postQuery.data;
  const sortedImages = [...post.images].sort(
    (a, b) => a.displayOrder - b.displayOrder,
  );
  const safeIdx =
    sortedImages.length > 0
      ? Math.min(selectedImageIdx, sortedImages.length - 1)
      : 0;
  const activeImage = sortedImages[safeIdx] ?? null;

  const isOwner = Boolean(
    currentUser?.id && post.author?.id === currentUser.id,
  );
  const authorName =
    post.author?.fullName || post.author?.username || "Thành viên Cookly";
  const recipeHref = post.recipeAvailable
    ? buildRecipeDetailHref(post.recipeSlug ?? post.recipeId)
    : null;

  const handleConfirmDeletePost = async () => {
    if (deletePostMutation.isPending) {
      return;
    }
    try {
      await deletePostMutation.mutateAsync(post.id);
      setConfirmDeleteOpen(false);
      router.push("/community");
    } catch (err) {
      setConfirmDeleteOpen(false);
      setBanner({
        tone: "error",
        message: getUserFriendlyErrorMessage(err),
      });
    }
  };

  return (
    <article className="py-8 sm:py-12">
      <Container className="space-y-8">
        <div className="flex flex-wrap items-center justify-between gap-3 border-b border-border pb-4">
          <Link
            href="/community"
            className="inline-flex min-h-11 items-center gap-2 text-sm font-semibold text-sage-ink hover:text-terracotta-ink"
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại Góc Thành Phẩm Cộng Đồng</span>
          </Link>

          <div className="flex flex-wrap items-center gap-2">
            {isOwner && (
              <>
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                  leftIcon={<Pencil className="h-4 w-4" aria-hidden="true" />}
                  onClick={() => setIsEditing(true)}
                >
                  Chỉnh sửa bài
                </Button>
                <Button
                  type="button"
                  variant="danger"
                  size="sm"
                  className="min-h-11"
                  leftIcon={<Trash2 className="h-4 w-4" aria-hidden="true" />}
                  onClick={() => setConfirmDeleteOpen(true)}
                >
                  Xóa bài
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
              className="min-h-11"
            />
          </div>
        </div>

        {banner && (
          <FeedbackBanner tone={banner.tone} message={banner.message} />
        )}

        <div className="grid gap-8 lg:grid-cols-12">
          {/* Showcase Media & Story Column */}
          <div className="space-y-5 lg:col-span-7">
            <Card variant="surface">
              <CardContent className="space-y-4 p-4 sm:p-6">
                <CloudinaryImage
                  src={activeImage?.imageUrl ?? null}
                  alt={post.title || `Thành phẩm ${post.recipeTitle}`}
                  aspectRatio="4/3"
                  priority
                  sizes="(max-width: 1024px) 100vw, 58vw"
                  fallbackLabel={post.title || post.recipeTitle}
                />

                {sortedImages.length > 1 && (
                  <div
                    role="group"
                    aria-label={`Bộ sưu tập ${sortedImages.length} ảnh thành phẩm`}
                    className="grid grid-cols-4 gap-3"
                  >
                    {sortedImages.map((img, index) => (
                      <button
                        key={img.id || img.cloudinaryPublicId}
                        type="button"
                        aria-label={`Xem ảnh ${index + 1}`}
                        aria-pressed={index === safeIdx}
                        onClick={() => setSelectedImageIdx(index)}
                        className={
                          index === safeIdx
                            ? "overflow-hidden rounded-[var(--radius-control)] ring-2 ring-sage ring-offset-2"
                            : "overflow-hidden rounded-[var(--radius-control)] opacity-80 transition-opacity hover:opacity-100"
                        }
                      >
                        <CloudinaryImage
                          src={img.imageUrl}
                          alt={`Ảnh thành phẩm ${index + 1}`}
                          aspectRatio="4/3"
                          sizes="160px"
                        />
                      </button>
                    ))}
                  </div>
                )}

                <div className="space-y-3 pt-2">
                  <div className="flex flex-wrap items-center gap-2">
                    <Badge variant="sage">Thành phẩm bếp nhà</Badge>
                    {post.editedAt && (
                      <Badge variant="neutral">Đã chỉnh sửa</Badge>
                    )}
                  </div>

                  <Heading as="h1" variant="display">
                    {post.title?.trim() || `Thành phẩm: ${post.recipeTitle}`}
                  </Heading>

                  <p className="whitespace-pre-line text-base leading-relaxed text-text-primary">
                    {post.content}
                  </p>
                </div>
              </CardContent>
            </Card>
          </div>

          {/* Author & Linked Recipe Column */}
          <div className="space-y-5 lg:col-span-5">
            <Card variant="tint">
              <CardContent className="space-y-4 p-5 sm:p-6">
                <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
                  Tác giả bài chia sẻ
                </p>

                <div className="flex items-center gap-3">
                  <UserAvatar
                    fullName={authorName}
                    avatarUrl={post.author?.avatarUrl}
                    size="lg"
                  />
                  <div>
                    <p className="text-base font-semibold text-text-primary">
                      {authorName}
                    </p>
                    {post.author?.bio && (
                      <p className="mt-0.5 text-xs text-text-muted">
                        {post.author.bio}
                      </p>
                    )}
                    <p className="mt-1 inline-flex items-center gap-1.5 text-xs text-text-muted tabular-nums">
                      <CalendarDays className="h-3.5 w-3.5" aria-hidden="true" />
                      <span>Đăng lúc {formatDateTimeVi(post.createdAt)}</span>
                    </p>
                  </div>
                </div>

                <div className="space-y-3 border-t border-border pt-4">
                  <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
                    Công thức liên kết
                  </p>

                  {post.recipeAvailable && recipeHref ? (
                    <div className="space-y-3 rounded-[var(--radius-control)] border border-sage/35 bg-sage-tint/70 p-4">
                      <p className="font-serif text-lg font-semibold text-text-primary">
                        {post.recipeTitle}
                      </p>
                      <p className="text-xs text-sage-ink">
                        Công thức gốc hiện đang xuất bản công khai trên Cookly.
                      </p>
                      <div className="flex flex-wrap gap-2">
                        <Link
                          href={recipeHref}
                          className={buttonVariants({
                            variant: "primary",
                            size: "sm",
                            className: "min-h-10",
                          })}
                        >
                          <span>Xem công thức gốc</span>
                          <ExternalLink className="h-3.5 w-3.5" aria-hidden="true" />
                        </Link>
                        <Link
                          href={`/community?recipeId=${encodeURIComponent(post.recipeId)}`}
                          className={buttonVariants({
                            variant: "outline",
                            size: "sm",
                            className: "min-h-10",
                          })}
                        >
                          Thành phẩm khác cùng món
                        </Link>
                      </div>
                    </div>
                  ) : (
                    <div className="space-y-2 rounded-[var(--radius-control)] border border-butter/80 bg-butter-tint/70 p-4 text-sm text-on-butter">
                      <div className="flex items-start gap-2">
                        <AlertTriangle
                          className="mt-0.5 h-4 w-4 shrink-0"
                          aria-hidden="true"
                        />
                        <div>
                          <p className="font-semibold">{post.recipeTitle}</p>
                          <p className="mt-1 text-xs leading-relaxed">
                            Công thức gốc hiện không còn công khai (đã lưu trữ
                            hoặc bị gỡ); bài chia sẻ thành phẩm vẫn được giữ lại.
                          </p>
                        </div>
                      </div>
                    </div>
                  )}
                </div>
              </CardContent>
            </Card>
          </div>
        </div>

        {/* 2-Level Community Comments */}
        <ThreadedCommentList
          heading="Bình luận bài chia sẻ"
          eyebrow="OPD-03 · Bình luận 2 cấp (Không Follow / Chat)"
          description="Chia sẻ lời khen hoặc hỏi kinh nghiệm thực hiện món ăn."
          reportTargetType="COMMUNITY_COMMENT"
          comments={commentsQuery.data?.items ?? []}
          meta={commentsQuery.data?.meta}
          sort={commentSort}
          page={commentPage}
          isLoading={commentsQuery.isLoading}
          isError={commentsQuery.isError}
          error={commentsQuery.error}
          onRetry={() => void commentsQuery.refetch()}
          onSortChange={(nextSort) => {
            setCommentSort(nextSort);
            setCommentPage(0);
          }}
          onPageChange={setCommentPage}
          onCreateComment={(input) => createCommentMutation.mutateAsync(input)}
          onUpdateComment={(input) =>
            updateCommentMutation.mutateAsync({
              commentId: input.commentId,
              payload: { content: input.content, version: input.version },
            })
          }
          onDeleteComment={(commentId) =>
            deleteCommentMutation.mutateAsync(commentId)
          }
        />

        {isEditing && (
          <CommunityPostFormModal
            key={`${post.id}:${post.version}`}
            isOpen={isEditing}
            mode="edit"
            initialPost={post}
            onClose={() => setIsEditing(false)}
            onSaved={() => {
              setBanner({
                tone: "success",
                message: "Đã cập nhật bài chia sẻ thành công.",
              });
            }}
            onConflictReload={() => {
              setIsEditing(false);
              void postQuery.refetch();
            }}
          />
        )}

        <ConfirmDialog
          isOpen={confirmDeleteOpen}
          title="Xóa bài chia sẻ thành phẩm?"
          description="Bài viết này sẽ bị ẩn khỏi góc cộng đồng (ảnh đã đính kèm vẫn tuân thủ chính sách lưu trữ hệ thống)."
          confirmLabel="Xác nhận xóa"
          confirmLoadingLabel="Đang xóa..."
          tone="danger"
          isConfirming={deletePostMutation.isPending}
          onCancel={() => {
            if (!deletePostMutation.isPending) {
              setConfirmDeleteOpen(false);
            }
          }}
          onConfirm={() => void handleConfirmDeletePost()}
        />
      </Container>
    </article>
  );
}
