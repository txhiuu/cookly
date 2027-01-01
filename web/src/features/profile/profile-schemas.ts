import { z } from "zod";
import {
  AUTH_FIELD_LIMITS,
  USERNAME_PATTERN,
} from "@/features/auth/auth-schemas";
import {
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
  normalizeApiError,
} from "@/lib/errors";

export const PROFILE_FIELD_LIMITS = {
  fullNameMax: AUTH_FIELD_LIMITS.fullNameMax,
  usernameMin: AUTH_FIELD_LIMITS.usernameMin,
  usernameMax: AUTH_FIELD_LIMITS.usernameMax,
  bioMax: 1000,
} as const;

// Matches common HTML/script tags client-side while Backend NormalizationUtils.rejectHtmlMarkup remains authoritative.
const HTML_TAG_PATTERN = /<\s*\/?\s*[a-z!][^>]*>/i;

export const profileEditSchema = z.object({
  fullName: z
    .string()
    .transform((value) => value.trim().replace(/\s+/g, " "))
    .pipe(
      z
        .string()
        .min(1, "Vui lòng nhập họ và tên.")
        .max(
          PROFILE_FIELD_LIMITS.fullNameMax,
          `Họ và tên không được vượt quá ${PROFILE_FIELD_LIMITS.fullNameMax} ký tự.`,
        )
        .refine((value) => !HTML_TAG_PATTERN.test(value), {
          message: "Họ và tên không được chứa thẻ HTML hoặc mã kịch bản.",
        }),
    ),
  username: z.string().superRefine((value, ctx) => {
    const trimmed = value.trim();
    if (!trimmed) {
      return;
    }
    if (
      trimmed.length < PROFILE_FIELD_LIMITS.usernameMin ||
      trimmed.length > PROFILE_FIELD_LIMITS.usernameMax
    ) {
      ctx.addIssue({
        code: "custom",
        message: `Tên người dùng phải dài từ ${PROFILE_FIELD_LIMITS.usernameMin} đến ${PROFILE_FIELD_LIMITS.usernameMax} ký tự.`,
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
  bio: z
    .string()
    .max(
      PROFILE_FIELD_LIMITS.bioMax,
      `Giới thiệu bản thân không được vượt quá ${PROFILE_FIELD_LIMITS.bioMax} ký tự.`,
    )
    .refine((value) => !HTML_TAG_PATTERN.test(value), {
      message: "Giới thiệu bản thân không được chứa thẻ HTML hoặc mã kịch bản.",
    }),
});

export type ProfileEditFormValues = z.input<typeof profileEditSchema>;

export interface UpdateUserProfilePayload {
  username: string | null;
  fullName: string;
  bio: string | null;
  avatarUrl: string | null;
}

export function toUpdateProfilePayload(
  values: ProfileEditFormValues,
  preservedAvatarUrl: string | null,
): UpdateUserProfilePayload {
  const trimmedUsername = values.username.trim();
  const trimmedBio = values.bio.trim();

  return {
    fullName: values.fullName.trim().replace(/\s+/g, " "),
    username: trimmedUsername.length > 0 ? trimmedUsername : null,
    bio: trimmedBio.length > 0 ? trimmedBio : null,
    avatarUrl: preservedAvatarUrl ?? null,
  };
}

export interface MappedProfileError {
  bannerTitle: string;
  bannerMessage: string;
  fieldErrors: Partial<Record<"fullName" | "username" | "bio", string>>;
}

export function mapProfileApiError(error: unknown): MappedProfileError {
  const apiError = normalizeApiError(error);
  const fieldErrors: Partial<Record<"fullName" | "username" | "bio", string>> =
    {};

  for (const item of apiError.fieldErrors) {
    if (
      item.field === "fullName" ||
      item.field === "username" ||
      item.field === "bio"
    ) {
      fieldErrors[item.field] = item.message;
    }
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.USERNAME_ALREADY_EXISTS) {
    fieldErrors.username ??=
      "Tên người dùng này đã được sử dụng. Vui lòng chọn tên khác.";
    return {
      bannerTitle: "Tên người dùng đã tồn tại",
      bannerMessage: fieldErrors.username,
      fieldErrors,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.INVALID_TEXT_INPUT) {
    return {
      bannerTitle: "Nội dung chưa hợp lệ",
      bannerMessage:
        "Vui lòng không nhập thẻ HTML hoặc mã kịch bản vào hồ sơ cá nhân.",
      fieldErrors,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.VALIDATION_ERROR) {
    return {
      bannerTitle: "Thông tin hồ sơ chưa hợp lệ",
      bannerMessage:
        Object.keys(fieldErrors).length > 0
          ? "Vui lòng kiểm tra lại các trường được đánh dấu."
          : apiError.message,
      fieldErrors,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED) {
    return {
      bannerTitle: "Bạn cập nhật quá nhanh",
      bannerMessage: getUserFriendlyErrorMessage(apiError),
      fieldErrors,
    };
  }

  return {
    bannerTitle: "Chưa thể lưu thay đổi hồ sơ",
    bannerMessage: getUserFriendlyErrorMessage(apiError),
    fieldErrors,
  };
}
