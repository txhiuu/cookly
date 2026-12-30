"use client";

import {
  Archive,
  ArchiveRestore,
  ArrowLeft,
  ClipboardCheck,
  Edit3,
  History,
} from "lucide-react";
import Link from "next/link";
import { useRef, useState } from "react";
import { useAdminSession } from "@/components/admin/AdminAccessGate";
import {
  AdminRecipeDetailSkeleton,
  AdminRecipeMainContent,
  AdminRecipeMetadataSidebar,
} from "@/components/admin/AdminRecipeReadonlySections";
import {
  AdminRecipeStatusBadges,
  getRecipeSourceLabel,
  useAccessibleAnnouncer,
} from "@/components/admin/admin-recipe-ui";
import { ConfirmDialog } from "@/components/admin/ConfirmDialog";
import { Badge } from "@/components/ui/badge";
import { Button, buttonVariants } from "@/components/ui/button";
import { ErrorState } from "@/components/ui/error-state";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { useToast } from "@/components/ui/toast";
import {
  mapAdminRecipeError,
  type MappedAdminRecipeError,
} from "@/features/admin/admin-recipes-api";
import type { AdminRecipeDetailResponse } from "@/features/admin/types";
import {
  useAdminRecipeDetailQuery,
  useArchiveAdminRecipeMutation,
  useUnarchiveAdminRecipeMutation,
} from "@/features/admin/use-admin-recipes-query";
import { cn } from "@/lib/cn";

type DetailLifecycleModal = "archive" | "unarchive" | null;

export interface AdminRecipeDetailViewProps {
  recipeId: string;
}

