import type { Metadata } from "next";
import { AdminImportWizardView } from "@/components/admin/AdminImportWizardView";

export const metadata: Metadata = {
  title: "Nhập Excel / ZIP",
  description:
    "Tải tệp mẫu, tải gói ZIP 4 sheet để kiểm tra Preview 2 pha và xác nhận Import công thức vào Cookly Admin Studio.",
};

export default function AdminImportPage() {
  return <AdminImportWizardView />;
}
