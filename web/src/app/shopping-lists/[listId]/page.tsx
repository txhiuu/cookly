import type { Metadata } from "next";
import { Suspense } from "react";
import { ShoppingListDetailView } from "@/components/planner/ShoppingListDetailView";
import { Container } from "@/components/ui/container";
import { Skeleton } from "@/components/ui/skeleton";

export const metadata: Metadata = {
  title: "Chi tiết danh sách đi chợ",
  description:
    "Xem nguyên liệu theo nhóm, đánh dấu đã mua và cập nhật từ Thực đơn trên Cookly.",
};

function ShoppingListDetailPageSkeleton() {
  return (
    <section
      aria-busy="true"
      aria-label="Đang tải chi tiết danh sách đi chợ"
      className="py-10 sm:py-14"
    >
      <Container className="space-y-6">
        <Skeleton className="h-6 w-44" />
        <Skeleton className="h-10 w-80 max-w-full" />
        <Skeleton className="h-44 w-full" />
        <Skeleton className="h-56 w-full" />
      </Container>
    </section>
  );
}

async function ShoppingListDetailLoader({
  params,
}: {
  params: Promise<{ listId: string }>;
}) {
  const { listId } = await params;
  return <ShoppingListDetailView listId={listId} />;
}

export default function ShoppingListDetailPage({
  params,
}: {
  params: Promise<{ listId: string }>;
}) {
  return (
    <Suspense fallback={<ShoppingListDetailPageSkeleton />}>
      <ShoppingListDetailLoader params={params} />
    </Suspense>
  );
}
