"use client";

import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { Container } from "@/components/ui/container";
import { ErrorState } from "@/components/ui/error-state";

export interface AppErrorProps {
  error: Error & { digest?: string };
  reset: () => void;
}

export default function AppError({ reset }: AppErrorProps) {
  return (
    <section className="py-14 sm:py-20">
      <Container size="narrow">
        <ErrorState
          title="Không thể tải trang lúc này"
          message="Đã xảy ra sự cố tạm thời khi hiển thị nội dung. Vui lòng thử lại hoặc quay về trang chủ Cookly."
          retryLabel="Thử lại"
          onRetry={() => reset()}
          action={
            <Link
              href="/"
              className={buttonVariants({ variant: "outline", size: "sm" })}
            >
              Về trang chủ
            </Link>
          }
        />
      </Container>
    </section>
  );
}
