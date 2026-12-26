"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { ArrowRight, LogIn, Mail, Lock } from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useForm } from "react-hook-form";
import { useAuth } from "@/components/providers/AuthProvider";
import { Button, buttonVariants } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import {
  loginFormSchema,
  mapAuthApiError,
  sanitizeAuthRedirectPath,
  toLoginPayload,
  type LoginFormValues,
  type MappedAuthError,
} from "@/features/auth/auth-schemas";
import type { AuthSessionResult } from "@/features/auth/types";
import { AuthCardShell, AuthCardSkeleton } from "./AuthCardShell";
import { PasswordInput } from "./PasswordInput";

export interface LoginFormProps {
  onSuccess?: (result: AuthSessionResult) => void;
}

export function LoginForm({ onSuccess }: LoginFormProps) {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { user, isAuthenticated, isHydrating, login } = useAuth();

  const rawRedirect = searchParams.get("redirect");
  const safeRedirect = sanitizeAuthRedirectPath(rawRedirect, "/profile");
  const registerHref = rawRedirect
    ? `/register?redirect=${encodeURIComponent(safeRedirect)}`
    : "/register";

  const [serverError, setServerError] = useState<MappedAuthError | null>(null);
  const submittingRef = useRef(false);

  const {
    register: registerField,
    handleSubmit,
    clearErrors,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<LoginFormValues>({
    resolver: zodResolver(loginFormSchema),
    defaultValues: {
      email: "",
      password: "",
    },
  });

  useEffect(() => {
    if (!isHydrating && isAuthenticated && user) {
      router.replace(safeRedirect);
    }
  }, [isAuthenticated, isHydrating, router, safeRedirect, user]);

  if (isHydrating) {
    return <AuthCardSkeleton />;
  }

  if (isAuthenticated && user) {
    return (
      <AuthCardShell
        badgeLabel="Phiên đăng nhập đang hoạt động"
        title="Bạn đã đăng nhập"
        description="Hệ thống đang chuyển bạn tới trang đích đã chọn."
        editorialHeading="Chào mừng trở lại gian bếp Cookly"
        editorialBody="Phiên làm việc của bạn đã được khôi phục an toàn."
        footerPrompt={
          <span>
            Muốn xem thông tin tài khoản?{" "}
            <Link
              href="/profile"
              className="font-semibold text-terracotta-ink underline-offset-4 hover:underline"
            >
              Đi tới hồ sơ cá nhân
            </Link>
          </span>
        }
      >
        <div className="space-y-4">
          <FeedbackBanner
            tone="success"
            title={`Xin chào, ${user.fullName}`}
            message="Phiên đăng nhập Cookly của bạn đang hoạt động."
          />
          <div className="flex flex-wrap gap-3">
            <Link
              href={safeRedirect}
              className={buttonVariants({ variant: "primary", size: "md" })}
            >
              Tiếp tục ngay
              <ArrowRight className="h-4 w-4" aria-hidden="true" />
            </Link>
            <Link
              href="/profile"
              className={buttonVariants({ variant: "outline", size: "md" })}
            >
              Xem hồ sơ
            </Link>
          </div>
        </div>
      </AuthCardShell>
    );
  }

  const onValidSubmit = async (values: LoginFormValues) => {
    if (submittingRef.current) {
      return;
    }
    submittingRef.current = true;
    setServerError(null);
    clearErrors();

    try {
      const result = await login(toLoginPayload(values));
      onSuccess?.(result);
      router.replace(safeRedirect);
    } catch (error) {
      const mapped = mapAuthApiError(error, "login");
      setServerError(mapped);
      if (mapped.fieldErrors.email) {
        setError("email", {
          type: "server",
          message: mapped.fieldErrors.email,
        });
      }
      if (mapped.fieldErrors.password) {
        setError("password", {
          type: "server",
          message: mapped.fieldErrors.password,
        });
      }
    } finally {
      submittingRef.current = false;
    }
  };

  const pending = isSubmitting;

  return (
    <AuthCardShell
      badgeLabel="Tài khoản Cookly"
      title="Đăng nhập"
      description="Nhập email và mật khẩu để truy cập tài khoản Cookly của bạn."
      editorialHeading="Chào mừng trở lại gian bếp Cookly"
      editorialBody="Lưu lại nhịp nấu quen thuộc và quản lý phiên đăng nhập an toàn trên mọi thiết bị."
      footerPrompt={
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span>
            Chưa có tài khoản Cookly?{" "}
            <Link
              href={registerHref}
              className="font-semibold text-terracotta-ink underline-offset-4 hover:underline"
            >
              Đăng ký ngay
            </Link>
          </span>
          <Link
            href="/"
            className="text-xs font-medium text-text-secondary hover:text-text-primary"
          >
            Về trang chủ
          </Link>
        </div>
      }
    >
      <form
        method="post"
        noValidate
        onSubmit={(event) => {
          void handleSubmit(onValidSubmit)(event);
        }}
        className="space-y-5"
      >
        {serverError && (
          <FeedbackBanner
            tone={serverError.tone}
            title={serverError.bannerTitle}
            message={serverError.bannerMessage}
          />
        )}

        <FormField
          label="Email"
          htmlFor="login-email"
          required
          error={errors.email?.message}
        >
          <Input
            id="login-email"
            type="email"
            autoComplete="email"
            inputMode="email"
            placeholder="ban@cookly.vn"
            disabled={pending}
            invalid={Boolean(errors.email)}
            aria-describedby={errors.email ? "login-email-error" : undefined}
            leftIcon={<Mail className="h-4 w-4" />}
            {...registerField("email")}
          />
        </FormField>

        <FormField
          label="Mật khẩu"
          htmlFor="login-password"
          required
          error={errors.password?.message}
        >
          <PasswordInput
            id="login-password"
            autoComplete="current-password"
            placeholder="Nhập mật khẩu của bạn"
            disabled={pending}
            invalid={Boolean(errors.password)}
            aria-describedby={
              errors.password ? "login-password-error" : undefined
            }
            leftIcon={<Lock className="h-4 w-4" />}
            {...registerField("password")}
          />
        </FormField>

        <Button
          type="submit"
          variant="primary"
          size="lg"
          fullWidth
          isLoading={pending}
          loadingLabel="Đang đăng nhập..."
          leftIcon={<LogIn className="h-4 w-4" />}
        >
          Đăng nhập
        </Button>

        <p className="text-xs leading-relaxed text-text-muted">
          Cookly sử dụng bảo vệ CSRF hai lớp và giữ phiên làm việc an toàn qua
          HttpOnly Refresh Cookie.
        </p>
      </form>
    </AuthCardShell>
  );
}
