import {
  ArrowLeft,
  CalendarDays,
  ChevronRight,
  Clock,
  Flame,
  Hourglass,
  MessageSquareHeart,
  Timer,
  Users,
} from "lucide-react";
import Link from "next/link";
import { RecipeFavoriteButton } from "@/components/favorites/RecipeFavoriteButton";
import { RecipeDetailCommunityPanel } from "@/components/interactions/RecipeDetailCommunityPanel";
import { ReportTargetButton } from "@/components/moderation/ReportTargetButton";
import { Badge, StatusBadge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Container } from "@/components/ui/container";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import {
  formatNumericMetric,
  hasRenderableNutrition,
  resolveRecipeMedia,
} from "@/features/recipes/recipe-detail-helpers";
import {
  buildExploreHref,
} from "@/features/recipes/recipe-directory-params";
import { buildRecipeCookingModeHref } from "@/features/recipes/recipe-detail-helpers";
import type { PublicRecipeDetail } from "@/features/recipes/types";
import { RecipeCookingExperience } from "./RecipeCookingExperience";

function formatPublishedDateVi(isoDate: string | null): string | null {
  if (!isoDate) {
    return null;
  }
  const parsed = new Date(isoDate);
  if (Number.isNaN(parsed.getTime())) {
    return null;
  }
  return new Intl.DateTimeFormat("vi-VN", {
    day: "2-digit",
    month: "2-digit",
    year: "numeric",
    timeZone: "Asia/Ho_Chi_Minh",
  }).format(parsed);
}

function getInitials(fullName: string): string {
  const parts = fullName.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return "CK";
  }
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function RecipeDetailSkeleton() {
  return (
    <div
      aria-busy="true"
      aria-label="Đang tải chi tiết công thức"
      className="py-8 sm:py-12"
    >
      <Container className="space-y-8">
        <Skeleton className="h-5 w-72 max-w-full" />

        <div className="grid items-center gap-8 rounded-[var(--radius-panel)] border border-border bg-surface p-6 lg:grid-cols-12">
          <div className="space-y-4 lg:col-span-6">
            <Skeleton rounded="full" className="h-6 w-36" />
            <Skeleton className="h-11 w-4/5" />
            <Skeleton className="h-5 w-full" />
            <Skeleton className="h-5 w-2/3" />
            <div className="grid grid-cols-2 gap-3 pt-3 sm:grid-cols-4">
              <Skeleton className="h-16 w-full" />
              <Skeleton className="h-16 w-full" />
              <Skeleton className="h-16 w-full" />
              <Skeleton className="h-16 w-full" />
            </div>
          </div>
          <div className="lg:col-span-6">
            <Skeleton rounded="lg" className="aspect-4/3 w-full" />
          </div>
        </div>

        <div className="grid gap-8 lg:grid-cols-12">
          <div className="space-y-4 lg:col-span-4">
            <Skeleton rounded="lg" className="h-72 w-full" />
          </div>
          <div className="space-y-4 lg:col-span-8">
            <Skeleton rounded="lg" className="h-44 w-full" />
            <Skeleton rounded="lg" className="h-56 w-full" />
          </div>
        </div>
      </Container>
    </div>
  );
}

export interface RecipeDetailViewProps {
  recipe: PublicRecipeDetail;
}

