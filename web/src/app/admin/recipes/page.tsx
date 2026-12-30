import type { Metadata } from "next";
import { AdminRecipesView } from "@/components/admin/AdminRecipesView";

export const metadata: Metadata = {
  title: "Quản lý công thức",
  description:
    "Tìm kiếm, lọc, tạo mới, chỉnh sửa và quản lý trạng thái lưu trữ công thức trong Cookly Admin Studio.",
};

export default async function AdminRecipesPage({
  searchParams,
}: {
  searchParams: Promise<{ authorId?: string }>;
}) {
  const resolved = await searchParams;
  return <AdminRecipesView initialAuthorId={resolved?.authorId ?? null} />;
}
