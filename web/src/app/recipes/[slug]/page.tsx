import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { cache, Suspense } from "react";
import {
  RecipeDetailSkeleton,
  RecipeDetailView,
} from "@/components/recipes/RecipeDetailView";
import { buttonVariants } from "@/components/ui/button";
import { Container } from "@/components/ui/container";
import { ErrorState } from "@/components/ui/error-state";
import { fetchPublicRecipeDetail } from "@/features/recipes/public-recipes-api";

const getCachedPublicRecipeDetail = cache(async (slug: string) =>
  fetchPublicRecipeDetail(slug),
);

export async function generateMetadata({
  params,
}: {
  params: Promise<{ slug: string }>;
}): Promise<Metadata> {
  const { slug } = await params;
  const result = await getCachedPublicRecipeDetail(slug);

  if (result.ok && result.recipe) {
    return {
      title: result.recipe.title,
      description:
        result.recipe.summary ??
        `Hướng dẫn chi tiết cách làm ${result.recipe.title} với nguyên liệu rõ ràng và từng bước nấu dễ theo dõi trên Cookly.`,
    };
  }

  if (result.fetchStatus === "INVALID_SLUG") {
    return {
      title: "Đường dẫn công thức không hợp lệ",
      robots: {
        index: false,
        follow: false,
      },
    };
  }

  if (result.fetchStatus === "NOT_FOUND") {
    return {
      title: "Không tìm thấy công thức",
    };
  }

  return {
    title: "Chi tiết công thức",
  };
}

async function RecipeDetailLoader({
  params,
}: {
  params: Promise<{ slug: string }>;
}) {
  const { slug } = await params;
  const result = await getCachedPublicRecipeDetail(slug);

  if (result.fetchStatus === "INVALID_SLUG") {
    return (
      <section className="py-12 sm:py-18">
        <Container size="narrow">
          <ErrorState
            title="Đường dẫn công thức không hợp lệ"
            message="Liên kết công thức bạn truy cập không đúng định dạng hợp lệ của Cookly. Vui lòng kiểm tra lại hoặc quay về trang khám phá."
            action={
              <>
                <Link
                  href="/explore"
                  className={buttonVariants({ variant: "primary", size: "sm" })}
                >
                  Khám phá công thức
                </Link>
                <Link
                  href="/"
                  className={buttonVariants({ variant: "outline", size: "sm" })}
                >
                  Về trang chủ
                </Link>
              </>
            }
          />
        </Container>
      </section>
    );
  }

  if (result.fetchStatus === "NOT_FOUND") {
    notFound();
  }

  if (!result.ok || !result.recipe) {
    return (
      <section className="py-12 sm:py-18">
        <Container size="narrow">
          <ErrorState
            title="Chưa thể tải chi tiết công thức"
            message={
              result.errorMessage ??
              "Chưa thể kết nối tới máy chủ công thức lúc này. Vui lòng thử lại sau ít phút."
            }
            action={
              <>
                <Link
                  href={`/recipes/${encodeURIComponent(slug)}`}
                  className={buttonVariants({ variant: "secondary", size: "sm" })}
                >
                  Thử tải lại
                </Link>
                <Link
                  href="/explore"
                  className={buttonVariants({ variant: "outline", size: "sm" })}
                >
                  Quay lại Khám phá
                </Link>
              </>
            }
          />
        </Container>
      </section>
    );
  }

  return <RecipeDetailView recipe={result.recipe} />;
}

export default function RecipeDetailPage({
  params,
}: {
  params: Promise<{ slug: string }>;
}) {
  return (
    <Suspense fallback={<RecipeDetailSkeleton />}>
      <RecipeDetailLoader params={params} />
    </Suspense>
  );
}
