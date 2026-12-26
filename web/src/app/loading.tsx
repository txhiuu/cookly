import { Container } from "@/components/ui/container";
import { RecipeCardSkeleton, Skeleton } from "@/components/ui/skeleton";

export default function AppLoading() {
  return (
    <section
      aria-busy="true"
      aria-label="Đang tải nội dung"
      className="py-12 sm:py-16"
    >
      <Container className="space-y-10">
        <div className="max-w-2xl space-y-4">
          <Skeleton rounded="full" className="h-6 w-36" />
          <Skeleton className="h-11 w-4/5 max-w-xl" />
          <Skeleton className="h-5 w-full max-w-lg" />
          <Skeleton className="h-5 w-2/3 max-w-md" />
        </div>

        <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
          <RecipeCardSkeleton />
        </div>
      </Container>
    </section>
  );
}
