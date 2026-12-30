import type { Metadata } from "next";
import { AdminModerationQueueView } from "@/components/admin/AdminModerationQueueView";

export const metadata: Metadata = {
  title: "Hàng đợi duyệt công thức — Quản trị Cookly",
  description:
    "Danh sách các công thức đang ở trạng thái PENDING_REVIEW chờ quản trị viên kiểm duyệt và xuất bản.",
};

export default function AdminModerationQueuePage() {
  return <AdminModerationQueueView />;
}
