"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import {
  ArrowRight,
  AtSign,
  Check,
  Circle,
  Lock,
  Mail,
  User,
  UserPlus,
} from "lucide-react";
import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { useAuth } from "@/components/providers/AuthProvider";
import { Button, buttonVariants } from "@/components/ui/button";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import {
  evaluatePasswordPolicy,
  mapAuthApiError,
  registerFormSchema,
  sanitizeAuthRedirectPath,
  toRegisterPayload,
  type MappedAuthError,
  type RegisterFormValues,
} from "@/features/auth/auth-schemas";
import type { AuthSessionResult } from "@/features/auth/types";
import { cn } from "@/lib/cn";
import { AuthCardShell, AuthCardSkeleton } from "./AuthCardShell";
import { PasswordInput } from "./PasswordInput";

export interface RegisterFormProps {
  onSuccess?: (result: AuthSessionResult) => void;
}

export function RegisterForm({ onSuccess }: RegisterFormProps) {
  const router = useRouter();
  const searchParams = useSearchParams();
  const { user, isAuthenticated, isHydrating, register: registerAccount } =
    useAuth();

  const rawRedirect = searchParams.get("redirect");
  const safeRedirect = sanitizeAuthRedirectPath(rawRedirect, "/profile");
  const loginHref = rawRedirect
    ? `/login?redirect=${encodeURIComponent(safeRedirect)}`
    : "/login";

  const [serverError, setServerError] = useState<MappedAuthError | null>(null);
  const submittingRef = useRef(false);

  const {
    register: registerField,
    control,
    handleSubmit,
    clearErrors,
    setError,
    formState: { errors, isSubmitting },
  } = useForm<RegisterFormValues>({
    resolver: zodResolver(registerFormSchema),
    defaultValues: {
      fullName: "",
      email: "",
      username: "",
      password: "",
      confirmPassword: "",
    },
  });

  const watchedPassword = useWatch({
    control,
    name: "password",
    defaultValue: "",
  });
  const passwordChecks = evaluatePasswordPolicy(watchedPassword ?? "");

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
        title="Bạn đã có phiên đăng nhập"
        description="Hệ thống đang chuyển bạn tới trang hồ sơ cá nhân."
        editorialHeading="Gian bếp Cookly đang chờ bạn"
        editorialBody="Tài khoản của bạn đã sẵn sàng sử dụng."
        footerPrompt={
          <span>
            Quay lại{" "}
            <Link
              href="/profile"
              className="font-semibold text-terracotta-ink underline-offset-4 hover:underline"
            >
              Hồ sơ cá nhân
            </Link>
          </span>
        }
      >
        <div className="space-y-4">
          <FeedbackBanner
            tone="success"
            title={`Xin chào, ${user.fullName}`}
            message="Bạn hiện đã đăng nhập vào Cookly."
          />
          <Link
            href={safeRedirect}
            className={buttonVariants({ variant: "primary", size: "md" })}
          >
            Đi tới trang cá nhân
            <ArrowRight className="h-4 w-4" aria-hidden="true" />
          </Link>
        </div>
      </AuthCardShell>
    );
  }

  const onValidSubmit = async (values: RegisterFormValues) => {
    if (submittingRef.current) {
      return;
    }
    submittingRef.current = true;
    setServerError(null);
    clearErrors();

    try {
      const result = await registerAccount(toRegisterPayload(values));
      onSuccess?.(result);
      router.replace(safeRedirect);
    } catch (error) {
      const mapped = mapAuthApiError(error, "register");
      setServerError(mapped);
      for (const fieldName of [
        "fullName",
        "email",
        "username",
        "password",
      ] as const) {
        const fieldMsg = mapped.fieldErrors[fieldName];
        if (fieldMsg) {
          setError(fieldName, { type: "server", message: fieldMsg });
        }
      }
    } finally {
      submittingRef.current = false;
    }
  };

  const pending = isSubmitting;
  const policyItems = [
    {
      label: "Độ dài từ 8 đến 100 ký tự",
      met: passwordChecks.minLength && passwordChecks.maxLength,
    },
    { label: "Ít nhất 1 chữ in hoa (A–Z)", met: passwordChecks.hasUpper },
    { label: "Ít nhất 1 chữ thường (a–z)", met: passwordChecks.hasLower },
    { label: "Ít nhất 1 chữ số (0–9)", met: passwordChecks.hasDigit },
  ];

  return (
    <AuthCardShell
      badgeLabel="Thành viên mới"
      title="Đăng ký tài khoản"
      description="Tạo tài khoản Cookly miễn phí để bắt đầu lưu giữ không gian bếp của riêng bạn."
      editorialHeading="Bắt đầu hành trình nấu nướng cùng Cookly"
      editorialBody="Mỗi tài khoản hoạt động thống nhất trên nền tảng Web và Mobile App sắp tới."
      footerPrompt={
        <div className="flex flex-wrap items-center justify-between gap-2">
          <span>
            Đã có tài khoản?{" "}
            <Link
              href={loginHref}
              className="font-semibold text-terracotta-ink underline-offset-4 hover:underline"
            >
              Đăng nhập ngay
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
        className="space-y-4.5"
      >
        {serverError && (
          <FeedbackBanner
            tone={serverError.tone}
            title={serverError.bannerTitle}
            message={serverError.bannerMessage}
          />
        )}

        <FormField
          label="Họ và tên"
          htmlFor="register-full-name"
          required
          error={errors.fullName?.message}
        >
          <Input
            id="register-full-name"
            type="text"
            autoComplete="name"
            placeholder="Ví dụ: Nguyễn Minh"
            disabled={pending}
            invalid={Boolean(errors.fullName)}
            aria-describedby={
              errors.fullName ? "register-full-name-error" : undefined
            }
            leftIcon={<User className="h-4 w-4" />}
            {...registerField("fullName")}
          />
        </FormField>

        <div className="grid gap-4 sm:grid-cols-2">
          <FormField
            label="Email"
            htmlFor="register-email"
            required
            error={errors.email?.message}
          >
            <Input
              id="register-email"
              type="email"
              autoComplete="email"
              inputMode="email"
              placeholder="ban@cookly.vn"
              disabled={pending}
              invalid={Boolean(errors.email)}
              aria-describedby={
                errors.email ? "register-email-error" : undefined
              }
              leftIcon={<Mail className="h-4 w-4" />}
              {...registerField("email")}
            />
          </FormField>

          <FormField
            label="Tên người dùng (tùy chọn)"
            htmlFor="register-username"
            hint="3–50 ký tự chữ không dấu, số, . _ -"
            error={errors.username?.message}
          >
            <Input
              id="register-username"
              type="text"
              autoComplete="username"
              placeholder="vi_du_minh"
              disabled={pending}
              invalid={Boolean(errors.username)}
              aria-describedby={
                errors.username
                  ? "register-username-error"
                  : "register-username-hint"
              }
              leftIcon={<AtSign className="h-4 w-4" />}
              {...registerField("username")}
            />
          </FormField>
        </div>

        <div className="grid gap-4 sm:grid-cols-2">
          <FormField
            label="Mật khẩu"
            htmlFor="register-password"
            required
            error={errors.password?.message}
          >
            <PasswordInput
              id="register-password"
              autoComplete="new-password"
              placeholder="Tối thiểu 8 ký tự"
              disabled={pending}
              invalid={Boolean(errors.password)}
              showLabel="Hiện mật khẩu"
              hideLabel="Ẩn mật khẩu"
              aria-describedby={
                errors.password ? "register-password-error" : "password-policy"
              }
              leftIcon={<Lock className="h-4 w-4" />}
              {...registerField("password")}
            />
          </FormField>

          <FormField
            label="Xác nhận mật khẩu"
            htmlFor="register-confirm-password"
            required
            error={errors.confirmPassword?.message}
          >
            <PasswordInput
              id="register-confirm-password"
              autoComplete="new-password"
              placeholder="Nhập lại mật khẩu"
              disabled={pending}
              invalid={Boolean(errors.confirmPassword)}
              showLabel="Hiện mật khẩu xác nhận"
              hideLabel="Ẩn mật khẩu xác nhận"
              aria-describedby={
                errors.confirmPassword
                  ? "register-confirm-password-error"
                  : undefined
              }
              leftIcon={<Lock className="h-4 w-4" />}
              {...registerField("confirmPassword")}
            />
          </FormField>
        </div>

        <div
          id="password-policy"
          className="rounded-[var(--radius-control)] border border-border bg-surface-tint px-4 py-3"
        >
          <p className="text-xs font-semibold text-text-primary">
            Quy tắc mật khẩu an toàn:
          </p>
          <ul className="mt-2 grid gap-1.5 text-xs sm:grid-cols-2">
            {policyItems.map((rule) => (
              <li
                key={rule.label}
                className={cn(
                  "flex items-center gap-1.5 transition-colors",
                  rule.met ? "font-medium text-sage-ink" : "text-text-muted",
                )}
              >
                {rule.met ? (
                  <Check className="h-3.5 w-3.5 shrink-0" aria-hidden="true" />
                ) : (
                  <Circle className="h-3 w-3 shrink-0 opacity-60" aria-hidden="true" />
                )}
                <span>{rule.label}</span>
              </li>
            ))}
          </ul>
        </div>

        <Button
          type="submit"
          variant="primary"
          size="lg"
          fullWidth
          isLoading={pending}
          loadingLabel="Đang tạo tài khoản..."
          leftIcon={<UserPlus className="h-4 w-4" />}
        >
          Tạo tài khoản Cookly
        </Button>
      </form>
    </AuthCardShell>
  );
}