export function AdminRecipeDetailView({ recipeId }: AdminRecipeDetailViewProps) {
  const { user, reportBackendForbidden } = useAdminSession();
  const { pushToast } = useToast();
  const { announcement, announce, hasSharedLiveRegion } =
    useAccessibleAnnouncer();

  const [lifecycleModal, setLifecycleModal] =
    useState<DetailLifecycleModal>(null);
  const [actionError, setActionError] = useState<MappedAdminRecipeError | null>(
    null,
  );
  const [dialogError, setDialogError] = useState<MappedAdminRecipeError | null>(
    null,
  );
  const modalTriggerRef = useRef<HTMLButtonElement | null>(null);

  const detailQuery = useAdminRecipeDetailQuery({
    userId: user.id,
    recipeId,
    enabled: Boolean(recipeId),
    onForbidden: reportBackendForbidden,
  });

  const archiveMutation = useArchiveAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const unarchiveMutation = useUnarchiveAdminRecipeMutation({
    userId: user.id,
    onForbidden: reportBackendForbidden,
  });

  const isMutating = archiveMutation.isPending || unarchiveMutation.isPending;

  async function handleConfirmLifecycle() {
    const recipe = detailQuery.data;
    if (!recipe || !lifecycleModal) {
      return;
    }

    setDialogError(null);
    setActionError(null);

    try {
      let updated: AdminRecipeDetailResponse;
      if (lifecycleModal === "archive") {
        updated = await archiveMutation.mutateAsync(recipe.id);
        const msg = `Đã lưu trữ công thức "${updated.title}".`;
        pushToast({
          tone: "success",
          title: "Lưu trữ thành công",
          message: msg,
        });
        announce(msg);
      } else {
        updated = await unarchiveMutation.mutateAsync(recipe.id);
        const msg = `Đã bỏ lưu trữ công thức "${updated.title}" về Bản nháp (DRAFT).`;
        pushToast({
          tone: "success",
          title: "Đã chuyển về Bản nháp",
          message: msg,
        });
        announce(msg);
      }
      setLifecycleModal(null);
    } catch (error) {
      const mapped = mapAdminRecipeError(error);
      if (mapped.kind === "FORBIDDEN") {
        setLifecycleModal(null);
        return;
      }
      setDialogError(mapped);
    }
  }

  if (detailQuery.isPending) {
    return <AdminRecipeDetailSkeleton />;
  }

  if (detailQuery.isError) {
    const mapped = mapAdminRecipeError(detailQuery.error);
    if (mapped.kind === "NOT_FOUND") {
      return (
        <div className="space-y-4">
          <ErrorState
            title="Không tìm thấy công thức"
            message={`${mapped.message} Nếu công thức đã bị xóa mềm, bạn có thể bật "Hiện cả công thức đã xóa mềm" ở trang danh sách để kiểm tra và khôi phục về Bản nháp.`}
            action={
              <Link
                href="/admin/recipes"
                className={cn(
                  buttonVariants({ variant: "primary", size: "md" }),
                  "min-h-11",
                )}
              >
                <ArrowLeft className="h-4 w-4" aria-hidden="true" />
                <span>Quay lại Danh sách công thức</span>
              </Link>
            }
          />
        </div>
      );
    }

    return (
      <ErrorState
        title={mapped.title}
        message={mapped.message}
        onRetry={() => {
          void detailQuery.refetch();
        }}
        action={
          <Link
            href="/admin/recipes"
            className={cn(
              buttonVariants({ variant: "outline", size: "md" }),
              "min-h-11",
            )}
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại danh sách</span>
          </Link>
        }
      />
    );
  }

  const recipe = detailQuery.data;
  if (!recipe) {
    return null;
  }

  return (
    <div className="space-y-6">
      {!hasSharedLiveRegion && (
        <div
          id="announce"
          role="status"
          aria-live="polite"
          aria-atomic="true"
          className="sr-only"
        >
          {announcement}
        </div>
      )}

      {/* Top Breadcrumb + Title + Action Bar */}
      <div className="flex flex-col gap-4 border-b border-border/80 pb-5 lg:flex-row lg:items-start lg:justify-between">
        <div className="min-w-0 space-y-2">
          <Link
            href="/admin/recipes"
            className="inline-flex min-h-11 items-center gap-1.5 rounded-[var(--radius-control)] px-2 text-sm font-medium text-text-muted transition-colors hover:bg-surface-tint hover:text-text-primary focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
          >
            <ArrowLeft className="h-4 w-4" aria-hidden="true" />
            <span>Quay lại Danh sách công thức</span>
          </Link>

          <div className="flex flex-wrap items-center gap-2.5">
            <span className="rounded-[var(--radius-pill)] border border-border bg-surface-tint px-2.5 py-1 font-mono text-xs font-semibold text-text-primary">
              {recipe.recipeCode}
            </span>
            <AdminRecipeStatusBadges status={recipe.status} />
            <Badge variant="outline">
              {getRecipeSourceLabel(recipe.sourceType)}
            </Badge>
          </div>

          <h1 className="typo-h2 break-words text-text-primary">
            {recipe.title}
          </h1>

          {recipe.summary && (
            <p className="max-w-3xl text-sm leading-relaxed text-text-muted">
              {recipe.summary}
            </p>
          )}
        </div>

        <div className="flex shrink-0 flex-wrap items-center gap-2.5">
          <Link
            href={`/admin/recipes/${recipe.id}/history`}
            className={cn(
              buttonVariants({ variant: "outline", size: "md" }),
              "min-h-11",
            )}
          >
            <History className="h-4 w-4" aria-hidden="true" />
            <span>Lịch sử kiểm duyệt</span>
          </Link>

          {recipe.status === "PENDING_REVIEW" && (
            <Link
              href={`/admin/recipes/review/${recipe.id}`}
              className={cn(
                buttonVariants({ variant: "primary", size: "md" }),
                "min-h-11",
              )}
            >
              <ClipboardCheck className="h-4 w-4" aria-hidden="true" />
              <span>Kiểm duyệt</span>
            </Link>
          )}

          {recipe.status === "PUBLISHED" && (
            <Button
              type="button"
              variant="outline"
              size="md"
              className="min-h-11"
              leftIcon={<Archive className="h-4 w-4" />}
              onClick={(event) => {
                modalTriggerRef.current = event.currentTarget;
                setDialogError(null);
                setLifecycleModal("archive");
              }}
            >
              Lưu trữ
            </Button>
          )}

          {recipe.status === "ARCHIVED" && (
            <Button
              type="button"
              variant="secondary"
              size="md"
              className="min-h-11"
              leftIcon={<ArchiveRestore className="h-4 w-4" />}
              onClick={(event) => {
                modalTriggerRef.current = event.currentTarget;
                setDialogError(null);
                setLifecycleModal("unarchive");
              }}
            >
              Bỏ lưu trữ về Bản nháp
            </Button>
          )}

          <Link
            href={`/admin/recipes/${recipe.id}/edit`}
            className={cn(
              buttonVariants({
                variant: recipe.status === "PENDING_REVIEW" ? "outline" : "primary",
                size: "md",
              }),
              "min-h-11",
            )}
          >
            <Edit3 className="h-4 w-4" aria-hidden="true" />
            <span>Chỉnh sửa công thức</span>
          </Link>
        </div>
      </div>

      {/* Contextual Status Notices */}
      {actionError && (
        <FeedbackBanner
          tone="error"
          title={actionError.title}
          message={actionError.message}
        />
      )}

      {recipe.status === "PUBLISHED" && (
        <FeedbackBanner
          tone="info"
          title="Công thức đang hiển thị công khai (PUBLISHED)"
          message="Mọi cập nhật nội dung khi chỉnh sửa công thức này sẽ có hiệu lực công khai ngay lập tức và vẫn giữ trạng thái Đã xuất bản."
        />
      )}

      {recipe.status === "REJECTED" && (
        <FeedbackBanner
          tone="warning"
          title="Công thức đã bị từ chối"
          message={
            recipe.rejectionReason
              ? `Lý do từ chối: "${recipe.rejectionReason}"${
                  recipe.reviewedBy?.fullName
                    ? ` (Người duyệt: ${recipe.reviewedBy.fullName})`
                    : ""
                }`
              : "Công thức đang ở trạng thái Từ chối. Bạn có thể chỉnh sửa lại nội dung công thức."
          }
        />
      )}

      {recipe.status === "ARCHIVED" && (
        <FeedbackBanner
          tone="info"
          title="Công thức đang được lưu trữ (ARCHIVED)"
          message="Công thức này hiện không hiển thị trên trang công khai. Sử dụng 'Bỏ lưu trữ về Bản nháp' để đưa về trạng thái DRAFT trước khi biên tập tiếp."
        />
      )}

      {/* Main Content + Right Metadata Sidebar */}
      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_320px] lg:items-start">
        <AdminRecipeMainContent recipe={recipe} />
        <AdminRecipeMetadataSidebar recipe={recipe} />
      </div>

      {/* Archive / Unarchive Lifecycle Confirmation */}
      <ConfirmDialog
        isOpen={lifecycleModal !== null}
        title={
          lifecycleModal === "archive"
            ? "Lưu trữ công thức đang xuất bản?"
            : "Bỏ lưu trữ về Bản nháp?"
        }
        description={
          lifecycleModal === "archive"
            ? `Công thức "${recipe.title}" (${recipe.recipeCode}) sẽ chuyển sang trạng thái ARCHIVED và ngừng hiển thị trên trang công khai.`
            : `Công thức "${recipe.title}" (${recipe.recipeCode}) sẽ chuyển từ ARCHIVED về trạng thái DRAFT (Bản nháp).`
        }
        confirmLabel={
          lifecycleModal === "archive"
            ? "Xác nhận lưu trữ"
            : "Chuyển về Bản nháp"
        }
        tone="warning"
        isConfirming={isMutating}
        returnFocusRef={modalTriggerRef}
        onCancel={() => {
          if (!isMutating) {
            setLifecycleModal(null);
            setDialogError(null);
          }
        }}
        onConfirm={() => {
          void handleConfirmLifecycle();
        }}
      >
        {dialogError && (
          <FeedbackBanner
            tone="error"
            title={dialogError.title}
            message={dialogError.message}
          />
        )}
      </ConfirmDialog>
    </div>
  );
}
