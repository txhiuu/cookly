import type { Metadata } from "next";
import { ShareRecipeForm } from "@/components/recipes/publish/ShareRecipeForm";

export const metadata: Metadata = {
  title: "Chia sẻ công thức",
  description:
    "Soạn thảo, đính kèm nguyên liệu, từng bước nấu, ảnh món ăn và gửi công thức vào hàng chờ kiểm duyệt trên Cookly.",
};

export default function ShareRecipePage() {
  return <ShareRecipeForm />;
}
