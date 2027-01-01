import type { Metadata } from "next";
import { FavoritesView } from "@/components/favorites/FavoritesView";

export const metadata: Metadata = {
  title: "Công thức đã lưu",
  description:
    "Quản lý danh sách công thức nấu ăn bạn đã lưu trên Cookly.",
};

export default function FavoritesPage() {
  return <FavoritesView />;
}
