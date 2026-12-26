import { z } from "zod";
import type { LoginPayload, RegisterPayload } from "@/features/auth/types";
import { BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";

export const AUTH_FIELD_LIMITS = {
  emailMax: 255,
  passwordMin: 8,
  passwordMax: 100,
  fullNameMax: 120,
  usernameMin: 3,
  usernameMax: 50,
} as const;

export const USERNAME_PATTERN = /^[a-zA-Z0-9._-]+$/;

// Rejects ISO control characters to match Backend PasswordPolicyValidator (Character.isISOControl).
const ISO_CONTROL_CHAR_PATTERN = /[\u0000-\u001F\u007F-\u009F]/;

export interface PasswordPolicyChecks {
  notBlank: boolean;
  minLength: boolean;
  maxLength: boolean;
  hasUpper: boolean;
  hasLower: boolean;
  hasDigit: boolean;
  noControlChars: boolean;
  isValid: boolean;
}

export function evaluatePasswordPolicy(password: string): PasswordPolicyChecks {
  const notBlank = password.trim().length > 0;
  const minLength = password.length >= AUTH_FIELD_LIMITS.passwordMin;
  const maxLength = password.length <= AUTH_FIELD_LIMITS.passwordMax;
  const hasUpper = /\p{Lu}/u.test(password);
  const hasLower = /\p{Ll}/u.test(password);
  const hasDigit = /\p{Nd}/u.test(password);
  const noControlChars = !ISO_CONTROL_CHAR_PATTERN.test(password);

  return {
    notBlank,
    minLength,
    maxLength,
    hasUpper,
    hasLower,
    hasDigit,
    noControlChars,
    isValid:
      notBlank &&
      minLength &&
      maxLength &&
      hasUpper &&
      hasLower &&
      hasDigit &&
      noControlChars,
  };
}

export const loginFormSchema = z.object({
  email: z
    .string()
    .transform((value) => value.trim())
    .pipe(
      z
        .string()
        .min(1, "Vui lòng nhập email.")
        .max(
          AUTH_FIELD_LIMITS.emailMax,
          `Email không được vượt quá ${AUTH_FIELD_LIMITS.emailMax} ký tự.`,
        )
        .pipe(z.email({ error: "Địa chỉ email không hợp lệ." })),
    ),
  password: z
    .string()
    .refine((value) => value.trim().length > 0, {
      message: "Vui lòng nhập mật khẩu.",
    })
    .refine((value) => value.length <= AUTH_FIELD_LIMITS.passwordMax, {
      message: `Mật khẩu không được vượt quá ${AUTH_FIELD_LIMITS.passwordMax} ký tự.`,
    }),
});

export type LoginFormValues = z.input<typeof loginFormSchema>;

export const registerFormSchema = z
  .object({
    fullName: z
      .string()
      .transform((value) => value.trim())
      .pipe(
        z
          .string()
          .min(1, "Vui lòng nhập họ và tên.")
          .max(
            AUTH_FIELD_LIMITS.fullNameMax,
            `Họ và tên không được vượt quá ${AUTH_FIELD_LIMITS.fullNameMax} ký tự.`,
          ),
      ),
    email: z
      .string()
      .transform((value) => value.trim())
      .pipe(
        z
          .string()
          .min(1, "Vui lòng nhập email.")
          .max(
            AUTH_FIELD_LIMITS.emailMax,
            `Email không được vượt quá ${AUTH_FIELD_LIMITS.emailMax} ký tự.`,
          )
          .pipe(z.email({ error: "Địa chỉ email không hợp lệ." })),
      ),
    username: z.string().superRefine((value, ctx) => {
      const trimmed = value.trim();
      if (!trimmed) {
        return;
      }
      if (
        trimmed.length < AUTH_FIELD_LIMITS.usernameMin ||
        trimmed.length > AUTH_FIELD_LIMITS.usernameMax
      ) {
        ctx.addIssue({
          code: "custom",
          message: `Tên người dùng phải dài từ ${AUTH_FIELD_LIMITS.usernameMin} đến ${AUTH_FIELD_LIMITS.usernameMax} ký tự.`,
        });
        return;
      }
      if (!USERNAME_PATTERN.test(trimmed)) {
        ctx.addIssue({
          code: "custom",
          message:
            "Tên người dùng chỉ gồm chữ không dấu, số và các ký tự . _ -.",
        });
      }
    }),
    password: z.string().superRefine((value, ctx) => {
      const checks = evaluatePasswordPolicy(value);
      if (!checks.notBlank) {
        ctx.addIssue({
          code: "custom",
          message: "Vui lòng nhập mật khẩu.",
        });
        return;
      }
      if (!checks.minLength || !checks.maxLength) {
        ctx.addIssue({
          code: "custom",
          message: `Mật khẩu phải dài từ ${AUTH_FIELD_LIMITS.passwordMin} đến ${AUTH_FIELD_LIMITS.passwordMax} ký tự.`,
        });
        return;
      }
      if (!checks.noControlChars) {
        ctx.addIssue({
          code: "custom",
          message: "Mật khẩu không được chứa ký tự điều khiển.",
        });
        return;
      }
      if (!checks.hasUpper || !checks.hasLower || !checks.hasDigit) {
        ctx.addIssue({
          code: "custom",
          message:
            "Mật khẩu phải có ít nhất 1 chữ hoa, 1 chữ thường và 1 chữ số.",
        });
      }
    }),
    confirmPassword: z.string().min(1, "Vui lòng xác nhận mật khẩu."),
  })
  .refine((data) => data.password === data.confirmPassword, {
    path: ["confirmPassword"],
    message: "Mật khẩu xác nhận không khớp.",
  });

export type RegisterFormValues = z.input<typeof registerFormSchema>;

export function toLoginPayload(values: LoginFormValues): LoginPayload {
  return {
    email: values.email.trim(),
    password: values.password,
  };
}

export function toRegisterPayload(values: RegisterFormValues): RegisterPayload {
  const trimmedUsername = values.username.trim();
  const payload: RegisterPayload = {
    fullName: values.fullName.trim(),
    email: values.email.trim(),
    password: values.password,
  };

  if (trimmedUsername.length > 0) {
    payload.username = trimmedUsername;
  }

  return payload;
}

const AUTH_ROUTE_PATHS = new Set(["/login", "/register"]);

/**
 * Allows only internal relative paths so login/register redirect queries cannot open-redirect
 * to external origins, protocol-relative URLs, backslashes, or auth-page loops.
 */
export function sanitizeAuthRedirectPath(
  rawRedirect: string | null | undefined,
  fallback = "/profile",
): string {
  if (typeof rawRedirect !== "string") {
    return fallback;
  }

  const trimmed = rawRedirect.trim();
  if (
    !trimmed ||
    !trimmed.startsWith("/") ||
    trimmed.startsWith("//") ||
    trimmed.includes("\\") ||
    ISO_CONTROL_CHAR_PATTERN.test(trimmed)
  ) {
    return fallback;
  }

  let decoded: string;
  try {
    decoded = decodeURIComponent(trimmed);
  } catch {
    return fallback;
  }

  if (
    decoded.startsWith("//") ||
    decoded.includes("\\") ||
    ISO_CONTROL_CHAR_PATTERN.test(decoded)
  ) {
    return fallback;
  }

  try {
    const parsed = new URL(trimmed, "https://cookly.local");
    if (
      parsed.origin !== "https://cookly.local" ||
      !parsed.pathname.startsWith("/") ||
      parsed.pathname.startsWith("//") ||
      AUTH_ROUTE_PATHS.has(parsed.pathname)
    ) {
      return fallback;
    }

    return `${parsed.pathname}${parsed.search}${parsed.hash}`;
  } catch {
    return fallback;
  }
}

export type AuthFormMode = "login" | "register" | "profile" | "logout";

export interface MappedAuthError {
  bannerTitle: string;
  bannerMessage: string;
  tone: "error" | "warning";
  fieldErrors: Partial<
    Record<"email" | "password" | "fullName" | "username", string>
  >;
}

const KNOWN_REGISTER_FIELDS = new Set([
  "email",
  "password",
  "fullName",
  "username",
]);
const KNOWN_LOGIN_FIELDS = new Set(["email", "password"]);

export function mapAuthApiError(
  error: unknown,
  mode: AuthFormMode,
): MappedAuthError {
  const apiError = normalizeApiError(error);
  const fieldErrors: MappedAuthError["fieldErrors"] = {};

  if (apiError.fieldErrors.length > 0) {
    const allowedFields =
      mode === "register" ? KNOWN_REGISTER_FIELDS : KNOWN_LOGIN_FIELDS;
    for (const detail of apiError.fieldErrors) {
      if (
        allowedFields.has(detail.field) &&
        detail.message.trim() &&
        !fieldErrors[detail.field as keyof typeof fieldErrors]
      ) {
        fieldErrors[detail.field as keyof typeof fieldErrors] =
          detail.message.trim();
      }
    }
  }

  if (apiError.isNetworkError) {
    return {
      bannerTitle: "Không thể kết nối tới máy chủ",
      bannerMessage:
        "Hệ thống Cookly Backend hiện chưa phản hồi. Vui lòng kiểm tra kết nối và thử lại sau.",
      tone: "warning",
      fieldErrors,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED) {
    const retryNote =
      apiError.retryAfter && apiError.retryAfter > 0
        ? ` Vui lòng thử lại sau ${apiError.retryAfter} giây.`
        : " Vui lòng đợi ít phút trước khi thử lại.";
    return {
      bannerTitle: "Thao tác quá nhanh",
      bannerMessage: `Bạn đã gửi quá nhiều yêu cầu xác thực.${retryNote}`,
      tone: "warning",
      fieldErrors,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_CREDENTIALS) {
    return {
      bannerTitle: "Đăng nhập không thành công",
      bannerMessage:
        "Email hoặc mật khẩu không chính xác. Vui lòng kiểm tra lại thông tin.",
      tone: "error",
      fieldErrors: {},
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_LOCKED) {
    return {
      bannerTitle: "Tài khoản đang tạm khóa",
      bannerMessage:
        "Tài khoản của bạn hiện đang bị khóa. Vui lòng liên hệ quản trị viên hoặc thử lại sau.",
      tone: "error",
      fieldErrors: {},
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.ACCOUNT_DISABLED) {
    return {
      bannerTitle: "Tài khoản bị vô hiệu hóa",
      bannerMessage:
        "Tài khoản này đã bị vô hiệu hóa và không thể đăng nhập.",
      tone: "error",
      fieldErrors: {},
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.EMAIL_ALREADY_EXISTS &&
    mode === "register"
  ) {
    fieldErrors.email ??= "Email này đã được đăng ký trước đó.";
    return {
      bannerTitle: "Không thể tạo tài khoản",
      bannerMessage:
        "Email này đã được sử dụng. Hãy đăng nhập hoặc dùng một địa chỉ email khác.",
      tone: "error",
      fieldErrors,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.USERNAME_ALREADY_EXISTS &&
    mode === "register"
  ) {
    fieldErrors.username ??= "Tên người dùng này đã có người sử dụng.";
    return {
      bannerTitle: "Không thể tạo tài khoản",
      bannerMessage:
        "Tên người dùng đã tồn tại. Vui lòng chọn tên khác hoặc để trống.",
      tone: "error",
      fieldErrors,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.WEAK_PASSWORD &&
    mode === "register"
  ) {
    fieldErrors.password ??=
      apiError.message ||
      "Mật khẩu phải có ít nhất 8 ký tự, gồm chữ hoa, chữ thường và chữ số.";
    return {
      bannerTitle: "Mật khẩu chưa đạt yêu cầu",
      bannerMessage: fieldErrors.password,
      tone: "error",
      fieldErrors,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.CSRF_TOKEN_INVALID ||
    apiError.errorCode === BACKEND_ERROR_CODES.ORIGIN_NOT_ALLOWED
  ) {
    return {
      bannerTitle: "Phiên bảo mật cần làm mới",
      bannerMessage:
        "Mã bảo vệ CSRF không hợp lệ hoặc đã hết hạn. Vui lòng thử gửi lại yêu cầu.",
      tone: "warning",
      fieldErrors,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.VALIDATION_ERROR) {
    return {
      bannerTitle: "Thông tin chưa hợp lệ",
      bannerMessage:
        Object.keys(fieldErrors).length > 0
          ? "Vui lòng kiểm tra lại các trường thông tin được đánh dấu bên dưới."
          : apiError.message,
      tone: "error",
      fieldErrors,
    };
  }

  if (
    apiError.status === 401 ||
    apiError.errorCode === BACKEND_ERROR_CODES.REFRESH_TOKEN_EXPIRED ||
    apiError.errorCode === BACKEND_ERROR_CODES.REFRESH_TOKEN_INVALID ||
    apiError.errorCode === BACKEND_ERROR_CODES.REFRESH_TOKEN_REUSED
  ) {
    return {
      bannerTitle: "Phiên đăng nhập đã hết hạn",
      bannerMessage:
        "Vui lòng đăng nhập lại để tiếp tục sử dụng tài khoản Cookly.",
      tone: "warning",
      fieldErrors,
    };
  }

  return {
    bannerTitle:
      mode === "login"
        ? "Đăng nhập không thành công"
        : mode === "register"
          ? "Đăng ký không thành công"
          : mode === "logout"
            ? "Chưa thể hoàn tất đăng xuất trên máy chủ"
            : "Không thể tải thông tin tài khoản",
    bannerMessage: apiError.message || "Đã xảy ra lỗi. Vui lòng thử lại sau.",
    tone: "error",
    fieldErrors,
  };
}
