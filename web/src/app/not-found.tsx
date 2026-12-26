import Link from "next/link";
import { buttonVariants } from "@/components/ui/button";
import { Container } from "@/components/ui/container";
import { Heading, Text } from "@/components/ui/typography";

export default function NotFoundPage() {
  return (
    <section className="py-16 sm:py-24">
      <Container size="narrow">
        <div className="rounded-[var(--radius-panel)] border border-border bg-surface px-6 py-12 text-center shadow-soft sm:px-10">
          <p className="typo-section text-terracotta-ink tabular-nums">
            Lỗi 404
          </p>
          <Heading variant="h1" className="mt-3">
            Không tìm thấy trang bạn yêu cầu
          </Heading>
          <Text variant="body" muted className="mx-auto mt-3 max-w-md text-text-muted">
            Đường dẫn có thể đã thay đổi hoặc nội dung hiện không còn khả dụng.
            Hãy quay về trang chủ để tiếp tục khám phá cùng Cookly.
          </Text>
          <div className="mt-7 flex flex-wrap items-center justify-center gap-3">
            <Link
              href="/"
              className={buttonVariants({ variant: "primary", size: "md" })}
            >
              Quay về trang chủ
            </Link>
          </div>
        </div>
      </Container>
    </section>
  );
}
