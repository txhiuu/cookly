"use client";

import { useQueryClient } from "@tanstack/react-query";
import { LogIn, ArrowLeft, ShieldCheck } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type ReactNode,
} from "react";
import { useAuth } from "@/components/providers/AuthProvider";
import { Badge } from "@/components/ui/badge";
import { buttonVariants } from "@/components/ui/button";
import { Card, CardContent } from "@/components/ui/card";
import { Container } from "@/components/ui/container";
import { Skeleton } from "@/components/ui/skeleton";
import { Heading, Text } from "@/components/ui/typography";
import type { UserResponse } from "@/features/auth/types";
import { sanitizeAuthRedirectPath } from "@/features/auth/auth-schemas";
import { queryKeys } from "@/lib/query-keys";
import { AdminForbiddenView } from "./AdminForbiddenView";

interface AdminAccessContextValue {
  user: UserResponse;
  reportBackendForbidden: () => void;
}

const AdminAccessContext = createContext<AdminAccessContextValue | null>(null);

export function useAdminSession(): AdminAccessContextValue {
  const ctx = useContext(AdminAccessContext);
  if (!ctx) {
    throw new Error("useAdminSession must be used within AdminAccessGate");
  }
  return ctx;
}

export function hasAdminRole(user: UserResponse | null | undefined): boolean {
  if (!user || !Array.isArray(user.roles)) {
    return false;
  }
  return user.roles.includes("ADMIN");
}

function buildLoginRedirectHref(pathname: string | null): string {
  const safeTarget = sanitizeAuthRedirectPath(pathname, "/admin");
  return `/login?redirect=${encodeURIComponent(safeTarget)}`;
}

