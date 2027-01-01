import type { Metadata } from "next";
import { Suspense } from "react";
import {
  RecipeDirectorySkeleton,
  RecipeDirectoryView,
} from "@/components/recipes/RecipeDirectoryView";
import { Container } from "@/components/ui/container";
import { Heading, Text } from "@/components/ui/typography";
import { fetchPublicCategories } from "@/features/categories/public-categories-api";
import { fetchPublicRecipes } from "@/features/recipes/public-recipes-api";
import {
  parseRecipeDirectoryQuery,
  toPublicRecipesApiParams,
  type RawSearchParamsInput,
} from "@/features/recipes/recipe-directory-params";

export const metadata: Metadata = {
  title: "Khám phá công thức",
  description:
    "Khám phá kho công thức nấu ăn đã xuất bản trên Cookly theo danh mục, độ khó và thời gian nấu.",
};

async function ExploreDirectoryLoader({
  searchParams,
}: {
  searchParams: Promise<RawSearchParamsInput>;
}) {
  const resolvedParams = await searchParams;
  const state = parseRecipeDirectoryQuery(resolvedParams);

  const [categoriesResult, recipesResult] = await Promise.all([
    fetchPublicCategories({ page: 0, size: 50, sort: "sortOrder,asc" }),
    state.tab === "ingredients"
      ? Promise.resolve(null)
      : fetchPublicRecipes(
          toPublicRecipesApiParams(state, { includeKeyword: false }),
        ),
  ]);

  return (
    <RecipeDirectoryView
      mode="explore"
      state={state}
      categories={categoriesResult.items}
      categoriesOk={categoriesResult.ok}
      recipesResult={recipesResult}
    />
  );
}

export default function ExplorePage({
  searchParams,
}: {
  searchParams: Promise<RawSearchParamsInput>;
}) {
  return (
    <>
      <section
        aria-labelledby="explore-page-heading"
        className="border-b border-border bg-surface-tint py-10 sm:py-12"
      >
        <Container>
          <div className="max-w-2xl">
            <p className="typo-section text-sage-ink">
              COOKLY • Mỗi món ngon – Một câu chuyện
            </p>
            <Heading
              as="h1"
              variant="h1"
              id="explore-page-heading"
              className="mt-2"
            >
              Khám phá công thức nấu ăn
            </Heading>
            <Text variant="body" muted className="mt-3 text-text-muted">
              Duyệt và lọc các công thức đã xuất bản theo danh mục món ăn, độ
              khó và thời gian nấu thực tế từ bếp Cookly.
            </Text>
          </div>
        </Container>
      </section>

      <Suspense
        fallback={
          <RecipeDirectorySkeleton label="Đang tải danh sách khám phá công thức" />
        }
      >
        <ExploreDirectoryLoader searchParams={searchParams} />
      </Suspense>
    </>
  );
}
