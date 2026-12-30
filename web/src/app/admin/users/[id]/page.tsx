import type { Metadata } from "next";
import { AdminUserDetailView } from "@/components/admin/AdminUserDetailView";

export const metadata: Metadata = {
  title: "Chi tiết người dùng — Quản trị Cookly",
  description:
    "Xem hồ sơ người dùng, phân quyền RBAC, trạng thái tài khoản và xử lý xung đột đồng thời adminVersion.",
};

export default async function AdminUserDetailPage({
  params,
}: {
  params: Promise<{ id: string }>;
}) {
  const { id } = await params;
  return <AdminUserDetailView userId={id} />;
}
