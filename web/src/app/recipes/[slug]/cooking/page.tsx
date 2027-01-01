import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { cache, Suspense } from "react";
import { CookingModeClientShell } from "@/components/cooking/CookingModeClientShell";
import { buttonVariants } from "@/components/ui/button";
import { Container } from "@/components/ui/container";
import { ErrorState } from "@/components/ui/error-state";
import { Skeleton } from "@/components/ui/skeleton";
import { fetchCookingModeBySlugOrId } from "@/features/recipes/public-recipes-api";

const getCachedCookingMode = cache(async (slug: string) =>
  fetchCookingModeBySlugOrId(slug),
);

function CookingModePageSkeleton() {
  return (
    <section
      aria-busy="true"
      aria-label="Đang tải chế độ nấu tập trung"
      className="py-8 sm:py-10"
    >
      <Container>
        <div className="space-y-6 rounded-[var(--radius-panel)] border border-border bg-surface p-6">
          <Skeleton className="h-9 w-2/3" />
          <div className="grid gap-6 lg:grid-cols-[340px_minmax(0,1fr)]">
            <Skeleton className="h-80 w-full" />
            <div className="space-y-5">
              <Skeleton className="h-60 w-full" />
              <Skeleton className="h-52 w-full" />
            </div>
          </div>
        </div>
      </Container>
    </section>
  );
}

export async function generateMetadata({
  params,
}: {
  params: Promise<{ slug: string }>;
}): Promise<Metadata> {
  const { slug } = await params;
  const result = await getCachedCookingMode(slug);

  if (result.ok && result.cookingMode) {
    return {
      title: `Chế độ nấu: ${result.cookingMode.title}`,
      description: `Hướng dẫn nấu từng bước kèm bộ đếm thời gian độc lập cho món ${result.cookingMode.title} trên Cookly.`,
    };
  }

  return {
    title: "Chế độ nấu tập trung",
  };
}

async function CookingModeLoader({
  params,
}: {
  params: Promise<{ slug: string }>;
}) {
  const { slug } = await params;
  const result = await getCachedCookingMode(slug);

  if (result.fetchStatus === "INVALID_SLUG") {
    return (
      <section className="py-12 sm:py-16">
        <Container size="narrow">
          <ErrorState
            title="Đường dẫn chế độ nấu không hợp lệ"
            message="Liên kết công thức bạn truy cập không đúng định dạng hợp lệ của Cookly."
            action={
              <Link
                href="/explore"
                className={buttonVariants({ variant: "primary", size: "sm" })}
              >
                Khám phá công thức
              </Link>
            }
          />
        </Container>
      </section>
    );
  }

  if (result.fetchStatus === "NOT_FOUND") {
    notFound();
  }

  if (!result.ok || !result.cookingMode) {
    return (
      <section className="py-12 sm:py-16">
        <Container size="narrow">
          <ErrorState
            title="Chưa thể tải chế độ nấu"
            message={
              result.errorMessage ??
              "Chưa thể kết nối tới máy chủ để mở chế độ nấu lúc này. Vui lòng thử lại sau."
            }
            action={
              <Link
                href={`/recipes/${encodeURIComponent(slug)}`}
                className={buttonVariants({ variant: "outline", size: "sm" })}
              >
                Quay lại công thức
              </Link>
            }
          />
        </Container>
      </section>
    );
  }

  return <CookingModeClientShell initialCookingMode={result.cookingMode} />;
}

export default function RecipeCookingModePage({
  params,
}: {
  params: Promise<{ slug: string }>;
}) {
  return (
    <Suspense fallback={<CookingModePageSkeleton />}>
      <CookingModeLoader params={params} />
    </Suspense>
  );
}
