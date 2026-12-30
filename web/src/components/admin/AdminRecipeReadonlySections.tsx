"use client";

import type { ReactNode } from "react";
import {
  Clock,
  Flame,
  Image as ImageIcon,
  Layers,
  ListChecks,
  ShieldAlert,
  Sparkles,
  Tag as TagIcon,
  User as UserIcon,
  Users,
} from "lucide-react";
import Link from "next/link";
import {
  AdminRecipeStatusBadges,
  formatAdminRecipeDateTime,
  getRecipeDifficultyLabel,
  getRecipeSourceLabel,
} from "@/components/admin/admin-recipe-ui";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Skeleton } from "@/components/ui/skeleton";
import type { AdminRecipeDetailResponse } from "@/features/admin/types";
import type { RecipeImageResponse } from "@/features/recipes/types";

export function resolveDetailEffectiveCoverImage(
  images: readonly RecipeImageResponse[],
): RecipeImageResponse | null {
  const sorted = [...images].sort((a, b) => a.sortOrder - b.sortOrder);
  return (
    sorted.find((img) => img.primary) ??
    sorted.find((img) => img.imageType === "COVER") ??
    sorted[0] ??
    null
  );
}

export function formatDurationSeconds(seconds: number | null): string | null {
  if (typeof seconds !== "number" || seconds < 0) {
    return null;
  }
  if (seconds < 60) {
    return `${seconds} giây`;
  }
  const mins = Math.floor(seconds / 60);
  const rem = seconds % 60;
  return rem === 0 ? `${mins} phút` : `${mins} phút ${rem} giây`;
}

export function AdminRecipeDetailSkeleton({
  label = "Đang tải chi tiết công thức",
}: {
  label?: string;
}) {
  return (
    <div className="space-y-6" aria-busy="true" aria-label={label}>
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div className="space-y-2">
          <Skeleton className="h-4 w-44" />
          <Skeleton className="h-9 w-80 max-w-full" />
        </div>
        <div className="flex gap-2">
          <Skeleton className="h-11 w-32" />
          <Skeleton className="h-11 w-32" />
        </div>
      </div>

      <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_320px]">
        <div className="space-y-6">
          <Skeleton className="h-64 w-full rounded-[var(--radius-panel)]" />
          <Skeleton className="h-52 w-full rounded-[var(--radius-panel)]" />
          <Skeleton className="h-56 w-full rounded-[var(--radius-panel)]" />
        </div>
        <div className="space-y-5">
          <Skeleton className="h-60 w-full rounded-[var(--radius-panel)]" />
          <Skeleton className="h-48 w-full rounded-[var(--radius-panel)]" />
        </div>
      </div>
    </div>
  );
}

