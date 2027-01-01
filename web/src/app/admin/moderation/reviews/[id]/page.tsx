import type { Metadata } from "next";
import { AdminReviewModerationView } from "@/components/admin/AdminReviewModerationView";

export const metadata: Metadata = {
  title: "Kiểm duyệt & Khôi phục Đánh giá — Quản trị Cookly",
  description:
    "Kiểm tra trạng thái đánh giá, ETag máy chủ và thực hiện khôi phục có điều kiện theo R1-OPEN-01.",
};

export default async function AdminReviewModerationPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  return <AdminReviewModerationView reviewId={id} />;
}
