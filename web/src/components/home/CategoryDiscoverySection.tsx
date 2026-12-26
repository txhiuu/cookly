import { ArrowRight } from "lucide-react";
import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { Container } from "@/components/ui/container";
import { EmptyState } from "@/components/ui/empty-state";
import { ErrorState } from "@/components/ui/error-state";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import { fetchPublicCategories } from "@/features/categories/public-categories-api";
import type { PublicCategoriesFetchResult } from "@/features/categories/types";
import { buildExploreHref } from "@/features/recipes/recipe-directory-params";

export function CategoryDiscoverySkeleton() {
  return (
    <section
      id="categories"
      aria-busy="true"
      aria-label="Đang tải Khám phá theo danh mục"
      className="scroll-mt-20 border-t border-border bg-surface-tint py-12 sm:py-16"
    >
      <Container className="space-y-8">
        <div className="max-w-2xl space-y-2.5">
          <Skeleton className="h-4 w-32" />
          <Skeleton className="h-9 w-72 max-w-full" />
          <Skeleton className="h-5 w-80 max-w-full" />
        </div>

        <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
          {[0, 1, 2, 3].map((idx) => (
            <div
              key={idx}
              className="rounded-[var(--radius-card)] border border-border bg-surface p-3"
            >
              <Skeleton rounded="md" className="aspect-4/3 w-full" />
              <div className="mt-3 space-y-2 p-2">
                <Skeleton className="h-5 w-2/3" />
                <Skeleton className="h-4 w-full" />
              </div>
            </div>
          ))}
        </div>
      </Container>
    </section>
  );
}

export function CategoryDiscoveryContent({
  result,
}: {
  result: PublicCategoriesFetchResult;
}) {
  return (
    <section
      id="categories"
      aria-labelledby="categories-heading"
      className="scroll-mt-20 border-t border-border bg-surface-tint py-12 sm:py-16"
    >
      <Container className="space-y-8">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div className="max-w-2xl">
            <p className="typo-section text-sage-ink">Danh mục món ăn</p>
            <Heading variant="h1" as="h2" id="categories-heading" className="mt-2">
              Khám phá theo danh mục
            </Heading>
            <Text variant="body" muted className="mt-2 text-text-muted">
              Chọn phong cách món ăn phù hợp với bữa cơm gia đình hôm nay.
            </Text>
          </div>

          <Link
            href="/explore"
            className={buttonVariants({
              variant: "outline",
              size: "sm",
              className: "gap-1.5",
            })}
          >
            <span>Tất cả công thức</span>
            <ArrowRight className="h-4 w-4" aria-hidden="true" />
          </Link>
        </div>

        {!result.ok ? (
          <ErrorState
            title="Chưa thể tải danh mục món ăn"
            message={
              result.errorMessage ??
              "Hệ thống tạm thời chưa kết nối được tới máy chủ danh mục. Vui lòng thử lại sau ít phút."
            }
          />
        ) : result.items.length === 0 ? (
          <EmptyState
            title="Chưa có danh mục món ăn"
            description="Các danh mục món ăn đang hoạt động sẽ xuất hiện tại đây khi được thiết lập trên hệ thống."
          />
        ) : (
          <div className="grid gap-5 sm:grid-cols-2 lg:grid-cols-4">
            {result.items.map((category) => (
              <article key={category.id} aria-label={category.name} className="h-full">
                <Link
                  href={buildExploreHref({ category: category.slug })}
                  className="group block h-full rounded-[var(--radius-card)] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
                >
                  <Card
                    variant="surface"
                    interactive
                    className="flex h-full flex-col overflow-hidden"
                  >
                    <div className="p-3 pb-0">
                      <CloudinaryImage
                        src={category.imageUrl}
                        alt={category.name}
                        aspectRatio="4/3"
                        sizes="(max-width: 640px) 100vw, (max-width: 1024px) 50vw, 25vw"
                        fallbackLabel={category.name}
                      />
                    </div>
                    <CardContent className="flex flex-1 flex-col justify-between p-4 sm:p-5">
                      <div>
                        <Heading
                          variant="h3"
                          as="h3"
                          className="line-clamp-1 transition-colors group-hover:text-sage-ink"
                        >
                          {category.name}
                        </Heading>
                        {category.description && (
                          <Text
                            variant="body-sm"
                            muted
                            className="mt-1.5 line-clamp-2 text-text-muted"
                          >
                            {category.description}
                          </Text>
                        )}
                      </div>
                      <p className="mt-3 inline-flex items-center gap-1 text-xs font-semibold text-sage-ink">
                        <span>Khám phá danh mục</span>
                        <ArrowRight
                          className="h-3.5 w-3.5 transition-transform group-hover:translate-x-0.5"
                          aria-hidden="true"
                        />
                      </p>
                    </CardContent>
                  </Card>
                </Link>
              </article>
            ))}
          </div>
        )}
      </Container>
    </section>
  );
}

/**
 * Server Component streaming active dish categories from `GET /api/v1/categories`.
 */
export async function CategoryDiscoverySection() {
  const result = await fetchPublicCategories({
    page: 0,
    size: 8,
    sort: "sortOrder,asc",
  });

  return <CategoryDiscoveryContent result={result} />;
}
