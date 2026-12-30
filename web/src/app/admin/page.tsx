import type { Metadata } from "next";
import { AdminDashboardView } from "@/components/admin/AdminDashboardView";

export const metadata: Metadata = {
  title: "Tổng quan quản trị",
};

export default function AdminDashboardPage() {
  return <AdminDashboardView />;
}
