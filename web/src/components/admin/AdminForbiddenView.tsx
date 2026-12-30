import { ShieldAlert, ArrowLeft, UserRound } from "lucide-react";
import Link from "next/link";
import { Badge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { Heading, Text } from "@/components/ui/typography";
import type { UserResponse } from "@/features/auth/types";

export interface AdminForbiddenViewProps {
  user: UserResponse | null;
  source?: "ROLE_CHECK" | "BACKEND_403";
}

export function AdminForbiddenView({
  user,
  source = "ROLE_CHECK",
}: AdminForbiddenViewProps) {
  const displayRoles =
    user && user.roles.length > 0
      ? user.roles.map((role) => `ROLE_${role}`).join(", ")
      : "ROLE_USER";

  const identityLabel = user
    ? user.fullName.trim() || user.email
    : "Tài khoản hiện tại";

  return (
    <section
      aria-labelledby="admin-forbidden-heading"
      className="flex min-h-screen items-center bg-background py-12"
    >
      <Container size="narrow">
        <Card
          variant="elevated"
          role="alert"
          className="border-danger/30 bg-surface text-center"
        >
          <CardContent className="flex flex-col items-center gap-4 p-8 sm:p-10">
            <div
              className="flex h-14 w-14 items-center justify-center rounded-full bg-danger-tint text-danger-ink"
              aria-hidden="true"
            >
              <ShieldAlert className="h-7 w-7" />
            </div>

            <div className="space-y-2">
              <p className="typo-section text-danger-ink">
                HTTP 403 — FORBIDDEN
              </p>
              <Heading id="admin-forbidden-heading" variant="h1" as="h1">
                Tài khoản không có quyền Quản trị viên
              </Heading>
            </div>

            <Text variant="body" className="max-w-lg text-text-muted">
              Bạn đang đăng nhập với tài khoản{" "}
              <strong className="font-semibold text-text-primary">
                {identityLabel}
              </strong>{" "}
              (
              <code className="rounded bg-surface-tint px-1.5 py-0.5 font-mono text-xs font-semibold text-text-primary">
                {displayRoles}
              </code>
              ).{" "}
              {source === "BACKEND_403"
                ? "Máy chủ Cookly Backend đã từ chối yêu cầu quản trị với mã 403 Forbidden."
                : "Khu vực quản trị và toàn bộ API /api/v1/admin/** được bảo vệ bằng quyền ROLE_ADMIN trên Spring Security."}
            </Text>

            <div className="flex flex-wrap items-center justify-center gap-2 pt-1">
              <Badge variant="danger">Từ chối truy cập khu vực Admin</Badge>
              <Badge variant="neutral">Bảo vệ bởi Backend @PreAuthorize</Badge>
            </div>

            <div className="mt-2 flex flex-wrap items-center justify-center gap-3">
              <Link
                href="/"
                className={buttonVariants({ variant: "primary", size: "md" })}
              >
                <ArrowLeft className="h-4 w-4" aria-hidden="true" />
                Quay lại Cookly
              </Link>
              <Link
                href="/profile"
                className={buttonVariants({ variant: "outline", size: "md" })}
              >
                <UserRound className="h-4 w-4" aria-hidden="true" />
                Hồ sơ cá nhân
              </Link>
            </div>
          </CardContent>
        </Card>
      </Container>
    </section>
  );
}
