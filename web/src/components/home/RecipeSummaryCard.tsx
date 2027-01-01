import { Clock, Flame, Users } from "lucide-react";
import Link from "next/link";
import { RecipeFavoriteButton } from "@/components/favorites/RecipeFavoriteButton";
import { Badge, StatusBadge } from "@/components/ui/badge";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Heading, Text } from "@/components/ui/typography";
import { buildRecipeDetailHref } from "@/features/recipes/recipe-detail-helpers";
import type { RecipeSummaryResponse } from "@/features/recipes/types";
import { cn } from "@/lib/cn";

export interface RecipeSummaryCardProps {
  recipe: RecipeSummaryResponse;
  variant?: "featured" | "compact";
  priorityImage?: boolean;
}

export function RecipeSummaryCard({
  recipe,
  variant = "compact",
  priorityImage = false,
}: RecipeSummaryCardProps) {
  const displayMinutes =
    recipe.totalTimeMinutes > 0
      ? recipe.totalTimeMinutes
      : recipe.cookTimeMinutes;
  const visibleTags = recipe.tags.slice(0, 3);
  const detailHref = buildRecipeDetailHref(recipe.slug);

  if (variant === "featured") {
    const featuredCard = (
      <Card variant="elevated" interactive className="overflow-hidden">
        <div className="grid gap-0 lg:grid-cols-12">
          <div className="p-3 pb-0 sm:p-5 sm:pb-0 lg:col-span-7 lg:p-5">
            <CloudinaryImage
              src={recipe.coverImageUrl}
              alt={recipe.title}
              aspectRatio="16/9"
              priority={priorityImage}
              sizes="(max-width: 1024px) 100vw, 56vw"
              fallbackLabel={`Chưa có ảnh bìa cho ${recipe.title}`}
            />
          </div>

          <div className="flex flex-col justify-between p-5 sm:p-6 lg:col-span-5 lg:py-6 lg:pr-6 lg:pl-1">
            <div>
              <div className="flex flex-wrap items-center gap-2">
                {recipe.category?.name && (
                  <Badge variant="sage">{recipe.category.name}</Badge>
                )}
                <StatusBadge status={recipe.difficulty} />
              </div>

              <Heading
                variant="h1"
                as="h3"
                className="mt-4 transition-colors group-hover:text-sage-ink"
              >
                {recipe.title}
              </Heading>

              {recipe.summary && (
                <Text
                  variant="body"
                  muted
                  className="mt-3 line-clamp-3 text-text-muted"
                >
                  {recipe.summary}
                </Text>
              )}

              {visibleTags.length > 0 && (
                <div className="mt-4 flex flex-wrap gap-1.5">
                  {visibleTags.map((tag) => (
                    <Badge key={tag.id} variant="neutral">
                      #{tag.name}
                    </Badge>
                  ))}
                </div>
              )}
            </div>

            <div className="mt-6 border-t border-border pt-4">
              <dl className="flex flex-wrap items-center gap-x-5 gap-y-2 text-sm text-text-muted tabular-nums">
                <div className="flex items-center gap-1.5">
                  <Clock className="h-4 w-4 text-sage-ink" aria-hidden="true" />
                  <dt className="sr-only">Thời gian thực hiện</dt>
                  <dd>{displayMinutes} phút</dd>
                </div>
                <div className="flex items-center gap-1.5">
                  <Users className="h-4 w-4 text-sage-ink" aria-hidden="true" />
                  <dt className="sr-only">Khẩu phần</dt>
                  <dd>{recipe.servings} phần</dd>
                </div>
                {recipe.calories !== null ? (
                  <div className="flex items-center gap-1.5">
                    <Flame
                      className="h-4 w-4 text-terracotta-ink"
                      aria-hidden="true"
                    />
                    <dt className="sr-only">Năng lượng</dt>
                    <dd>{recipe.calories} kcal</dd>
                  </div>
                ) : (
                  <div className="flex items-center gap-1.5 text-text-muted">
                    <dt className="sr-only">Năng lượng</dt>
                    <dd>Chưa có dữ liệu dinh dưỡng</dd>
                  </div>
                )}
              </dl>

              {recipe.author?.fullName && (
                <p className="mt-2.5 text-xs text-text-muted">
                  Tác giả:{" "}
                  <span className="font-medium text-text-primary">
                    {recipe.author.fullName}
                  </span>
                </p>
              )}
            </div>
          </div>
        </div>
      </Card>
    );

    return (
      <article aria-label={recipe.title} className="relative">
        {detailHref ? (
          <Link
            href={detailHref}
            className="group block rounded-[var(--radius-card)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
          >
            {featuredCard}
          </Link>
        ) : (
          featuredCard
        )}
        <div className="absolute top-5 right-5 z-10 sm:top-7 sm:right-7">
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

  const compactCard = (
    <Card
      variant="surface"
      interactive
      className="flex h-full flex-col overflow-hidden"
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

      <CardContent className="flex flex-1 flex-col justify-between p-4 sm:p-5">
        <div>
          <div className="flex flex-wrap items-center gap-1.5">
            {recipe.category?.name && (
              <Badge variant="sage">{recipe.category.name}</Badge>
            )}
            <StatusBadge status={recipe.difficulty} />
          </div>

          <Heading
            variant="h3"
            as="h3"
            className="mt-3 line-clamp-2 transition-colors group-hover:text-sage-ink"
          >
            {recipe.title}
          </Heading>

          {recipe.summary && (
            <Text
              variant="body-sm"
              muted
              className="mt-2 line-clamp-2 text-text-muted"
            >
              {recipe.summary}
            </Text>
          )}
        </div>

        <div
          className={cn(
            "mt-4 flex flex-wrap items-center gap-x-4 gap-y-1.5 border-t border-border pt-3 text-xs text-text-muted tabular-nums",
          )}
        >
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
    </Card>
  );

  return (
    <article aria-label={recipe.title} className="relative h-full">
      {detailHref ? (
        <Link
          href={detailHref}
          className="group block h-full rounded-[var(--radius-card)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
        >
          {compactCard}
        </Link>
      ) : (
        compactCard
      )}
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
