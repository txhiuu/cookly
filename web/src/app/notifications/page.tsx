import type { Metadata } from "next";
import { Suspense } from "react";
import { NotificationsView } from "@/components/notifications/NotificationsView";
import { Container } from "@/components/ui/container";
import { Skeleton } from "@/components/ui/skeleton";

export const metadata: Metadata = {
  title: "Trung tâm thông báo",
  description:
    "Theo dõi các cập nhật công thức, đánh giá, bình luận và phản hồi kiểm duyệt trên Cookly.",
};

function NotificationsPageSkeleton() {
  return (
    <section aria-busy="true" className="py-10 sm:py-14">
      <Container size="narrow" className="space-y-4">
        <Skeleton className="h-9 w-64" />
        <Skeleton className="h-24 w-full" />
        <Skeleton className="h-24 w-full" />
      </Container>
    </section>
  );
}

export default function NotificationsPage() {
  return (
    <Suspense fallback={<NotificationsPageSkeleton />}>
      <NotificationsView />
    </Suspense>
  );
}
