import Link from "next/link";
import { Suspense } from "react";
import { Container } from "@/components/ui/container";
import { Skeleton } from "@/components/ui/skeleton";
import { SiteHeaderClient } from "./SiteHeaderClient";

function HeaderControlsFallback() {
  return (
    <div className="flex items-center gap-2" aria-hidden="true">
      <Skeleton rounded="full" className="h-9 w-9" />
      <Skeleton rounded="md" className="hidden h-9.5 w-40 lg:block" />
    </div>
  );
}

export function SiteHeader() {
  return (
    <header className="sticky top-0 z-40 border-b border-border bg-surface/92 backdrop-blur-sm">
      <Container className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 py-3.5">
        <div className="flex min-w-0 flex-col gap-0.5 xl:flex-row xl:items-baseline xl:gap-3">
          <Link
            href="/"
            className="font-serif text-2xl font-semibold tracking-tight text-text-primary transition-colors hover:text-sage-ink"
          >
            COOKLY
          </Link>
          <p className="truncate text-xs text-text-muted sm:text-sm lg:hidden xl:block">
            Mỗi món ngon – Một câu chuyện
          </p>
        </div>

        <Suspense fallback={<HeaderControlsFallback />}>
          <SiteHeaderClient />
        </Suspense>
      </Container>
    </header>
  );
}
