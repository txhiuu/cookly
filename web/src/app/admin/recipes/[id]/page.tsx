import type { Metadata } from "next";
import { AdminRecipeDetailView } from "@/components/admin/AdminRecipeDetailView";

export const metadata: Metadata = {
  title: "Chi tiết công thức — Quản trị Cookly",
  description:
    "Xem chi tiết nội dung, nguyên liệu, các bước nấu, hình ảnh và lịch sử phiên bản của công thức.",
};

export default async function AdminRecipeDetailPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  return <AdminRecipeDetailView recipeId={id} />;
}
