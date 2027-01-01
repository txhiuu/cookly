import { Clock, Flame, Sparkles, Tag, Users } from "lucide-react";
import Link from "next/link";
import { RecipeFavoriteButton } from "@/components/favorites/RecipeFavoriteButton";
import { Badge, StatusBadge, type BadgeVariant } from "@/components/ui/badge";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Heading, Text } from "@/components/ui/typography";
import { buildRecipeDetailHref } from "@/features/recipes/recipe-detail-helpers";
import type { SmartIngredientSearchResult } from "@/features/recipes/types";

export interface SmartSearchRecipeCardProps {
  item: SmartIngredientSearchResult;
  priorityImage?: boolean;
}

const MAX_VISIBLE_PILLS = 5;

function formatMatchRatioPercent(rawRatio: number | string): number {
  const numeric = typeof rawRatio === "number" ? rawRatio : Number(rawRatio);
  if (!Number.isFinite(numeric) || numeric <= 0) {
    return 0;
  }
  const scaled = numeric <= 1 ? numeric * 100 : numeric;
  return Math.max(0, Math.min(100, Math.round(scaled)));
}

function resolveRatioBadgeVariant(percent: number): BadgeVariant {
  if (percent >= 85) {
    return "sage";
  }
  if (percent >= 50) {
    return "butter";
  }
  return "terracotta";
}