function AdminLoadingShell() {
  return (
    <div
      aria-busy="true"
      aria-label="Đang xác thực phiên Quản trị viên"
      className="flex min-h-screen bg-background"
    >
      <aside
        aria-hidden="true"
        className="hidden w-[268px] shrink-0 flex-col justify-between border-r border-border bg-surface p-5 lg:flex"
      >
        <div className="space-y-6">
          <Skeleton className="h-10 w-36" />
          <div className="space-y-2.5">
            <Skeleton className="h-10 w-full" />
            <Skeleton className="h-10 w-full" />
            <Skeleton className="h-10 w-full" />
          </div>
        </div>
        <Skeleton className="h-14 w-full" />
      </aside>

      <div className="flex min-w-0 flex-1 flex-col">
        <div className="flex h-16 items-center justify-between border-b border-border bg-surface px-4 sm:px-6 lg:px-8">
          <Skeleton className="h-6 w-48" />
          <Skeleton rounded="full" className="h-7 w-28" />
        </div>
        <div className="mx-auto w-full max-w-[1320px] space-y-6 p-4 sm:p-6 lg:p-8">
          <div className="space-y-2">
            <Skeleton className="h-4 w-44" />
            <Skeleton className="h-9 w-64" />
          </div>
          <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
            {[1, 2, 3, 4].map((idx) => (
              <div
                key={idx}
                className="rounded-[var(--radius-card)] border border-border bg-surface p-5"
              >
                <Skeleton className="h-4 w-24" />
                <Skeleton className="mt-3 h-8 w-16" />
                <Skeleton className="mt-4 h-6 w-full" />
              </div>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}

interface AdminLoginRedirectViewProps {
  loginHref: string;
  hasSessionError: boolean;
}

function AdminLoginRedirectView({
  loginHref,
  hasSessionError,
}: AdminLoginRedirectViewProps) {
  return (
    <section
      aria-labelledby="admin-login-required-heading"
      className="flex min-h-screen items-center bg-background py-12"
    >
      <Container size="narrow">
        <Card variant="elevated" className="text-center">
          <CardContent className="flex flex-col items-center gap-4 p-8 sm:p-10">
            <div
              className="flex h-12 w-12 items-center justify-center rounded-full bg-sage-tint text-sage-ink"
              aria-hidden="true"
            >
              <ShieldCheck className="h-6 w-6" />
            </div>

            <div className="space-y-2">
              <Badge variant="outline">Yêu cầu đăng nhập Quản trị viên</Badge>
              <Heading id="admin-login-required-heading" variant="h1" as="h1">
                {hasSessionError
                  ? "Phiên làm việc đã hết hạn"
                  : "Vui lòng đăng nhập để tiếp tục"}
              </Heading>
            </div>

            <Text variant="body" muted className="max-w-md">
              Đang chuyển hướng tới trang đăng nhập Cookly. Sau khi xác thực
              bằng tài khoản có quyền Quản trị viên, bạn sẽ quay lại khu vực
              này.
            </Text>

            <div className="mt-2 flex flex-wrap items-center justify-center gap-3">
              <Link
                href={loginHref}
                className={buttonVariants({ variant: "primary", size: "md" })}
              >
                <LogIn className="h-4 w-4" aria-hidden="true" />
                Đi tới trang đăng nhập
              </Link>
              <Link
                href="/"
                className={buttonVariants({ variant: "outline", size: "md" })}
              >
                <ArrowLeft className="h-4 w-4" aria-hidden="true" />
                Về trang chủ
              </Link>
            </div>
          </CardContent>
        </Card>
      </Container>
    </section>
  );
}

export interface AdminAccessGateProps {
  children: ReactNode;
}

/**
 * Enforces UI navigation and session gating for `/admin/**` without ever replacing Backend RBAC.
 * Distinct states:
 * 1. `isHydrating`: render skeleton shell without flashing protected Dashboard data.
 * 2. Unauthenticated / session expired: redirect once to `/login?redirect=...`.
 * 3. Authenticated USER (missing `ADMIN` role): render `AdminForbiddenView`.
 * 4. Backend HTTP 403 reported by Admin API: switch immediately to `AdminForbiddenView`.
 * 5. Authenticated ADMIN: clear prior session admin cache on identity changes and render Admin Studio.
 */
export function AdminAccessGate({ children }: AdminAccessGateProps) {
  const pathname = usePathname();
  const router = useRouter();
  const queryClient = useQueryClient();
  const { user, isAuthenticated, isHydrating, authError } = useAuth();

  const [forbiddenByUserKey, setForbiddenByUserKey] = useState<string | null>(
    null,
  );
  const redirectedTargetRef = useRef<string | null>(null);
  const previousUserIdRef = useRef<string | null>(null);

  const loginHref = buildLoginRedirectHref(pathname);
  const isAdmin = Boolean(isAuthenticated && user && hasAdminRole(user));
  const currentUserId = isAuthenticated && user ? user.id : null;
  const backendReportedForbidden =
    Boolean(currentUserId) && forbiddenByUserKey === currentUserId;

  useEffect(() => {
    const prevId = previousUserIdRef.current;
    if (!isAuthenticated || !isAdmin || (prevId && prevId !== currentUserId)) {
      queryClient.removeQueries({ queryKey: queryKeys.admin.all });
    }
    previousUserIdRef.current = currentUserId;
  }, [currentUserId, isAdmin, isAuthenticated, queryClient]);

  useEffect(() => {
    if (isHydrating || isAuthenticated) {
      if (isAuthenticated) {
        redirectedTargetRef.current = null;
      }
      return;
    }

    if (redirectedTargetRef.current === loginHref) {
      return;
    }
    redirectedTargetRef.current = loginHref;
    router.replace(loginHref);
  }, [isAuthenticated, isHydrating, loginHref, router]);

  const reportBackendForbidden = useCallback(() => {
    if (currentUserId) {
      queryClient.removeQueries({ queryKey: queryKeys.admin.all });
      setForbiddenByUserKey(currentUserId);
    }
  }, [currentUserId, queryClient]);

  const contextValue = useMemo<AdminAccessContextValue | null>(() => {
    if (!user || !isAdmin) {
      return null;
    }
    return {
      user,
      reportBackendForbidden,
    };
  }, [isAdmin, reportBackendForbidden, user]);

  if (isHydrating) {
    return <AdminLoadingShell />;
  }

  if (!isAuthenticated || !user) {
    return (
      <AdminLoginRedirectView
        loginHref={loginHref}
        hasSessionError={Boolean(authError && !authError.isAborted)}
      />
    );
  }

  if (!isAdmin) {
    return <AdminForbiddenView user={user} source="ROLE_CHECK" />;
  }

  if (backendReportedForbidden) {
    return <AdminForbiddenView user={user} source="BACKEND_403" />;
  }

  if (!contextValue) {
    return <AdminLoadingShell />;
  }

  return (
    <AdminAccessContext.Provider value={contextValue}>
      {children}
    </AdminAccessContext.Provider>
  );
}
