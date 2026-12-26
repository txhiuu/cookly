import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { RecipeCardSkeleton, Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import { fetchPublicRecipes } from "@/features/recipes/public-recipes-api";
import type { PublicRecipesFetchResult } from "@/features/recipes/types";
import { RecipeSummaryCard } from "./RecipeSummaryCard";

export function FeaturedRecipesSkeleton() {
  return (
    <section
      id="featured-recipes"
      aria-busy="true"
      aria-label="Đang tải Món ngon hôm nay"
      className="scroll-mt-20 py-12 sm:py-16"
    >
      <Container className="space-y-8">
        <div className="max-w-2xl space-y-2.5">
          <Skeleton className="h-9 w-64" />
          <Skeleton className="h-5 w-80 max-w-full" />
        </div>

        <div className="grid gap-6 rounded-[var(--radius-card)] border border-border bg-surface p-5 lg:grid-cols-12">
          <Skeleton rounded="md" className="aspect-video w-full lg:col-span-7" />
          <div className="space-y-4 lg:col-span-5">
            <Skeleton rounded="full" className="h-6 w-28" />
            <Skeleton className="h-8 w-4/5" />
            <Skeleton className="h-4 w-full" />
            <Skeleton className="h-4 w-3/4" />
          </div>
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

export function FeaturedRecipesContent({
  result,
}: {
  result: PublicRecipesFetchResult;
}) {
  const leadRecipe = result.items[0];
  const secondaryRecipes = result.items.slice(1, 5);

  return (
    <section
      id="featured-recipes"
      aria-labelledby="featured-recipes-heading"
      className="scroll-mt-20 py-12 sm:py-16"
    >
      <Container className="space-y-8">
        <div className="max-w-2xl">
          <p className="typo-section text-terracotta-ink">
            Gợi ý từ bếp Cookly
          </p>
          <Heading
            variant="h1"
            as="h2"
            id="featured-recipes-heading"
            className="mt-2"
          >
            Món ngon hôm nay
          </Heading>
          <Text variant="body" muted className="mt-2 text-text-muted">
            Những gợi ý đầy cảm hứng cho bữa ăn của bạn.
          </Text>
        </div>

        {!result.ok ? (
          <ErrorState
            title="Chưa thể tải món ngon hôm nay"
            message={
              result.errorMessage ??
              "Hệ thống tạm thời chưa kết nối được tới máy chủ công thức. Vui lòng thử lại sau ít phút."
            }
          />
        ) : result.items.length === 0 || !leadRecipe ? (
          <EmptyState
            title="Chưa có công thức nổi bật"
            description="Các công thức nấu ăn đã xuất bản sẽ xuất hiện tại đây ngay khi được thêm vào hệ thống Cookly."
          />
        ) : (
          <div className="space-y-6">
            <RecipeSummaryCard recipe={leadRecipe} variant="featured" />

            {secondaryRecipes.length > 0 && (
              <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
                {secondaryRecipes.map((recipe) => (
                  <RecipeSummaryCard
                    key={recipe.id}
                    recipe={recipe}
                    variant="compact"
                  />
                ))}
              </div>
            )}
          </div>
        )}
      </Container>
    </section>
  );
}

/**
 * Server Component streaming published recipes from public REST API (`GET /api/v1/recipes`).
 * Always wrapped inside `<Suspense>` by `HomePage` so Cache Components & static shell stay intact.
 */
export async function FeaturedRecipesSection() {
  const result = await fetchPublicRecipes({
    page: 0,
    size: 5,
    sort: "publishedAt,desc",
  });

  return <FeaturedRecipesContent result={result} />;
}