export function SmartSearchRecipeCard({
  item,
  priorityImage = false,
}: SmartSearchRecipeCardProps) {
  const { recipe } = item;
  const displayMinutes =
    recipe.totalTimeMinutes > 0
      ? recipe.totalTimeMinutes
      : recipe.cookTimeMinutes;
  const detailHref = buildRecipeDetailHref(recipe.slug);
  const matchPercent = formatMatchRatioPercent(item.matchRatio);
  const ratioVariant = resolveRatioBadgeVariant(matchPercent);

  const visibleMatched = item.matchedIngredients.slice(0, MAX_VISIBLE_PILLS);
  const hiddenMatchedCount = Math.max(
    0,
    item.matchedIngredients.length - visibleMatched.length,
  );
  const visibleMissing = item.missingIngredients.slice(0, MAX_VISIBLE_PILLS);
  const hiddenMissingCount = Math.max(
    0,
    item.missingIngredients.length - visibleMissing.length,
  );

  const mediaHeader = (
    <div className="relative p-3 pb-0">
      <CloudinaryImage
        src={recipe.coverImageUrl}
        alt={recipe.title}
        aspectRatio="16/9"
        priority={priorityImage}
        sizes="(max-width: 768px) 100vw, (max-width: 1200px) 50vw, 33vw"
        fallbackLabel={`Chưa có ảnh bìa cho ${recipe.title}`}
      />
      <div className="pointer-events-none absolute top-5 left-5 z-10">
        <Badge
          variant={ratioVariant}
          tabularNums
          className="shadow-xs backdrop-blur-xs"
        >
          {matchPercent}% khớp
        </Badge>
      </div>
    </div>
  );

  const cardBody = (
    <CardContent className="flex flex-1 flex-col justify-between p-5 pt-4">
      <div className="space-y-3">
        <div className="flex flex-wrap items-center gap-2">
          {recipe.category?.name && (
            <Badge variant="sage">{recipe.category.name}</Badge>
          )}
          <StatusBadge status={recipe.difficulty} />
        </div>

        <div>
          {detailHref ? (
            <Link
              href={detailHref}
              className="group/link inline-block rounded-sm focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
            >
              <Heading
                variant="h3"
                as="h3"
                className="line-clamp-2 transition-colors group-hover/link:text-sage-ink"
              >
                {recipe.title}
              </Heading>
            </Link>
          ) : (
            <Heading variant="h3" as="h3" className="line-clamp-2">
              {recipe.title}
            </Heading>
          )}

          {recipe.summary && (
            <Text
              variant="body-sm"
              muted
              className="mt-1.5 line-clamp-2 text-text-muted"
            >
              {recipe.summary}
            </Text>
          )}
        </div>

        <div className="space-y-2.5 rounded-[var(--radius-control)] border border-border bg-surface-tint p-3">
          <div className="flex flex-wrap items-center justify-between gap-2 text-xs">
            <span className="font-semibold text-text-primary tabular-nums">
              Khớp {item.matchedCount}/{item.totalRequiredIngredients} nguyên
              liệu bắt buộc
            </span>
            <span className="font-medium text-text-muted tabular-nums">
              {item.missingCount > 0
                ? `Thiếu ${item.missingCount} nguyên liệu`
                : "Đủ nguyên liệu bắt buộc"}
            </span>
          </div>

          {visibleMatched.length > 0 && (
            <div className="space-y-1">
              <p className="text-[11px] font-semibold text-sage-ink">
                Đã có trong tủ:
              </p>
              <div className="flex flex-wrap gap-1.5">
                {visibleMatched.map((name) => (
                  <span
                    key={`matched-${name}`}
                    className="inline-flex items-center rounded-full border border-sage/35 bg-sage-tint px-2 py-0.5 text-[11px] font-medium text-sage-ink"
                  >
                    {name}
                  </span>
                ))}
                {hiddenMatchedCount > 0 && (
                  <span className="inline-flex items-center rounded-full border border-border bg-surface px-2 py-0.5 text-[11px] font-semibold text-text-secondary tabular-nums">
                    +{hiddenMatchedCount}
                  </span>
                )}
              </div>
            </div>
          )}

          {visibleMissing.length > 0 && (
            <div className="space-y-1">
              <p className="text-[11px] font-semibold text-terracotta-ink">
                Cần chuẩn bị thêm:
              </p>
              <div className="flex flex-wrap gap-1.5">
                {visibleMissing.map((name) => (
                  <span
                    key={`missing-${name}`}
                    className="inline-flex items-center rounded-full border border-terracotta/35 bg-terracotta-tint px-2 py-0.5 text-[11px] font-medium text-terracotta-ink"
                  >
                    {name}
                  </span>
                ))}
                {hiddenMissingCount > 0 && (
                  <span className="inline-flex items-center rounded-full border border-border bg-surface px-2 py-0.5 text-[11px] font-semibold text-text-secondary tabular-nums">
                    +{hiddenMissingCount}
                  </span>
                )}
              </div>
            </div>
          )}

          {item.resolvedByAliases.length > 0 && (
            <div className="space-y-1 border-t border-border/70 pt-2">
              <p className="inline-flex items-center gap-1 text-[11px] font-semibold text-text-secondary">
                <Tag className="h-3 w-3 text-sage-ink" aria-hidden="true" />
                <span>Chuẩn hóa tên gọi:</span>
              </p>
              <div className="flex flex-wrap gap-1.5">
                {item.resolvedByAliases.map((aliasItem) => (
                  <span
                    key={`${aliasItem.ingredientId}-${aliasItem.input}`}
                    className="inline-flex items-center rounded-full border border-border bg-surface px-2 py-0.5 text-[11px] text-text-primary"
                  >
                    &ldquo;{aliasItem.input}&rdquo; &rarr;{" "}
                    <strong className="ml-1 font-semibold">
                      {aliasItem.canonicalName}
                    </strong>
                  </span>
                ))}
              </div>
            </div>
          )}

          {item.unrecognizedInputs.length > 0 && (
            <div className="space-y-1 border-t border-border/70 pt-2">
              <p className="inline-flex items-center gap-1 text-[11px] font-medium text-text-muted">
                <Sparkles className="h-3 w-3" aria-hidden="true" />
                <span>Chưa đối chiếu trong từ điển chuẩn:</span>
              </p>
              <div className="flex flex-wrap gap-1">
                {item.unrecognizedInputs.map((term) => (
                  <span
                    key={`unrec-${term}`}
                    className="inline-flex items-center rounded-full border border-dashed border-border bg-surface px-2 py-0.5 text-[11px] text-text-muted"
                  >
                    {term}
                  </span>
                ))}
              </div>
            </div>
          )}
        </div>
      </div>

      <div className="mt-4 flex flex-wrap items-center gap-x-4 gap-y-1.5 border-t border-border pt-3 text-xs text-text-muted tabular-nums">
        <span className="inline-flex items-center gap-1">
          <Clock className="h-3.5 w-3.5 text-sage-ink" aria-hidden="true" />
          {displayMinutes} phút
        </span>
        <span className="inline-flex items-center gap-1">
          <Users className="h-3.5 w-3.5 text-sage-ink" aria-hidden="true" />
          {recipe.servings} phần
        </span>
        {recipe.calories !== null ? (
          <span className="inline-flex items-center gap-1">
            <Flame
              className="h-3.5 w-3.5 text-terracotta-ink"
              aria-hidden="true"
            />
            {recipe.calories} kcal
          </span>
        ) : (
          <span className="inline-flex items-center gap-1 text-text-muted">
            Chưa có dữ liệu dinh dưỡng
          </span>
        )}
      </div>
    </CardContent>
  );

  return (
    <article aria-label={recipe.title} className="relative h-full">
      <Card variant="elevated" className="flex h-full flex-col overflow-hidden">
        {detailHref ? (
          <Link
            href={detailHref}
            tabIndex={-1}
            aria-label={`Xem chi tiết ${recipe.title}`}
            className="block focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
          >
            {mediaHeader}
          </Link>
        ) : (
          mediaHeader
        )}
        {cardBody}
      </Card>
      <div className="absolute top-5 right-5 z-10">
        <RecipeFavoriteButton
          recipeId={recipe.id}
          recipeTitle={recipe.title}
          initialFavorited={recipe.viewerFavorited ?? null}
          initialFavoriteCount={recipe.favoriteCount ?? 0}
          variant="icon"
        />
      </div>
    </article>
  );
}
