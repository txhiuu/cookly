import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { Container } from "@/components/ui/container";
import { Heading, Text } from "@/components/ui/typography";

export default function RecipeNotFoundPage() {
  return (
    <section className="py-14 sm:py-22">
      <Container size="narrow">
        <div className="rounded-[var(--radius-panel)] border border-border bg-surface px-6 py-12 text-center shadow-soft sm:px-10">
          <p className="typo-section text-terracotta-ink tabular-nums">
            Lỗi 404 • Công thức không tồn tại
          </p>
          <Heading variant="h1" className="mt-3">
            Không tìm thấy công thức bạn yêu cầu
          </Heading>
          <Text
            variant="body"
            muted
            className="mx-auto mt-3 max-w-md text-text-muted"
          >
            Công thức có thể chưa được xuất bản, đã thay đổi đường dẫn hoặc
            không còn khả dụng công khai trên Cookly.
          </Text>
          <div className="mt-7 flex flex-wrap items-center justify-center gap-3">
            <Link
              href="/explore"
              className={buttonVariants({ variant: "primary", size: "md" })}
            >
              Khám phá công thức khác
            </Link>
            <Link
              href="/"
              className={buttonVariants({ variant: "outline", size: "md" })}
            >
              Về trang chủ
            </Link>
          </div>
        </div>
      </Container>
    </section>
  );
}