export function AdminRecipeMainContent({
  recipe,
}: {
  recipe: AdminRecipeDetailResponse;
}) {
  const sortedIngredients = [...recipe.ingredients].sort(
    (a, b) => a.sortOrder - b.sortOrder,
  );
  const sortedSteps = [...recipe.cookingSteps].sort(
    (a, b) => a.stepNumber - b.stepNumber,
  );
  const sortedImages = [...recipe.images].sort(
    (a, b) => a.sortOrder - b.sortOrder,
  );
  const effectiveCover = resolveDetailEffectiveCoverImage(sortedImages);

  const stepImagesByStepNumber = new Map<number, RecipeImageResponse[]>();
  for (const img of sortedImages) {
    if (img.imageType === "STEP" && typeof img.stepNumber === "number") {
      const bucket = stepImagesByStepNumber.get(img.stepNumber) ?? [];
      bucket.push(img);
      stepImagesByStepNumber.set(img.stepNumber, bucket);
    }
  }

  const nutrition = recipe.nutrition;
  const hasNutritionData =
    nutrition !== null &&
    nutrition !== undefined &&
    (nutrition.calories !== null ||
      nutrition.proteinG !== null ||
      nutrition.carbsG !== null ||
      nutrition.fatG !== null ||
      nutrition.fiberG !== null ||
      nutrition.sugarG !== null ||
      nutrition.sodiumMg !== null ||
      Boolean(nutrition.servingUnit));

  return (
    <div className="min-w-0 space-y-6">
      {/* Overview + Cover + Quick Stats */}
      <Card>
        <CardContent className="space-y-5 p-5 sm:p-6">
          <div className="grid gap-5 md:grid-cols-[240px_minmax(0,1fr)] md:items-start">
            <div className="space-y-2">
              <CloudinaryImage
                src={effectiveCover?.imageUrl ?? null}
                alt={effectiveCover?.altText || recipe.title}
                aspectRatio="4/3"
                fallbackLabel="Chưa có ảnh đại diện"
                containerClassName="w-full"
              />
              {effectiveCover && (
                <p className="text-xs text-text-muted">
                  Ảnh đại diện hiệu lực:{" "}
                  <span className="font-medium text-text-primary">
                    {effectiveCover.primary
                      ? "Ảnh chính (Primary)"
                      : effectiveCover.imageType}
                  </span>
                </p>
              )}
            </div>

            <div className="min-w-0 space-y-4">
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
                <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2.5">
                  <p className="text-xs text-text-muted">Sơ chế</p>
                  <p className="mt-1 inline-flex items-center gap-1.5 font-semibold tabular-nums text-text-primary">
                    <Clock className="h-3.5 w-3.5 text-sage-ink" aria-hidden="true" />
                    <span>{recipe.prepTimeMinutes} phút</span>
                  </p>
                </div>
                <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2.5">
                  <p className="text-xs text-text-muted">Thời gian nấu</p>
                  <p className="mt-1 inline-flex items-center gap-1.5 font-semibold tabular-nums text-text-primary">
                    <Flame className="h-3.5 w-3.5 text-terracotta" aria-hidden="true" />
                    <span>{recipe.cookTimeMinutes} phút</span>
                  </p>
                </div>
                <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2.5">
                  <p className="text-xs text-text-muted">Tổng thời gian</p>
                  <p className="mt-1 font-semibold tabular-nums text-text-primary">
                    {recipe.totalTimeMinutes} phút
                  </p>
                </div>
                <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2.5">
                  <p className="text-xs text-text-muted">Khẩu phần</p>
                  <p className="mt-1 inline-flex items-center gap-1.5 font-semibold tabular-nums text-text-primary">
                    <Users className="h-3.5 w-3.5 text-sage-ink" aria-hidden="true" />
                    <span>{recipe.servings} phần</span>
                  </p>
                </div>
              </div>

              <dl className="grid gap-x-6 gap-y-2.5 text-sm sm:grid-cols-2">
                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wide text-text-secondary">
                    Danh mục
                  </dt>
                  <dd className="mt-0.5 font-medium text-text-primary">
                    {recipe.category ? (
                      <span>
                        {recipe.category.name}{" "}
                        <span className="font-mono text-xs text-text-muted">
                          ({recipe.category.code})
                        </span>
                      </span>
                    ) : (
                      "—"
                    )}
                  </dd>
                </div>
                <div>
                  <dt className="text-xs font-semibold uppercase tracking-wide text-text-secondary">
                    Độ khó
                  </dt>
                  <dd className="mt-0.5 font-medium text-text-primary">
                    {getRecipeDifficultyLabel(recipe.difficulty)}
                  </dd>
                </div>
                <div className="sm:col-span-2">
                  <dt className="text-xs font-semibold uppercase tracking-wide text-text-secondary">
                    Slug URL
                  </dt>
                  <dd className="mt-0.5 flex flex-wrap items-center gap-2 font-mono text-xs text-text-primary">
                    <span className="break-all">/recipes/{recipe.slug}</span>
                    {recipe.status === "PUBLISHED" && (
                      <Link
                        href={`/recipes/${encodeURIComponent(recipe.slug)}`}
                        className="font-sans text-xs font-semibold text-sage-ink underline underline-offset-2 hover:text-text-primary"
                      >
                        Xem trang công khai
                      </Link>
                    )}
                  </dd>
                </div>
              </dl>

              {recipe.tags.length > 0 && (
                <div className="flex flex-wrap items-center gap-1.5 pt-1">
                  <TagIcon
                    className="h-3.5 w-3.5 text-text-secondary"
                    aria-hidden="true"
                  />
                  {recipe.tags.map((tag) => (
                    <Badge key={tag.id} variant="neutral">
                      #{tag.name}
                    </Badge>
                  ))}
                </div>
              )}
            </div>
          </div>

          {recipe.description && (
            <div className="border-t border-border/70 pt-4">
              <h2 className="text-sm font-semibold uppercase tracking-wide text-text-secondary">
                Câu chuyện & Mô tả chi tiết
              </h2>
              <p className="mt-2 whitespace-pre-line text-sm leading-relaxed text-text-primary">
                {recipe.description}
              </p>
            </div>
          )}
        </CardContent>
      </Card>

      {/* Ingredients */}
      <Card>
        <CardContent className="space-y-4 p-5 sm:p-6">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 font-serif text-xl font-semibold text-text-primary">
              <Layers className="h-5 w-5 text-sage-ink" aria-hidden="true" />
              <span>Nguyên liệu</span>
            </h2>
            <Badge variant="outline">{sortedIngredients.length} mục</Badge>
          </div>

          {sortedIngredients.length === 0 ? (
            <p className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-4 py-6 text-center text-sm text-text-muted">
              Công thức chưa có danh sách nguyên liệu.
            </p>
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full min-w-[520px] border-collapse text-left text-sm">
                <thead>
                  <tr className="border-b border-border text-xs font-semibold uppercase tracking-wide text-text-secondary">
                    <th className="py-2.5 pr-3">#</th>
                    <th className="py-2.5 pr-3">Nguyên liệu</th>
                    <th className="py-2.5 pr-3">Nhóm</th>
                    <th className="py-2.5 pr-3">Định lượng</th>
                    <th className="py-2.5">Sơ chế & Nguồn</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border/70">
                  {sortedIngredients.map((item, idx) => (
                    <tr key={item.id}>
                      <td className="py-3 pr-3 font-mono text-xs tabular-nums text-text-muted">
                        {idx + 1}
                      </td>
                      <td className="py-3 pr-3">
                        <div className="font-semibold text-text-primary">
                          {item.ingredientName}
                          {item.optional && (
                            <Badge variant="outline" className="ml-2">
                              Tùy chọn
                            </Badge>
                          )}
                        </div>
                      </td>
                      <td className="py-3 pr-3 text-text-muted">
                        {item.groupName || "—"}
                      </td>
                      <td className="py-3 pr-3 font-medium tabular-nums text-text-primary">
                        {[
                          item.quantity !== null && item.quantity !== undefined
                            ? String(item.quantity)
                            : "",
                          item.unit ?? "",
                        ]
                          .filter(Boolean)
                          .join(" ") || "Vừa đủ"}
                      </td>
                      <td className="py-3">
                        <div className="flex flex-wrap items-center gap-2">
                          <Badge variant={item.ingredientId ? "sage" : "neutral"}>
                            {item.ingredientId ? "Từ điển chuẩn" : "Nhập tự do"}
                          </Badge>
                          {item.preparationNote && (
                            <span className="text-xs text-text-muted">
                              {item.preparationNote}
                            </span>
                          )}
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </CardContent>
      </Card>

      {/* Cooking Steps */}
      <Card>
        <CardContent className="space-y-4 p-5 sm:p-6">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 font-serif text-xl font-semibold text-text-primary">
              <ListChecks className="h-5 w-5 text-sage-ink" aria-hidden="true" />
              <span>Các bước thực hiện</span>
            </h2>
            <Badge variant="outline">{sortedSteps.length} bước</Badge>
          </div>

          {sortedSteps.length === 0 ? (
            <p className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-4 py-6 text-center text-sm text-text-muted">
              Công thức chưa có bước hướng dẫn nấu.
            </p>
          ) : (
            <ol className="space-y-4">
              {sortedSteps.map((step) => {
                const attachedImages =
                  stepImagesByStepNumber.get(step.stepNumber) ?? [];
                const formattedDuration = formatDurationSeconds(
                  step.durationSeconds,
                );
                return (
                  <li
                    key={step.id}
                    className="rounded-[var(--radius-control)] border border-border bg-surface-tint/60 p-4"
                  >
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div className="flex flex-wrap items-center gap-2">
                        <span className="inline-flex h-7 min-w-7 items-center justify-center rounded-full bg-sage-tint px-2.5 text-xs font-bold tabular-nums text-sage-ink">
                          Bước {step.stepNumber}
                        </span>
                        {step.title && (
                          <h3 className="text-sm font-semibold text-text-primary">
                            {step.title}
                          </h3>
                        )}
                      </div>
                      {formattedDuration && (
                        <span className="inline-flex items-center gap-1 text-xs font-medium tabular-nums text-text-muted">
                          <Clock className="h-3.5 w-3.5" aria-hidden="true" />
                          {formattedDuration}
                        </span>
                      )}
                    </div>

                    <p className="mt-2.5 whitespace-pre-line text-sm leading-relaxed text-text-primary">
                      {step.instruction}
                    </p>

                    {step.tip && (
                      <div className="mt-3 rounded-[var(--radius-control)] border border-butter/70 bg-butter-tint/70 px-3 py-2 text-xs leading-relaxed text-on-butter">
                        <span className="font-semibold">Mẹo thực hiện: </span>
                        {step.tip}
                      </div>
                    )}

                    {attachedImages.length > 0 && (
                      <div className="mt-3 grid gap-3 sm:grid-cols-2">
                        {attachedImages.map((img) => (
                          <div
                            key={img.id}
                            className="overflow-hidden rounded-[var(--radius-control)] border border-border bg-surface"
                          >
                            <CloudinaryImage
                              src={img.imageUrl}
                              alt={
                                img.altText ||
                                `Ảnh minh họa bước ${step.stepNumber}`
                              }
                              aspectRatio="16/9"
                              fallbackLabel="Không tải được ảnh bước"
                            />
                            {img.altText && (
                              <p className="px-2.5 py-1.5 text-xs text-text-muted">
                                {img.altText}
                              </p>
                            )}
                          </div>
                        ))}
                      </div>
                    )}
                  </li>
                );
              })}
            </ol>
          )}
        </CardContent>
      </Card>

      {/* Media Images */}
      <Card>
        <CardContent className="space-y-4 p-5 sm:p-6">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 font-serif text-xl font-semibold text-text-primary">
              <ImageIcon className="h-5 w-5 text-sage-ink" aria-hidden="true" />
              <span>Thư viện hình ảnh</span>
            </h2>
            <Badge variant="outline">{sortedImages.length} ảnh</Badge>
          </div>

          {sortedImages.length === 0 ? (
            <p className="rounded-[var(--radius-control)] border border-dashed border-border bg-surface-tint px-4 py-6 text-center text-sm text-text-muted">
              Công thức chưa có hình ảnh đính kèm.
            </p>
          ) : (
            <div className="grid gap-4 sm:grid-cols-2">
              {sortedImages.map((img) => {
                const isEffectiveCover = effectiveCover?.id === img.id;
                return (
                  <div
                    key={img.id}
                    className="flex flex-col overflow-hidden rounded-[var(--radius-control)] border border-border bg-surface-tint/40"
                  >
                    <CloudinaryImage
                      src={img.imageUrl}
                      alt={img.altText || recipe.title}
                      aspectRatio="4/3"
                      fallbackLabel="Ảnh công thức"
                    />
                    <div className="space-y-1.5 p-3 text-xs">
                      <div className="flex flex-wrap items-center gap-1.5">
                        <Badge variant="outline">{img.imageType}</Badge>
                        {img.primary && <Badge variant="sage">Primary</Badge>}
                        {isEffectiveCover && (
                          <Badge variant="butter">Ảnh bìa hiệu lực</Badge>
                        )}
                        {img.imageType === "STEP" &&
                          typeof img.stepNumber === "number" && (
                            <Badge variant="neutral">
                              Bước {img.stepNumber}
                            </Badge>
                          )}
                        <span className="ml-auto font-mono text-text-muted">
                          Thứ tự #{img.sortOrder}
                        </span>
                      </div>
                      <p className="text-text-primary">
                        {img.altText || "Chưa có mô tả thay thế (alt text)."}
                      </p>
                      <p className="truncate font-mono text-[11px] text-text-muted">
                        {img.cloudinaryPublicId}
                      </p>
                    </div>
                  </div>
                );
              })}
            </div>
          )}
        </CardContent>
      </Card>

      {/* Nutrition */}
      <Card>
        <CardContent className="space-y-4 p-5 sm:p-6">
          <div className="flex flex-wrap items-center justify-between gap-2">
            <h2 className="flex items-center gap-2 font-serif text-xl font-semibold text-text-primary">
              <Sparkles className="h-5 w-5 text-sage-ink" aria-hidden="true" />
              <span>Thông tin dinh dưỡng</span>
            </h2>
            {nutrition?.servingUnit && (
              <Badge variant="outline">Theo: {nutrition.servingUnit}</Badge>
            )}
          </div>

          {!hasNutritionData || !nutrition ? (
            <p className="text-sm text-text-muted">
              Chưa có thông tin dinh dưỡng cho công thức này.
            </p>
          ) : (
            <dl className="grid grid-cols-2 gap-3 sm:grid-cols-4">
              {[
                ["Calories", nutrition.calories, "kcal"],
                ["Chất đạm", nutrition.proteinG, "g"],
                ["Tinh bột", nutrition.carbsG, "g"],
                ["Chất béo", nutrition.fatG, "g"],
                ["Chất xơ", nutrition.fiberG, "g"],
                ["Đường", nutrition.sugarG, "g"],
                ["Natri", nutrition.sodiumMg, "mg"],
              ].map(([label, value, unit]) => (
                <div
                  key={String(label)}
                  className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3 py-2.5"
                >
                  <dt className="text-xs text-text-muted">{label}</dt>
                  <dd className="mt-1 font-semibold tabular-nums text-text-primary">
                    {value !== null && value !== undefined
                      ? `${value} ${unit}`
                      : "—"}
                  </dd>
                </div>
              ))}
            </dl>
          )}
        </CardContent>
      </Card>
    </div>
  );
}

export function AdminRecipeMetadataSidebar({
  recipe,
  etagSlot,
  extraFooterSlot,
}: {
  recipe: AdminRecipeDetailResponse;
  etagSlot?: ReactNode;
  extraFooterSlot?: ReactNode;
}) {
  return (
    <aside className="space-y-5 lg:sticky lg:top-20">
      <Card>
        <CardContent className="space-y-4 p-5">
          <div className="flex items-center justify-between gap-2">
            <h2 className="font-serif text-lg font-semibold text-text-primary">
              Trạng thái & Phiên bản
            </h2>
            <AdminRecipeStatusBadges status={recipe.status} />
          </div>

          <div className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-3.5 py-2.5">
            <div className="flex items-center justify-between text-xs">
              <span className="font-semibold text-text-secondary">
                version (PUT)
              </span>
              <span className="font-mono font-bold tabular-nums text-text-primary">
                v{recipe.version}
              </span>
            </div>
            <p className="mt-1 text-[11px] leading-relaxed text-text-muted">
              Trường JSON kiểm soát xung đột đồng thời (409) khi lưu chỉnh sửa,
              độc lập với HTTP ETag kiểm duyệt.
            </p>
          </div>

          {etagSlot}

          <dl className="space-y-2.5 text-xs">
            <div className="flex items-start justify-between gap-3">
              <dt className="text-text-muted">Ngày tạo</dt>
              <dd className="text-right font-medium tabular-nums text-text-primary">
                {formatAdminRecipeDateTime(recipe.createdAt)}
              </dd>
            </div>
            <div className="flex items-start justify-between gap-3">
              <dt className="text-text-muted">Cập nhật cuối</dt>
              <dd className="text-right font-medium tabular-nums text-text-primary">
                {formatAdminRecipeDateTime(recipe.updatedAt)}
              </dd>
            </div>
            <div className="flex items-start justify-between gap-3">
              <dt className="text-text-muted">Xuất bản</dt>
              <dd className="text-right font-medium tabular-nums text-text-primary">
                {formatAdminRecipeDateTime(recipe.publishedAt)}
              </dd>
            </div>
            <div className="flex items-start justify-between gap-3">
              <dt className="text-text-muted">Lưu trữ</dt>
              <dd className="text-right font-medium tabular-nums text-text-primary">
                {formatAdminRecipeDateTime(recipe.archivedAt)}
              </dd>
            </div>
            <div className="flex items-start justify-between gap-3">
              <dt className="text-text-muted">Thời điểm duyệt</dt>
              <dd className="text-right font-medium tabular-nums text-text-primary">
                {formatAdminRecipeDateTime(recipe.reviewedAt)}
              </dd>
            </div>
          </dl>
        </CardContent>
      </Card>

      <Card>
        <CardContent className="space-y-4 p-5">
          <h2 className="flex items-center gap-2 font-serif text-lg font-semibold text-text-primary">
            <UserIcon className="h-4.5 w-4.5 text-sage-ink" aria-hidden="true" />
            <span>Tác giả & Kiểm duyệt</span>
          </h2>

          <div className="space-y-3 text-sm">
            <div>
              <p className="text-xs font-semibold uppercase tracking-wide text-text-secondary">
                Tác giả
              </p>
              {recipe.author ? (
                <div className="mt-1 space-y-1">
                  <p className="font-semibold text-text-primary">
                    {recipe.author.fullName}
                  </p>
                  {recipe.author.username && (
                    <p className="font-mono text-xs text-text-muted">
                      @{recipe.author.username}
                    </p>
                  )}
                  <Link
                    href={`/admin/recipes?authorId=${encodeURIComponent(
                      recipe.author.id,
                    )}`}
                    className="mt-1 inline-flex min-h-11 items-center text-xs font-semibold text-sage-ink underline underline-offset-2 hover:text-text-primary"
                  >
                    Công thức cùng tác giả
                  </Link>
                </div>
              ) : (
                <p className="mt-1 text-text-muted">—</p>
              )}
            </div>

            <div className="border-t border-border/70 pt-3">
              <p className="text-xs font-semibold uppercase tracking-wide text-text-secondary">
                Người kiểm duyệt
              </p>
              {recipe.reviewedBy ? (
                <div className="mt-1 space-y-0.5">
                  <p className="font-medium text-text-primary">
                    {recipe.reviewedBy.fullName}
                  </p>
                  {recipe.reviewedBy.username && (
                    <p className="font-mono text-xs text-text-muted">
                      @{recipe.reviewedBy.username}
                    </p>
                  )}
                </div>
              ) : (
                <p className="mt-1 text-xs text-text-muted">
                  Chưa ghi nhận người duyệt
                </p>
              )}
            </div>

            {recipe.rejectionReason && (
              <div className="rounded-[var(--radius-control)] border border-danger/25 bg-danger-tint px-3 py-2.5 text-xs text-danger-ink">
                <p className="flex items-center gap-1.5 font-semibold">
                  <ShieldAlert className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                  <span>Lý do từ chối gần nhất</span>
                </p>
                <p className="mt-1 leading-relaxed">{recipe.rejectionReason}</p>
              </div>
            )}

            <div className="border-t border-border/70 pt-3">
              <p className="text-xs text-text-muted">
                Nguồn tạo:{" "}
                <span className="font-semibold text-text-primary">
                  {getRecipeSourceLabel(recipe.sourceType)}
                </span>
              </p>
            </div>
          </div>
        </CardContent>
      </Card>

      {extraFooterSlot}
    </aside>
  );
}
