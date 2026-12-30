import type { Metadata } from "next";
import { AdminIngredientsView } from "@/components/admin/AdminIngredientsView";

export const metadata: Metadata = {
  title: "Nguyên liệu chuẩn | Cookly Admin",
  description:
    "Quản lý từ điển nguyên liệu chuẩn, đơn vị tính, phân loại nhóm và trạng thái hiển thị trên Cookly.",
};

export default function AdminIngredientsPage() {
  return <AdminIngredientsView />;
}
