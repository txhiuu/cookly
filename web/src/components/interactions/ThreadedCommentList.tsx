"use client";

import {
  ChevronLeft,
  ChevronRight,
  LogIn,
  MessageSquare,
  Pencil,
  RefreshCw,
  Reply,
  Trash2,
} from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useState, type FormEvent } from "react";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { ReportTargetButton } from "@/components/moderation/ReportTargetButton";
import { useOptionalAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { Select } from "@/components/ui/select";
import { Skeleton } from "@/components/ui/skeleton";
import { Textarea } from "@/components/ui/textarea";
import { Heading, Text } from "@/components/ui/typography";
import { UserAvatar } from "@/components/ui/user-avatar";
import { MAX_COMMENT_LENGTH } from "@/features/interaction/interaction-api";
import type {
  CommentLifecycleStatus,
  CommentSortOption,
} from "@/features/interaction/types";
import type { ReportTargetType } from "@/features/moderation/types";
import type { UserSummaryResponse } from "@/features/recipes/types";
import {
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";
import { validatePlainTextInput } from "@/lib/text-validation";
import type { PageMeta } from "@/types/api";

export interface ThreadCommentNode {
  id: string;
  parentId: string | null;
  author: UserSummaryResponse | null;
  content: string | null;
  lifecycleStatus: CommentLifecycleStatus;
  placeholder: boolean;
  editedAt: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
  replies: ThreadCommentNode[];
}

export interface ThreadedCommentListProps {
  heading: string;
  eyebrow?: string;
  description?: string;
  reportTargetType: Extract<ReportTargetType, "COMMENT" | "COMMUNITY_COMMENT">;
  comments: ThreadCommentNode[];
  meta?: PageMeta;
  sort: CommentSortOption;
  page: number;
  isLoading: boolean;
  isError: boolean;
  error: unknown;
  onRetry: () => void;
  onSortChange: (sort: CommentSortOption) => void;
  onPageChange: (page: number) => void;
  onCreateComment: (input: {
    content: string;
    parentId?: string | null;
  }) => Promise<unknown>;
  onUpdateComment: (input: {
    commentId: string;
    content: string;
    version: number;
  }) => Promise<unknown>;
  onDeleteComment: (commentId: string) => Promise<unknown>;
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

function isPlaceholderComment(comment: ThreadCommentNode): boolean {
  return (
    comment.placeholder ||
    comment.lifecycleStatus === "DELETED_PLACEHOLDER" ||
    comment.lifecycleStatus === "HIDDEN_BY_MODERATION"
  );
}

function PlaceholderCopy({
  lifecycleStatus,
}: {
  lifecycleStatus: CommentLifecycleStatus;
}) {
  if (lifecycleStatus === "HIDDEN_BY_MODERATION") {
    return (
      <p className="mt-2.5 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5 text-sm italic text-text-muted">
        [Bình luận đã bị ẩn do vi phạm tiêu chuẩn cộng đồng]
      </p>
    );
  }
  return (
    <p className="mt-2.5 rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5 text-sm italic text-text-muted">
      [Bình luận đã được tác giả xóa — giữ ngữ cảnh cho các phản hồi bên dưới]
    </p>
  );
}

export function ThreadedCommentList({
  heading,
  eyebrow = "OPD-03 · Tối đa 2 cấp (Comment + Reply)",
  description,
  reportTargetType,
  comments,
  meta,
  sort,
  page,
  isLoading,
  isError,
  error,
  onRetry,
  onSortChange,
  onPageChange,
  onCreateComment,
  onUpdateComment,
  onDeleteComment,
}: ThreadedCommentListProps) {
  const auth = useOptionalAuth();
  const pathname = usePathname();
  const currentUser = auth?.isAuthenticated ? auth.user : null;
  const returnTo =
    typeof window !== "undefined" && window.location.search
      ? `${pathname || "/"}${window.location.search}`
      : pathname || "/";
  const loginHref = `/login?redirect=${encodeURIComponent(returnTo)}`;

  const [rootContent, setRootContent] = useState("");
  const [rootError, setRootError] = useState<string | null>(null);
  const [isCreatingRoot, setIsCreatingRoot] = useState(false);

  const [replyingToId, setReplyingToId] = useState<string | null>(null);
  const [replyContent, setReplyContent] = useState("");
  const [replyError, setReplyError] = useState<string | null>(null);
  const [isSubmittingReply, setIsSubmittingReply] = useState(false);

  const [editingComment, setEditingComment] = useState<{
    id: string;
    version: number;
  } | null>(null);
  const [editContent, setEditContent] = useState("");
  const [editError, setEditError] = useState<string | null>(null);
  const [editConflict, setEditConflict] = useState(false);
  const [isSavingEdit, setIsSavingEdit] = useState(false);

  const [deleteTarget, setDeleteTarget] = useState<{
    id: string;
    hasReplies: boolean;
  } | null>(null);
  const [isDeleting, setIsDeleting] = useState(false);
  const [actionBanner, setActionBanner] = useState<{
    tone: "success" | "error";
    message: string;
  } | null>(null);

  const validateCommentText = (text: string) =>
    validatePlainTextInput(text, {
      fieldLabel: "Nội dung bình luận",
      required: true,
      maxLength: MAX_COMMENT_LENGTH,
    });

  const handleRootSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (isCreatingRoot) {
      return;
    }
    const validationErr = validateCommentText(rootContent);
    if (validationErr) {
      setRootError(validationErr);
      return;
    }
    setRootError(null);
    setActionBanner(null);
    setIsCreatingRoot(true);
    try {
      await onCreateComment({ content: rootContent.trim() });
      setRootContent("");
      setActionBanner({
        tone: "success",
        message: "Đã đăng bình luận mới.",
      });
    } catch (err) {
      setRootError(getUserFriendlyErrorMessage(err));
    } finally {
      setIsCreatingRoot(false);
    }
  };

  const handleReplySubmit = async (
    event: FormEvent<HTMLFormElement>,
    parentId: string,
  ) => {
    event.preventDefault();
    if (isSubmittingReply) {
      return;
    }
    const validationErr = validateCommentText(replyContent);
    if (validationErr) {
      setReplyError(validationErr);
      return;
    }
    setReplyError(null);
    setActionBanner(null);
    setIsSubmittingReply(true);
    try {
      await onCreateComment({ content: replyContent.trim(), parentId });
      setReplyContent("");
      setReplyingToId(null);
      setActionBanner({
        tone: "success",
        message: "Đã gửi phản hồi.",
      });
    } catch (err) {
      setReplyError(getUserFriendlyErrorMessage(err));
    } finally {
      setIsSubmittingReply(false);
    }
  };

  const handleEditSubmit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!editingComment || isSavingEdit) {
      return;
    }
    const validationErr = validateCommentText(editContent);
    if (validationErr) {
      setEditError(validationErr);
      return;
    }
    setEditError(null);
    setEditConflict(false);
    setIsSavingEdit(true);
    try {
      await onUpdateComment({
        commentId: editingComment.id,
        content: editContent.trim(),
        version: editingComment.version,
      });
      setEditingComment(null);
      setEditContent("");
      setActionBanner({
        tone: "success",
        message: "Đã cập nhật bình luận.",
      });
    } catch (err) {
      const apiErr = normalizeApiError(err);
      if (apiErr.errorCode === BACKEND_ERROR_CODES.COMMENT_VERSION_CONFLICT) {
        setEditConflict(true);
      }
      setEditError(getUserFriendlyErrorMessage(err));
    } finally {
      setIsSavingEdit(false);
    }
  };

  const handleConfirmDelete = async () => {
    if (!deleteTarget || isDeleting) {
      return;
    }
    setIsDeleting(true);
    setActionBanner(null);
    try {
      await onDeleteComment(deleteTarget.id);
      setDeleteTarget(null);
      setActionBanner({
        tone: "success",
        message: deleteTarget.hasReplies
          ? "Bình luận gốc đã chuyển sang trạng thái ẩn danh để giữ ngữ cảnh cho các phản hồi bên dưới."
          : "Đã xóa bình luận.",
      });
    } catch (err) {
      setDeleteTarget(null);
      setActionBanner({
        tone: "error",
        message: getUserFriendlyErrorMessage(err),
      });
    } finally {
      setIsDeleting(false);
    }
  };

  const renderSingleComment = (
    item: ThreadCommentNode,
    isReply: boolean,
  ) => {
    const placeholder = isPlaceholderComment(item);
    const isOwner = Boolean(
      !placeholder && currentUser?.id && item.author?.id === currentUser.id,
    );
    const isEditing = editingComment?.id === item.id;
    const isReplying = !isReply && replyingToId === item.id;
    const authorName = placeholder
      ? "Bình luận đã gỡ"
      : item.author?.fullName || item.author?.username || "Thành viên Cookly";
    const createdLabel = formatDateTimeVi(item.createdAt);

    return (
      <article
        key={item.id}
        className={
          isReply
            ? "rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5 sm:p-4"
            : "rounded-[var(--radius-card)] border border-border bg-surface p-4 sm:p-5"
        }
      >
        <div className="flex flex-wrap items-start justify-between gap-2.5">
          <div className="flex min-w-0 items-center gap-2.5">
            <UserAvatar
              fullName={placeholder ? "Ẩn" : authorName}
              avatarUrl={placeholder ? null : item.author?.avatarUrl}
              size="sm"
            />
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-2">
                <p className="truncate text-sm font-semibold text-text-primary">
                  {authorName}
                </p>
                {isReply && (
                  <Badge variant="sage">Cấp 1 · Phản hồi</Badge>
                )}
                {!placeholder && item.editedAt && (
                  <Badge variant="neutral">Đã chỉnh sửa</Badge>
                )}
              </div>
              {createdLabel && (
                <p className="text-xs text-text-muted tabular-nums">
                  {createdLabel}
                </p>
              )}
            </div>
          </div>

          {!placeholder && (
            <div className="flex flex-wrap items-center gap-1.5">
              {!isReply && currentUser && (
                <Button
                  type="button"
                  variant="outline"
                  size="sm"
                  className="min-h-10"
                  leftIcon={<Reply className="h-3.5 w-3.5" aria-hidden="true" />}
                  onClick={() => {
                    setReplyingToId(item.id);
                    setReplyContent("");
                    setReplyError(null);
                  }}
                >
                  Trả lời
                </Button>
              )}

              {isOwner && (
                <>
                  <Button
                    type="button"
                    variant="outline"
                    size="sm"
                    className="min-h-10"
                    leftIcon={<Pencil className="h-3.5 w-3.5" aria-hidden="true" />}
                    onClick={() => {
                      setEditingComment({ id: item.id, version: item.version });
                      setEditContent(item.content ?? "");
                      setEditError(null);
                      setEditConflict(false);
                    }}
                  >
                    Sửa
                  </Button>
                  <Button
                    type="button"
                    variant="danger"
                    size="sm"
                    className="min-h-10"
                    leftIcon={<Trash2 className="h-3.5 w-3.5" aria-hidden="true" />}
                    onClick={() =>
                      setDeleteTarget({
                        id: item.id,
                        hasReplies: !isReply && item.replies.length > 0,
                      })
                    }
                  >
                    Xóa
                  </Button>
                </>
              )}

              <ReportTargetButton
                targetType={reportTargetType}
                targetId={item.id}
                targetLabel={`Bình luận của ${authorName}`}
                targetOwnerId={item.author?.id ?? null}
                size="sm"
                className="min-h-10"
              />
            </div>
          )}
        </div>

        {placeholder ? (
          <PlaceholderCopy lifecycleStatus={item.lifecycleStatus} />
        ) : isEditing ? (
          <form
            onSubmit={handleEditSubmit}
            className="mt-3 space-y-2.5 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5"
          >
            <label
              htmlFor={`edit-comment-${item.id}`}
              className="block text-xs font-semibold text-text-primary"
            >
              Chỉnh sửa bình luận
            </label>
            <Textarea
              id={`edit-comment-${item.id}`}
              rows={3}
              value={editContent}
              maxLength={MAX_COMMENT_LENGTH}
              invalid={Boolean(editError)}
              disabled={isSavingEdit}
              onChange={(event) => {
                setEditContent(event.target.value);
                setEditError(null);
              }}
            />
            {editError && (
              <FeedbackBanner
                tone="error"
                message={editError}
                action={
                  editConflict ? (
                    <Button
                      type="button"
                      variant="outline"
                      size="sm"
                      onClick={() => {
                        setEditConflict(false);
                        setEditError(null);
                        onRetry();
                      }}
                    >
                      Tải lại danh sách
                    </Button>
                  ) : undefined
                }
              />
            )}
            <div className="flex flex-wrap items-center gap-2">
              <Button
                type="submit"
                variant="primary"
                size="sm"
                className="min-h-10"
                isLoading={isSavingEdit}
                loadingLabel="Đang lưu..."
              >
                Lưu chỉnh sửa
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-10"
                disabled={isSavingEdit}
                onClick={() => {
                  setEditingComment(null);
                  setEditContent("");
                  setEditError(null);
                  setEditConflict(false);
                }}
              >
                Hủy
              </Button>
            </div>
          </form>
        ) : (
          <p className="mt-2.5 whitespace-pre-line text-sm leading-relaxed text-text-primary">
            {item.content ?? ""}
          </p>
        )}

        {isReplying && !placeholder && (
          <form
            onSubmit={(event) => handleReplySubmit(event, item.id)}
            className="mt-3 space-y-2.5 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3.5"
          >
            <label
              htmlFor={`reply-input-${item.id}`}
              className="block text-xs font-semibold text-text-primary"
            >
              Trả lời {authorName} (cấp 1)
            </label>
            <Textarea
              id={`reply-input-${item.id}`}
              rows={2}
              value={replyContent}
              maxLength={MAX_COMMENT_LENGTH}
              invalid={Boolean(replyError)}
              disabled={isSubmittingReply}
              placeholder="Viết phản hồi của bạn (tối đa 1000 ký tự, không HTML)..."
              onChange={(event) => {
                setReplyContent(event.target.value);
                setReplyError(null);
              }}
            />
            {replyError && (
              <p role="alert" className="text-xs font-medium text-danger-ink">
                {replyError}
              </p>
            )}
            <div className="flex flex-wrap items-center gap-2">
              <Button
                type="submit"
                variant="primary"
                size="sm"
                className="min-h-10"
                isLoading={isSubmittingReply}
                loadingLabel="Đang gửi..."
              >
                Gửi phản hồi
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                className="min-h-10"
                disabled={isSubmittingReply}
                onClick={() => {
                  setReplyingToId(null);
                  setReplyContent("");
                  setReplyError(null);
                }}
              >
                Hủy
              </Button>
            </div>
          </form>
        )}

        {!isReply && Array.isArray(item.replies) && item.replies.length > 0 && (
          <div className="mt-4 space-y-2.5 border-l-2 border-sage/35 pl-3.5 sm:pl-4">
            {item.replies.map((reply) => renderSingleComment(reply, true))}
          </div>
        )}
      </article>
    );
  };

  const totalPages = meta?.totalPages ?? 0;

  return (
    <Card variant="surface">
      <CardContent className="space-y-5 p-5 sm:p-6">
        <div className="flex flex-wrap items-end justify-between gap-4 border-b border-border pb-4">
          <div>
            <p className="text-xs font-semibold uppercase tracking-wide text-sage-ink">
              {eyebrow}
            </p>
            <Heading as="h2" variant="h2" className="mt-1">
              {heading}
              {typeof meta?.totalElements === "number"
                ? ` (${meta.totalElements})`
                : ""}
            </Heading>
            {description && (
              <Text variant="body-sm" muted className="mt-1 text-text-muted">
                {description}
              </Text>
            )}
          </div>

          <div className="w-44">
            <Select
              aria-label="Sắp xếp bình luận"
              value={sort}
              onChange={(event) =>
                onSortChange(event.target.value as CommentSortOption)
              }
              options={[
                { value: "createdAt,desc", label: "Mới nhất trước" },
                { value: "createdAt,asc", label: "Cũ nhất trước" },
              ]}
            />
          </div>
        </div>

        {actionBanner && (
          <FeedbackBanner
            tone={actionBanner.tone}
            message={actionBanner.message}
          />
        )}

        {currentUser ? (
          <form onSubmit={handleRootSubmit} className="space-y-2.5" noValidate>
            <div className="flex items-center justify-between gap-2">
              <label
                htmlFor="root-comment-textarea"
                className="text-sm font-medium text-text-primary"
              >
                Viết bình luận mới
              </label>
              <span className="text-xs text-text-muted tabular-nums">
                {rootContent.length}/{MAX_COMMENT_LENGTH}
              </span>
            </div>
            <Textarea
              id="root-comment-textarea"
              rows={3}
              value={rootContent}
              maxLength={MAX_COMMENT_LENGTH}
              invalid={Boolean(rootError)}
              disabled={isCreatingRoot}
              placeholder="Đặt câu hỏi hoặc chia sẻ kinh nghiệm thực hiện (tối đa 1000 ký tự, không HTML)..."
              onChange={(event) => {
                setRootContent(event.target.value);
                setRootError(null);
              }}
            />
            {rootError && (
              <p role="alert" className="text-xs font-medium text-danger-ink">
                {rootError}
              </p>
            )}
            <div className="flex justify-end">
              <Button
                type="submit"
                variant="primary"
                className="min-h-11"
                isLoading={isCreatingRoot}
                loadingLabel="Đang đăng..."
              >
                Gửi bình luận
              </Button>
            </div>
          </form>
        ) : (
          <FeedbackBanner
            tone="info"
            title="Đăng nhập để tham gia thảo luận"
            message="Khách vãng lai có thể đọc toàn bộ bình luận công khai. Hãy đăng nhập để đặt câu hỏi hoặc trả lời."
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
        )}

        {isLoading ? (
          <div aria-busy="true" className="space-y-3">
            {[1, 2].map((idx) => (
              <div
                key={idx}
                className="space-y-2 rounded-[var(--radius-card)] border border-border p-4"
              >
                <Skeleton className="h-5 w-44" />
                <Skeleton className="h-4 w-full" />
                <Skeleton className="h-4 w-2/3" />
              </div>
            ))}
          </div>
        ) : isError ? (
          <ErrorState
            title="Không tải được bình luận"
            message={getUserFriendlyErrorMessage(error)}
            action={
              <Button
                type="button"
                variant="outline"
                size="sm"
                leftIcon={<RefreshCw className="h-4 w-4" aria-hidden="true" />}
                onClick={onRetry}
              >
                Thử lại
              </Button>
            }
          />
        ) : comments.length === 0 ? (
          <EmptyState
            icon={<MessageSquare className="h-6 w-6" />}
            title="Chưa có bình luận nào"
            description="Hãy là người đầu tiên đặt câu hỏi hoặc chia sẻ kinh nghiệm nấu ăn của bạn."
          />
        ) : (
          <div className="space-y-3.5">
            {comments.map((comment) => renderSingleComment(comment, false))}
          </div>
        )}

        {totalPages > 1 && (
          <nav
            aria-label="Phân trang bình luận"
            className="flex items-center justify-between gap-3 border-t border-border pt-4"
          >
            <Button
              type="button"
              variant="outline"
              size="sm"
              className="min-h-11"
              disabled={page <= 0}
              leftIcon={<ChevronLeft className="h-4 w-4" aria-hidden="true" />}
              onClick={() => onPageChange(Math.max(0, page - 1))}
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
              onClick={() => onPageChange(page + 1)}
            >
              <span>Trang sau</span>
              <ChevronRight className="h-4 w-4" aria-hidden="true" />
            </Button>
          </nav>
        )}

        <ConfirmDialog
          isOpen={Boolean(deleteTarget)}
          title="Xóa bình luận?"
          description={
            deleteTarget?.hasReplies
              ? "Bình luận gốc này đang có phản hồi bên dưới. Khi xóa, nội dung và tên tác giả sẽ bị ẩn thành placeholder để giữ ngữ cảnh cho các phản hồi."
              : "Bình luận này sẽ bị xóa vĩnh viễn khỏi luồng thảo luận công khai."
          }
          confirmLabel="Xác nhận xóa"
          confirmLoadingLabel="Đang xóa..."
          tone="danger"
          isConfirming={isDeleting}
          onCancel={() => {
            if (!isDeleting) {
              setDeleteTarget(null);
            }
          }}
          onConfirm={() => void handleConfirmDelete()}
        />
      </CardContent>
    </Card>
  );
}
