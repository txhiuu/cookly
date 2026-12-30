import type { Metadata } from "next";
import { AdminRecipeHistoryView } from "@/components/admin/AdminRecipeHistoryView";

export const metadata: Metadata = {
  title: "Lịch sử kiểm duyệt công thức — Quản trị Cookly",
  description:
    "Xem dòng thời gian bất biến toàn bộ các sự kiện kiểm duyệt và chuyển trạng thái công thức.",
};

export default async function AdminRecipeHistoryPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  return <AdminRecipeHistoryView recipeId={id} />;
}
