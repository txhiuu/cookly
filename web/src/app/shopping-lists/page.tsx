import type { Metadata } from "next";
import { ShoppingListsView } from "@/components/planner/ShoppingListsView";

export const metadata: Metadata = {
  title: "Danh sách đi chợ",
  description:
    "Quản lý danh sách đi chợ thông minh tổng hợp từ thực đơn tuần Cookly.",
};

export default function ShoppingListsPage() {
  return <ShoppingListsView />;
}
