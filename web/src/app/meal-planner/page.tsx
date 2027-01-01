import type { Metadata } from "next";
import { Suspense } from "react";
import { MealPlannerView } from "@/components/planner/MealPlannerView";
import { Container } from "@/components/ui/container";
import { Skeleton } from "@/components/ui/skeleton";

export const metadata: Metadata = {
  title: "Thực đơn tuần",
  description:
    "Lập thực đơn theo tuần ISO (Bữa sáng, Bữa trưa, Bữa tối) và tổng hợp danh sách đi chợ cùng Cookly.",
};

function MealPlannerPageSkeleton() {
  return (
    <section aria-busy="true" className="py-10 sm:py-14">
      <Container className="space-y-6">
        <Skeleton className="h-9 w-72" />
        <div className="grid grid-cols-1 gap-3 md:grid-cols-3 xl:grid-cols-7">
          {Array.from({ length: 7 }).map((_, idx) => (
            <Skeleton key={idx} className="h-72 w-full" />
          ))}
        </div>
      </Container>
    </section>
  );
}

export default function MealPlannerPage() {
  return (
    <Suspense fallback={<MealPlannerPageSkeleton />}>
      <MealPlannerView />
    </Suspense>
  );
}
