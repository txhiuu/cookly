import type { Metadata } from "next";
import { AdminModerationReportsView } from "@/components/admin/AdminModerationReportsView";

export const metadata: Metadata = {
  title: "Báo cáo vi phạm — Quản trị Cookly",
  description:
    "Hàng đợi kiểm duyệt báo cáo nội dung FIFO với bằng chứng snapshot và bảo vệ If-Match Strong ETag.",
};

export default async function AdminModerationReportsPage({
  searchParams,
}: {
  searchParams: Promise<{ reportId?: string | string[] }>;
}) {
  const resolved = await searchParams;
  const rawReportId = Array.isArray(resolved.reportId)
    ? resolved.reportId[0]
    : resolved.reportId;

  return <AdminModerationReportsView initialReportId={rawReportId ?? null} />;
}
