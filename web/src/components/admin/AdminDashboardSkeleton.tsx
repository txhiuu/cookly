import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { Skeleton } from "@/components/ui/skeleton";

export function AdminDashboardSkeleton() {
  return (
    <div
      aria-busy="true"
      aria-label="Đang tải số liệu tổng quan quản trị"
      className="space-y-6"
    >
      {/* KPI Grid (4 columns matching loaded layout) */}
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        {[1, 2, 3, 4].map((idx) => (
          <Card key={idx} variant="elevated">
            <CardContent className="space-y-3.5 p-5">
              <div className="flex items-start justify-between gap-3">
                <div className="space-y-2">
                  <Skeleton className="h-3.5 w-28" />
                  <Skeleton className="h-8 w-16" />
                </div>
                <Skeleton className="h-9.5 w-9.5 shrink-0" />
              </div>
              <div className="flex flex-wrap gap-1.5">
                <Skeleton rounded="full" className="h-6 w-20" />
                <Skeleton rounded="full" className="h-6 w-20" />
                <Skeleton rounded="full" className="h-6 w-16" />
              </div>
              <Skeleton className="h-5 w-full" />
            </CardContent>
          </Card>
        ))}
      </div>

      {/* Two-Column Split matching Pending Review Queue + Quick Actions */}
      <div className="grid grid-cols-1 gap-5 xl:grid-cols-[minmax(0,1.9fr)_minmax(290px,0.85fr)] xl:items-start">
        <Card variant="elevated">
          <CardHeader className="border-b border-border py-4">
            <div className="flex flex-wrap items-center justify-between gap-3">
              <div className="space-y-2">
                <Skeleton className="h-6 w-48" />
                <Skeleton className="h-4 w-72 max-w-full" />
              </div>
              <Skeleton rounded="full" className="h-6 w-20" />
            </div>
          </CardHeader>
          <CardContent className="space-y-3 pt-4">
            {[1, 2, 3, 4].map((row) => (
              <Skeleton key={row} className="h-14 w-full" />
            ))}
          </CardContent>
        </Card>

        <div className="space-y-4">
          <Card variant="elevated">
            <CardContent className="space-y-3 p-5">
              <Skeleton className="h-6 w-40" />
              <Skeleton className="h-4 w-full" />
              <Skeleton className="h-11 w-full" />
              <Skeleton className="h-11 w-full" />
            </CardContent>
          </Card>
          <Card variant="tint">
            <CardContent className="space-y-2 p-4">
              <Skeleton className="h-4 w-36" />
              <Skeleton className="h-10 w-full" />
            </CardContent>
          </Card>
        </div>
      </div>
    </div>
  );
}
