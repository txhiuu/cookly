import type { Metadata } from "next";
import { AdminRecipeEditorView } from "@/components/admin/AdminRecipeEditorView";

export const metadata: Metadata = {
  title: "Tạo công thức mới — Quản trị Cookly",
  description:
    "Biên tập và khởi tạo công thức món ăn mới ở trạng thái Bản nháp (DRAFT) trong khu vực quản trị Cookly.",
};

export default function AdminNewRecipePage() {
  return <AdminRecipeEditorView mode="create" />;
}
