import type { Metadata } from "next";
import { AdminModerationReviewView } from "@/components/admin/AdminModerationReviewView";

export const metadata: Metadata = {
  title: "Kiểm duyệt công thức — Quản trị Cookly",
  description:
    "Rà soát nội dung công thức, ETag máy chủ và thực hiện xuất bản hoặc từ chối có bảo vệ If-Match.",
};

export default async function AdminModerationReviewPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  return <AdminModerationReviewView recipeId={id} />;
}
