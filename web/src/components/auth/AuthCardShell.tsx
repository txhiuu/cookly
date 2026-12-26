import { ShieldCheck, Sparkles, UtensilsCrossed } from "lucide-react";
import Link from "next/link";
import type { ReactNode } from "react";
import { Badge } from "@/components/ui/badge";
import { Card, CardContent } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";

export interface AuthCardShellProps {
  badgeLabel: string;
  title: string;
  description: string;
  editorialHeading: string;
  editorialBody: string;
  footerPrompt: ReactNode;
  children: ReactNode;
}

const EDITORIAL_HIGHLIGHTS = [
  {
    icon: UtensilsCrossed,
    title: "Chuẩn vị bếp nhà Việt",
    description:
      "Khám phá công thức từng bước rõ ràng, định lượng chuẩn xác và chế độ vào bếp tập trung.",
  },
  {
    icon: ShieldCheck,
    title: "Phiên đăng nhập an toàn",
    description:
      "Xác thực JWT và bảo vệ CSRF hai lớp cho cả trình duyệt web và ứng dụng di động sắp tới.",
  },
  {
    icon: Sparkles,
    title: "Đồng bộ xuyên suốt",
    description:
      "Đăng nhập một tài khoản Cookly thống nhất để sẵn sàng cho các tính năng cá nhân hóa tiếp theo.",
  },
] as const;

export function AuthCardShell({
  badgeLabel,
  title,
  description,
  editorialHeading,
  editorialBody,
  footerPrompt,
  children,
}: AuthCardShellProps) {
  return (
    <section className="py-8 sm:py-12 lg:py-14">
      <Container>
        <div className="mx-auto grid max-w-5xl items-start gap-6 lg:grid-cols-12 lg:gap-10">
          {/* Form Column first on mobile so keyboard/touch users land immediately on fields */}
          <div className="order-1 lg:order-2 lg:col-span-7">
            <Card variant="elevated" className="overflow-hidden">
              <CardContent className="p-6 sm:p-8">
                <div className="space-y-2 border-b border-border pb-5">
                  <Badge variant="sage">{badgeLabel}</Badge>
                  <Heading variant="h1" as="h1" className="pt-1">
                    {title}
                  </Heading>
                  <Text variant="body-sm" muted>
                    {description}
                  </Text>
                </div>

                <div className="pt-6">{children}</div>

                <div className="mt-6 border-t border-border pt-5 text-sm text-text-muted">
                  {footerPrompt}
                </div>
              </CardContent>
            </Card>
          </div>

          {/* Warm Editorial Context Column */}
          <aside
            aria-label="Giới thiệu tài khoản Cookly"
            className="order-2 lg:order-1 lg:col-span-5"
          >
            <Card variant="tint" className="h-full">
              <CardContent className="flex h-full flex-col justify-between gap-6 p-6 sm:p-7">
                <div>
                  <Link
                    href="/"
                    className="inline-flex items-baseline gap-2 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-terracotta"
                  >
                    <span className="font-serif text-xl font-bold tracking-tight text-text-primary">
                      COOKLY
                    </span>
                    <span className="text-xs font-medium text-text-muted">
                      Mỗi món ngon – Một câu chuyện
                    </span>
                  </Link>

                  <Heading variant="h2" as="h2" className="mt-5">
                    {editorialHeading}
                  </Heading>
                  <Text variant="body-sm" muted className="mt-2.5">
                    {editorialBody}
                  </Text>

                  <ul className="mt-6 space-y-4">
                    {EDITORIAL_HIGHLIGHTS.map((item) => {
                      const Icon = item.icon;
                      return (
                        <li key={item.title} className="flex items-start gap-3">
                          <span
                            aria-hidden="true"
                            className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-full border border-sage/30 bg-sage-tint text-sage-ink"
                          >
                            <Icon className="h-4 w-4" />
                          </span>
                          <div>
                            <p className="text-sm font-semibold text-text-primary">
                              {item.title}
                            </p>
                            <p className="mt-0.5 text-xs leading-relaxed text-text-muted">
                              {item.description}
                            </p>
                          </div>
                        </li>
                      );
                    })}
                  </ul>
                </div>

                <div className="rounded-[var(--radius-control)] border border-border bg-surface px-4 py-3 text-xs leading-relaxed text-text-muted">
                  Bạn muốn xem công thức ngay?{" "}
                  <Link
                    href="/explore"
                    className="font-semibold text-terracotta-ink underline-offset-4 hover:underline"
                  >
                    Khám phá thư viện công thức công khai
                  </Link>{" "}
                  mà không cần đăng nhập.
                </div>
              </CardContent>
            </Card>
          </aside>
        </div>
      </Container>
    </section>
  );
}

export function AuthCardSkeleton() {
  return (
    <section aria-busy="true" aria-label="Đang tải biểu mẫu xác thực" className="py-10 sm:py-14">
      <Container>
        <div className="mx-auto grid max-w-5xl gap-6 lg:grid-cols-12 lg:gap-10">
          <div className="lg:col-span-5">
            <Card variant="tint">
              <CardContent className="space-y-4 p-6 sm:p-7">
                <Skeleton className="h-6 w-40" />
                <Skeleton className="h-8 w-3/4" />
                <Skeleton className="h-4 w-full" />
                <Skeleton className="h-16 w-full" />
                <Skeleton className="h-16 w-full" />
              </CardContent>
            </Card>
          </div>
          <div className="lg:col-span-7">
            <Card variant="elevated">
              <CardContent className="space-y-5 p-6 sm:p-8">
                <Skeleton rounded="full" className="h-6 w-28" />
                <Skeleton className="h-9 w-56" />
                <Skeleton className="h-4 w-80" />
                <Skeleton className="h-11 w-full" />
                <Skeleton className="h-11 w-full" />
                <Skeleton className="h-12 w-full" />
              </CardContent>
            </Card>
          </div>
        </div>
      </Container>
    </section>
  );
}
