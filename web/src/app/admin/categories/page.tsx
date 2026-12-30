import type { Metadata } from "next";
import { AdminCategoriesView } from "@/components/admin/AdminCategoriesView";

export const metadata: Metadata = {
  title: "Danh mục món ăn",
  description:
    "Quản lý danh mục món ăn, trạng thái hiển thị, hình ảnh và xóa mềm an toàn trong Cookly Admin Studio.",
};

export default function AdminCategoriesPage() {
  return <AdminCategoriesView />;
}
