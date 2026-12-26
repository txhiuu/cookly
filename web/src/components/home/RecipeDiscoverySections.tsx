import {
  fetchPublicRecipes,
  filterEasyRecipes,
  filterStrictQuickRecipes,
} from "@/features/recipes/public-recipes-api";
import type { PublicRecipesFetchResult } from "@/features/recipes/types";
import { EditorialRecipeRowContent } from "./EditorialRecipeRowSection";

export function EasyRecipesContent({
  result,
}: {
  result: PublicRecipesFetchResult;
}) {
  const filteredResult: PublicRecipesFetchResult = result.ok
    ? { ...result, items: filterEasyRecipes(result.items).slice(0, 4) }
    : result;

  return (
    <EditorialRecipeRowContent
      id="easy-recipes"
      headingId="easy-recipes-heading"
      eyebrow="Dành cho mọi căn bếp"
      title="Gợi ý dễ nấu mỗi ngày"
      description="Những công thức ở mức độ dễ từ kho Cookly, rõ ràng và thuận tiện thực hành hằng ngày."
      badgeLabel="Độ khó: Dễ"
      badgeVariant="sage"
      emptyTitle="Chưa có công thức độ khó dễ"
      emptyDescription="Các công thức mức độ dễ đã xuất bản sẽ xuất hiện tại đây khi có dữ liệu từ máy chủ."
      errorTitle="Chưa thể tải gợi ý dễ nấu"
      result={filteredResult}
    />
  );
}

/**
 * Neutral discovery row filtered strictly by `difficulty=EASY` on `GET /api/v1/recipes`.
 * Intentionally avoids misleading popularity/ranking claims not exposed by Batch 02.
 */
export async function EasyRecipesSection() {
  const result = await fetchPublicRecipes({
    difficulty: "EASY",
    page: 0,
    size: 4,
    sort: "publishedAt,desc",
  });

  return <EasyRecipesContent result={result} />;
}

export function QuickRecipesContent({
  result,
}: {
  result: PublicRecipesFetchResult;
}) {
  const filteredResult: PublicRecipesFetchResult = result.ok
    ? { ...result, items: filterStrictQuickRecipes(result.items, 30).slice(0, 4) }
    : result;

  return (
    <EditorialRecipeRowContent
      id="quick-recipes"
      headingId="quick-recipes-heading"
      eyebrow="Tiết kiệm thời gian"
      title="Vào bếp nhanh dưới 30 phút"
      description="Các món ăn có tổng thời gian chuẩn bị và nấu tối đa 30 phút dựa trên dữ liệu thời gian thực tế."
      badgeLabel="Tổng thời gian ≤ 30 phút"
      badgeVariant="butter"
      tint
      emptyTitle="Chưa có món nấu nhanh dưới 30 phút"
      emptyDescription="Hiện chưa có công thức nào hoàn tất tổng thời gian (chuẩn bị + nấu) trong 30 phút."
      errorTitle="Chưa thể tải công thức dưới 30 phút"
      result={filteredResult}
    />
  );
}

/**
 * Server Component fetching `maxCookTime=30` (`cookTimeMinutes <= 30`) and strictly verifying
 * `totalTimeMinutes <= 30` before presenting dishes under the 30-minute section.
 */
export async function QuickRecipesSection() {
  const result = await fetchPublicRecipes({
    maxCookTime: 30,
    page: 0,
    size: 12,
    sort: "cookTimeMinutes,asc",
  });

  return <QuickRecipesContent result={result} />;
}
