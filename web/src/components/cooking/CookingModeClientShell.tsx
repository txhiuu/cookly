"use client";

import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { Container } from "@/components/ui/container";
import { ErrorState } from "@/components/ui/error-state";
import { useRecipeCookingModeQuery } from "@/features/cooking/use-cooking-mode-query";
import type { CookingModeResponse } from "@/features/recipes/types";
import { CookingModeView } from "./CookingModeView";

export interface CookingModeClientShellProps {
  initialCookingMode: CookingModeResponse;
}

export function CookingModeClientShell({
  initialCookingMode,
}: CookingModeClientShellProps) {
  const query = useRecipeCookingModeQuery(
    initialCookingMode.recipeId,
    initialCookingMode,
  );

  if (query.isError && !query.data) {
    return (
      <section className="py-12">
        <Container size="narrow">
          <ErrorState
            title="Chưa thể tải chế độ nấu"
            message={
              query.error instanceof Error
                ? query.error.message
                : "Không thể tải dữ liệu chế độ nấu từ máy chủ."
            }
            onRetry={() => void query.refetch()}
            action={
              <Link
                href="/explore"
                className={buttonVariants({ variant: "outline", size: "sm" })}
              >
                Quay lại Khám phá
              </Link>
            }
          />
        </Container>
      </section>
    );
  }

  return <CookingModeView cookingMode={query.data} />;
}
