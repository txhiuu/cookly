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
  title: "Tìm kiếm công thức",
  description:
    "Tìm kiếm công thức nấu ăn trên Cookly theo tên món ăn, tóm tắt, mã công thức hoặc nguyên liệu.",
};

async function SearchDirectoryLoader({
  searchParams,
}: {
  searchParams: Promise<RawSearchParamsInput>;
}) {
  const resolvedParams = await searchParams;
  const state = parseRecipeDirectoryQuery(resolvedParams);
  const shouldFetchRecipes = Boolean(state.q) && !state.qValidationError;

  const [categoriesResult, recipesResult] = await Promise.all([
    fetchPublicCategories({ page: 0, size: 50, sort: "sortOrder,asc" }),
    shouldFetchRecipes
      ? fetchPublicRecipes(
          toPublicRecipesApiParams(state, { includeKeyword: true }),
        )
      : Promise.resolve(null),
  ]);

  return (
    <RecipeDirectoryView
      mode="search"
      state={state}
      categories={categoriesResult.items}
      categoriesOk={categoriesResult.ok}
      recipesResult={recipesResult}
    />
  );
}

export default function SearchPage({
  searchParams,
}: {
  searchParams: Promise<RawSearchParamsInput>;
}) {
  return (
    <>
      <section
        aria-labelledby="search-page-heading"
        className="border-b border-border bg-surface-tint py-10 sm:py-12"
      >
        <Container>
          <div className="max-w-2xl">
            <p className="typo-section text-terracotta-ink">
              COOKLY • Tìm kiếm công thức
            </p>
            <Heading
              as="h1"
              variant="h1"
              id="search-page-heading"
              className="mt-2"
            >
              Tìm kiếm công thức nấu ăn
            </Heading>
            <Text variant="body" muted className="mt-3 text-text-muted">
              Tìm theo tên món, tóm tắt, mã công thức hoặc tên nguyên liệu trên
              kho công thức đã xuất bản của Cookly.
            </Text>
          </div>
        </Container>
      </section>

      <Suspense
        fallback={
          <RecipeDirectorySkeleton label="Đang tải kết quả tìm kiếm công thức" />
        }
      >
        <SearchDirectoryLoader searchParams={searchParams} />
      </Suspense>
    </>
  );
}
