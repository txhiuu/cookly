import { Badge, type BadgeVariant } from "@/components/ui/badge";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { RecipeCardSkeleton, Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import type { PublicRecipesFetchResult } from "@/features/recipes/types";
import { cn } from "@/lib/cn";
import { RecipeSummaryCard } from "./RecipeSummaryCard";

export interface EditorialRecipeRowSkeletonProps {
  id: string;
  ariaLabel: string;
  tint?: boolean;
}

export function EditorialRecipeRowSkeleton({
  id,
  ariaLabel,
  tint = false,
}: EditorialRecipeRowSkeletonProps) {
  return (
    <section
      id={id}
      aria-busy="true"
      aria-label={ariaLabel}
      className={cn(
        "scroll-mt-20 border-t border-border py-12 sm:py-16",
        tint ? "bg-surface-tint" : "bg-background",
      )}
    >
      <Container className="space-y-8">
        <div className="max-w-2xl space-y-2.5">
          <Skeleton className="h-4 w-36" />
          <Skeleton className="h-9 w-72 max-w-full" />
          <Skeleton className="h-5 w-80 max-w-full" />
        </div>

        <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
        </div>
      </Container>
    </section>
  );
}

export interface EditorialRecipeRowContentProps {
  id: string;
  headingId: string;
  eyebrow: string;
  title: string;
  description: string;
  badgeLabel?: string;
  badgeVariant?: BadgeVariant;
  tint?: boolean;
  emptyTitle: string;
  emptyDescription: string;
  errorTitle: string;
  result: PublicRecipesFetchResult;
}

export function EditorialRecipeRowContent({
  id,
  headingId,
  eyebrow,
  title,
  description,
  badgeLabel,
  badgeVariant = "sage",
  tint = false,
  emptyTitle,
  emptyDescription,
  errorTitle,
  result,
}: EditorialRecipeRowContentProps) {
  return (
    <section
      id={id}
      aria-labelledby={headingId}
      className={cn(
        "scroll-mt-20 border-t border-border py-12 sm:py-16",
        tint ? "bg-surface-tint" : "bg-background",
      )}
    >
      <Container className="space-y-8">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div className="max-w-2xl">
            <div className="flex flex-wrap items-center gap-2.5">
              <p className="typo-section text-terracotta-ink">{eyebrow}</p>
              {badgeLabel && (
                <Badge variant={badgeVariant}>{badgeLabel}</Badge>
              )}
            </div>
            <Heading variant="h1" as="h2" id={headingId} className="mt-2">
              {title}
            </Heading>
            <Text variant="body" muted className="mt-2 text-text-muted">
              {description}
            </Text>
          </div>
        </div>

        {!result.ok ? (
          <ErrorState
            title={errorTitle}
            message={
              result.errorMessage ??
              "Hệ thống tạm thời chưa kết nối được tới máy chủ công thức. Vui lòng thử lại sau ít phút."
            }
          />
        ) : result.items.length === 0 ? (
          <EmptyState title={emptyTitle} description={emptyDescription} />
        ) : (
          <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
            {result.items.map((recipe) => (
              <RecipeSummaryCard
                key={recipe.id}
                recipe={recipe}
                variant="compact"
              />
            ))}
          </div>
        )}
      </Container>
    </section>
  );
}
