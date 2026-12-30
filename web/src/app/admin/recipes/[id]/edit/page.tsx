import type { Metadata } from "next";
import { AdminRecipeEditorView } from "@/components/admin/AdminRecipeEditorView";

export const metadata: Metadata = {
  title: "Chỉnh sửa công thức — Quản trị Cookly",
  description:
    "Chỉnh sửa thông tin, nguyên liệu, bước nấu, hình ảnh và dinh dưỡng của công thức.",
};

export default async function AdminEditRecipePage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  return <AdminRecipeEditorView mode="edit" recipeId={id} />;
}
