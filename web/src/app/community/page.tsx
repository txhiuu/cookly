import type { Metadata } from "next";
import { CommunityFeedView } from "@/components/community/CommunityFeedView";

export const metadata: Metadata = {
  title: "Góc Thành Phẩm Cộng Đồng — Cookly",
  description:
    "Khám phá hình ảnh thành phẩm và chia sẻ trải nghiệm nấu ăn gắn trực tiếp với từng công thức trên Cookly.",
};

export default async function CommunityPage({
  searchParams,
}: {
  searchParams: Promise<{ recipeId?: string | string[] }>;
}) {
  const resolved = await searchParams;
  const rawRecipeId = Array.isArray(resolved.recipeId)
    ? resolved.recipeId[0]
    : resolved.recipeId;

  return <CommunityFeedView initialRecipeId={rawRecipeId ?? null} />;
}