export function RecipeDetailView({ recipe }: RecipeDetailViewProps) {
  const { heroImage, galleryImages } = resolveRecipeMedia(recipe.images);
  const caloriesText = hasRenderableNutrition(recipe.nutrition)
    ? formatNumericMetric(recipe.nutrition.calories)
    : null;
  const publishedDateLabel = formatPublishedDateVi(recipe.publishedAt);
  const displayTotalMinutes =
    recipe.totalTimeMinutes > 0
      ? recipe.totalTimeMinutes
      : recipe.prepTimeMinutes + recipe.cookTimeMinutes;
  const cookingModeHref = buildRecipeCookingModeHref(recipe.slug);

  return (
    <article className="pb-14 sm:pb-18">
      {/* Breadcrumb Bar */}
      <div className="border-b border-border bg-surface-tint py-3.5">
        <Container className="flex flex-wrap items-center justify-between gap-3">
          <nav
            aria-label="Đường dẫn trang"
            className="flex min-w-0 flex-wrap items-center gap-1.5 text-xs sm:text-sm"
          >
            <Link
              href="/"
              className="font-medium text-text-muted transition-colors hover:text-sage-ink"
            >
              Trang chủ
            </Link>
            <ChevronRight
              className="h-3.5 w-3.5 shrink-0 text-text-secondary"
              aria-hidden="true"
            />
            <Link
              href="/explore"
              className="font-medium text-text-muted transition-colors hover:text-sage-ink"
            >
              Khám phá công thức
            </Link>
            <ChevronRight
              className="h-3.5 w-3.5 shrink-0 text-text-secondary"
              aria-hidden="true"
            />
            <span
              aria-current="page"
              className="truncate font-semibold text-text-primary"
            >
              {recipe.title}
            </span>
          </nav>

          <Link
            href="/explore"
            className="inline-flex items-center gap-1.5 text-xs font-semibold text-sage-ink transition-colors hover:text-terracotta-ink sm:text-sm"
          >
            <ArrowLeft className="h-3.5 w-3.5" aria-hidden="true" />
            <span>Quay lại Khám phá</span>
          </Link>
        </Container>
      </div>

      {/* Editorial Recipe Hero */}
      <section
        aria-labelledby="recipe-detail-heading"
        className="border-b border-border bg-background py-8 sm:py-12"
      >
        <Container>
          <div className="grid items-center gap-8 lg:grid-cols-12 lg:gap-10">
            <div className="lg:col-span-6">
              <div className="flex flex-wrap items-center gap-2">
                {recipe.category && (
                  <Link
                    href={buildExploreHref({ category: recipe.category.slug })}
                    className="inline-flex items-center rounded-full border border-sage/35 bg-sage-tint px-3 py-1 text-xs font-semibold text-sage-ink transition-colors hover:bg-sage/20"
                  >
                    {recipe.category.name}
                  </Link>
                )}
                <StatusBadge status={recipe.difficulty} />
                {recipe.recipeCode && (
                  <Badge variant="outline" tabularNums>
                    Mã: {recipe.recipeCode}
                  </Badge>
                )}
              </div>

              <Heading
                as="h1"
                variant="display"
                id="recipe-detail-heading"
                className="mt-4"
              >
                {recipe.title}
              </Heading>

              {recipe.summary && (
                <Text
                  variant="body-lg"
                  muted
                  className="mt-3.5 text-text-muted"
                >
                  {recipe.summary}
                </Text>
              )}

              {/* Timing, Servings & Optional Calories Metadata */}
              <dl className="mt-6 grid grid-cols-2 gap-3 sm:grid-cols-4">
                <div className="rounded-[var(--radius-control)] border border-border bg-surface p-3">
                  <dt className="flex items-center gap-1.5 text-xs text-text-muted">
                    <Hourglass
                      className="h-3.5 w-3.5 text-sage-ink"
                      aria-hidden="true"
                    />
                    <span>Chuẩn bị</span>
                  </dt>
                  <dd className="mt-1 text-sm font-semibold text-text-primary tabular-nums">
                    {recipe.prepTimeMinutes} phút
                  </dd>
                </div>

                <div className="rounded-[var(--radius-control)] border border-border bg-surface p-3">
                  <dt className="flex items-center gap-1.5 text-xs text-text-muted">
                    <Flame
                      className="h-3.5 w-3.5 text-terracotta-ink"
                      aria-hidden="true"
                    />
                    <span>Thời gian nấu</span>
                  </dt>
                  <dd className="mt-1 text-sm font-semibold text-text-primary tabular-nums">
                    {recipe.cookTimeMinutes} phút
                  </dd>
                </div>

                <div className="rounded-[var(--radius-control)] border border-border bg-surface p-3">
                  <dt className="flex items-center gap-1.5 text-xs text-text-muted">
                    <Clock
                      className="h-3.5 w-3.5 text-sage-ink"
                      aria-hidden="true"
                    />
                    <span>Tổng thời gian</span>
                  </dt>
                  <dd className="mt-1 text-sm font-semibold text-text-primary tabular-nums">
                    {displayTotalMinutes} phút
                  </dd>
                </div>

                <div className="rounded-[var(--radius-control)] border border-border bg-surface p-3">
                  <dt className="flex items-center gap-1.5 text-xs text-text-muted">
                    <Users
                      className="h-3.5 w-3.5 text-sage-ink"
                      aria-hidden="true"
                    />
                    <span>Khẩu phần</span>
                  </dt>
                  <dd className="mt-1 text-sm font-semibold text-text-primary tabular-nums">
                    {recipe.servings} phần
                  </dd>
                </div>

                {caloriesText ? (
                  <div className="col-span-2 rounded-[var(--radius-control)] border border-border bg-butter-tint/55 p-3 sm:col-span-4">
                    <dt className="inline-flex items-center gap-1.5 text-xs font-medium text-on-butter">
                      <Flame
                        className="h-3.5 w-3.5 text-terracotta-ink"
                        aria-hidden="true"
                      />
                      <span>Năng lượng:</span>
                    </dt>{" "}
                    <dd className="inline text-sm font-semibold text-text-primary tabular-nums">
                      {caloriesText} kcal
                      {recipe.nutrition?.servingUnit?.trim()
                        ? ` / ${recipe.nutrition.servingUnit.trim()}`
                        : " / khẩu phần"}
                    </dd>
                  </div>
                ) : (
                  <div className="col-span-2 rounded-[var(--radius-control)] border border-border bg-surface p-3 sm:col-span-4">
                    <dt className="inline-flex items-center gap-1.5 text-xs text-text-muted">
                      <Flame
                        className="h-3.5 w-3.5 text-text-muted"
                        aria-hidden="true"
                      />
                      <span>Năng lượng:</span>
                    </dt>{" "}
                    <dd className="inline text-sm text-text-muted">
                      Chưa có dữ liệu dinh dưỡng
                    </dd>
                  </div>
                )}
              </dl>

              {/* Author & Published Date */}
              {(recipe.author?.fullName || publishedDateLabel) && (
                <div className="mt-6 flex flex-wrap items-center gap-x-5 gap-y-3 border-t border-border pt-4">
                  {recipe.author?.fullName && (
                    <div className="flex items-center gap-2.5">
                      {recipe.author.avatarUrl ? (
                        <CloudinaryImage
                          src={recipe.author.avatarUrl}
                          alt={recipe.author.fullName}
                          aspectRatio="1/1"
                          sizes="40px"
                          containerClassName="h-10 w-10 shrink-0 rounded-full"
                        />
                      ) : (
                        <span
                          aria-hidden="true"
                          className="flex h-9 w-9 shrink-0 items-center justify-center rounded-full bg-sage-tint text-xs font-semibold text-sage-ink"
                        >
                          {getInitials(recipe.author.fullName)}
                        </span>
                      )}
                      <div>
                        <p className="text-xs text-text-muted">Tác giả</p>
                        <p className="text-sm font-semibold text-text-primary">
                          {recipe.author.fullName}
                        </p>
                      </div>
                    </div>
                  )}

                  {publishedDateLabel && (
                    <p className="inline-flex items-center gap-1.5 text-xs text-text-muted tabular-nums">
                      <CalendarDays
                        className="h-3.5 w-3.5 text-sage-ink"
                        aria-hidden="true"
                      />
                      <span>Xuất bản ngày {publishedDateLabel}</span>
                    </p>
                  )}
                </div>
              )}

              {/* Cooking Mode, Favorite, Community & Report Actions */}
              <div className="mt-5 flex flex-wrap items-center gap-3">
                {cookingModeHref && (
                  <Link
                    href={cookingModeHref}
                    className={buttonVariants({
                      variant: "primary",
                      size: "sm",
                      className: "min-h-11",
                    })}
                  >
                    <Timer className="h-4 w-4" aria-hidden="true" />
                    <span>Chế độ nấu tập trung</span>
                  </Link>
                )}
                <RecipeFavoriteButton
                  recipeId={recipe.id}
                  recipeTitle={recipe.title}
                  initialFavorited={recipe.viewerFavorited ?? null}
                  initialFavoriteCount={recipe.favoriteCount ?? 0}
                  variant="pill"
                />
                <Link
                  href={`/community?recipeId=${encodeURIComponent(recipe.id)}`}
                  className={buttonVariants({ variant: "outline", size: "sm", className: "min-h-11" })}
                >
                  <MessageSquareHeart className="h-4 w-4 text-sage-ink" aria-hidden="true" />
                  <span>Xem thành phẩm cộng đồng</span>
                </Link>
                <ReportTargetButton
                  targetType="RECIPE"
                  targetId={recipe.id}
                  targetLabel={recipe.title}
                  targetOwnerId={recipe.author?.id ?? null}
                  label="Báo cáo công thức"
                  ownContentLabel="Công thức của bạn"
                  variant="outline"
                  size="sm"
                  className="min-h-11"
                />
              </div>

              {/* Clickable Tags */}
              {recipe.tags.length > 0 && (
                <div
                  aria-label="Thẻ phân loại công thức"
                  className="mt-4 flex flex-wrap gap-2"
                >
                  {recipe.tags.map((tag) => (
                    <Link
                      key={tag.id}
                      href={buildExploreHref({ tag: tag.slug })}
                      className="inline-flex items-center rounded-full border border-border bg-surface px-3 py-1 text-xs font-medium text-text-primary transition-colors hover:border-sage hover:bg-sage-tint"
                    >
                      #{tag.name}
                    </Link>
                  ))}
                </div>
              )}
            </div>

            <div className="lg:col-span-6">
              <figure className="rounded-[var(--radius-panel)] border border-border bg-surface p-3 shadow-soft sm:p-4">
                <CloudinaryImage
                  src={heroImage?.imageUrl ?? null}
                  alt={heroImage?.altText?.trim() || recipe.title}
                  aspectRatio="4/3"
                  priority
                  sizes="(max-width: 1024px) 100vw, 50vw"
                  fallbackLabel={`Chưa có ảnh bìa cho ${recipe.title}`}
                />
              </figure>
            </div>
          </div>

          {/* Optional Non-Step Gallery */}
          {galleryImages.length > 0 && (
            <div className="mt-8 border-t border-border pt-6">
              <Heading as="h2" variant="section" className="mb-3 text-sage-ink">
                Hình ảnh món ăn
              </Heading>
              <div className="grid grid-cols-2 gap-4 sm:grid-cols-3 lg:grid-cols-4">
                {galleryImages.map((img, index) => (
                  <CloudinaryImage
                    key={img.id}
                    src={img.imageUrl}
                    alt={
                      img.altText?.trim() || `${recipe.title} — Ảnh ${index + 2}`
                    }
                    aspectRatio="4/3"
                    sizes="(max-width: 640px) 50vw, 25vw"
                    fallbackLabel={recipe.title}
                  />
                ))}
              </div>
            </div>
          )}
        </Container>
      </section>

      {/* Main 2-Column Editorial Cooking Workspace */}
      <section aria-label="Chi tiết chế biến công thức" className="pt-8 sm:pt-12">
        <Container className="space-y-10">
          <RecipeCookingExperience recipe={recipe} />

          <RecipeDetailCommunityPanel
            recipeId={recipe.id}
            recipeTitle={recipe.title}
            recipeAuthorId={recipe.author?.id ?? null}
          />

          {/* Bottom Discovery Navigation */}
          <div className="flex flex-wrap items-center justify-between gap-4 rounded-[var(--radius-panel)] border border-border bg-surface-tint px-5 py-5 sm:px-6">
            <div>
              <p className="font-serif text-lg font-semibold text-text-primary">
                Khám phá thêm cảm hứng vào bếp cùng Cookly
              </p>
              <p className="mt-1 text-sm text-text-muted">
                Duyệt tiếp kho công thức theo danh mục, độ khó hoặc thời gian
                nấu phù hợp.
              </p>
            </div>

            <div className="flex flex-wrap items-center gap-3">
              {recipe.category && (
                <Link
                  href={buildExploreHref({ category: recipe.category.slug })}
                  className={buttonVariants({ variant: "outline", size: "sm" })}
                >
                  Xem thêm {recipe.category.name}
                </Link>
              )}
              <Link
                href="/explore"
                className={buttonVariants({ variant: "primary", size: "sm" })}
              >
                Khám phá tất cả công thức
              </Link>
            </div>
          </div>
        </Container>
      </section>
    </article>
  );
}
