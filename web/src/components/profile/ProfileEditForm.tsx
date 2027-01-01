"use client";

import { zodResolver } from "@hookform/resolvers/zod";
import { useQueryClient } from "@tanstack/react-query";
import { RotateCcw, Save } from "lucide-react";
import { useEffect, useState } from "react";
import { useForm, useWatch } from "react-hook-form";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader } from "@/components/ui/card";
import { CloudinaryImage } from "@/components/ui/cloudinary-image";
import { FeedbackBanner } from "@/components/ui/feedback-banner";
import { FormField } from "@/components/ui/form-field";
import { Input } from "@/components/ui/input";
import { Textarea } from "@/components/ui/textarea";
import { Heading, Text } from "@/components/ui/typography";
import { setSessionUser } from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import { updateMyProfile } from "@/features/profile/profile-api";
import {
  mapProfileApiError,
  PROFILE_FIELD_LIMITS,
  profileEditSchema,
  toUpdateProfilePayload,
  type ProfileEditFormValues,
} from "@/features/profile/profile-schemas";
import { queryKeys } from "@/lib/query-keys";

function getInitials(fullName: string): string {
  const parts = fullName.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return "CK";
  }
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export interface ProfileEditFormProps {
  user: UserResponse;
  disabled?: boolean;
  onUpdated?: (updatedUser: UserResponse) => void;
}

export function ProfileEditForm({
  user,
  disabled = false,
  onUpdated,
}: ProfileEditFormProps) {
  const queryClient = useQueryClient();
  const [saveNotice, setSaveNotice] = useState<{
    variant: "success" | "danger";
    title: string;
    message: string;
  } | null>(null);

  const form = useForm<ProfileEditFormValues>({
    resolver: zodResolver(profileEditSchema),
    defaultValues: {
      fullName: user.fullName,
      username: user.username ?? "",
      bio: user.bio ?? "",
    },
  });

  const {
    register,
    handleSubmit,
    reset,
    setError,
    control,
    formState: { errors, isDirty, isSubmitting },
  } = form;

  const watchedFullName = useWatch({ control, name: "fullName" });
  const watchedBio = useWatch({ control, name: "bio" });

  useEffect(() => {
    if (!isDirty && !isSubmitting) {
      reset({
        fullName: user.fullName,
        username: user.username ?? "",
        bio: user.bio ?? "",
      });
    }
  }, [isDirty, isSubmitting, reset, user.bio, user.fullName, user.username]);

  const handleReset = () => {
    setSaveNotice(null);
    reset({
      fullName: user.fullName,
      username: user.username ?? "",
      bio: user.bio ?? "",
    });
  };

  const onSubmit = async (values: ProfileEditFormValues) => {
    setSaveNotice(null);
    try {
      const updatedUser = await updateMyProfile(
        toUpdateProfilePayload(values, user.avatarUrl),
      );

      setSessionUser(updatedUser);
      queryClient.setQueryData(queryKeys.auth.currentUser(), updatedUser);
      onUpdated?.(updatedUser);

      reset({
        fullName: updatedUser.fullName,
        username: updatedUser.username ?? "",
        bio: updatedUser.bio ?? "",
      });

      setSaveNotice({
        variant: "success",
        title: "Đã lưu thay đổi hồ sơ",
        message:
          "Thông tin hồ sơ cá nhân đã được cập nhật và đồng bộ trên thanh điều hướng.",
      });
    } catch (error) {
      const mapped = mapProfileApiError(error);
      for (const field of ["fullName", "username", "bio"] as const) {
        const fieldMsg = mapped.fieldErrors[field];
        if (fieldMsg) {
          setError(field, { type: "server", message: fieldMsg });
        }
      }
      setSaveNotice({
        variant: "danger",
        title: mapped.bannerTitle,
        message: mapped.bannerMessage,
      });
    }
  };

  const previewInitials = getInitials(watchedFullName || user.fullName);

  return (
    <Card variant="elevated">
      <CardHeader className="border-b border-border pb-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <div>
            <Heading variant="h2" as="h2">
              Chỉnh sửa hồ sơ cá nhân
            </Heading>
            <Text variant="body-sm" muted className="mt-1">
              Cập nhật tên hiển thị, @username và đôi dòng giới thiệu của bạn.
            </Text>
          </div>
          <Badge variant="sage">Đã kết nối máy chủ</Badge>
        </div>
      </CardHeader>

      <CardContent className="space-y-6 pt-6">
          {saveNotice && (
            <FeedbackBanner
              tone={saveNotice.variant === "danger" ? "error" : saveNotice.variant}
              title={saveNotice.title}
              message={saveNotice.message}
            />
          )}

        {/* Initials Fallback / Avatar Disclosure Row */}
        <div className="flex flex-col gap-3 rounded-[var(--radius-control)] border border-border bg-surface-tint p-4 sm:flex-row sm:items-center">
          {user.avatarUrl ? (
            <CloudinaryImage
              src={user.avatarUrl}
              alt={`Ảnh đại diện của ${user.fullName}`}
              aspectRatio="1/1"
              width={56}
              height={56}
              containerClassName="h-14 w-14 shrink-0 rounded-full border border-border"
            />
          ) : (
            <span
              aria-hidden="true"
              className="flex h-14 w-14 shrink-0 items-center justify-center rounded-full border border-sage/35 bg-sage-tint font-serif text-lg font-bold text-sage-ink"
            >
              {previewInitials}
            </span>
          )}
          <div className="space-y-1">
            <p className="text-sm font-semibold text-text-primary">
              {user.avatarUrl ? "Ảnh đại diện tài khoản" : "Ảnh đại diện theo chữ cái viết tắt"}
            </p>
            <p className="text-xs leading-relaxed text-text-muted">
              Tải ảnh đại diện trực tiếp sẽ được bổ sung ở đợt nâng cấp Media
              tiếp theo; hiện hệ thống tự động đồng bộ ảnh OAuth hoặc chữ cái{" "}
              <span className="font-semibold text-text-primary">
                {previewInitials}
              </span>{" "}
              từ họ tên của bạn.
            </p>
          </div>
        </div>

        <form
          onSubmit={(event) => void handleSubmit(onSubmit)(event)}
          className="space-y-5"
          noValidate
        >
          <div className="grid gap-5 sm:grid-cols-2">
            <FormField
              label="Họ và tên"
              htmlFor="profile-full-name"
              required
              error={errors.fullName?.message}
              hint={`Tối đa ${PROFILE_FIELD_LIMITS.fullNameMax} ký tự.`}
            >
              <Input
                id="profile-full-name"
                type="text"
                autoComplete="name"
                maxLength={PROFILE_FIELD_LIMITS.fullNameMax}
                disabled={disabled || isSubmitting}
                invalid={Boolean(errors.fullName)}
                {...register("fullName")}
              />
            </FormField>

            <FormField
              label="Tên người dùng (@username)"
              htmlFor="profile-username"
              error={errors.username?.message}
              hint="3–50 ký tự không dấu (chữ, số, . _ -). Có thể để trống."
            >
              <Input
                id="profile-username"
                type="text"
                autoComplete="username"
                maxLength={PROFILE_FIELD_LIMITS.usernameMax}
                placeholder="vi_du_chef"
                disabled={disabled || isSubmitting}
                invalid={Boolean(errors.username)}
                {...register("username")}
              />
            </FormField>
          </div>

          <FormField
            label="Giới thiệu bản thân"
            htmlFor="profile-bio"
            error={errors.bio?.message}
            hint={`${(watchedBio ?? "").length}/${PROFILE_FIELD_LIMITS.bioMax} ký tự.`}
          >
            <Textarea
              id="profile-bio"
              rows={3}
              maxLength={PROFILE_FIELD_LIMITS.bioMax}
              placeholder="Chia sẻ ngắn về sở thích nấu nướng hoặc phong cách ẩm thực của bạn..."
              disabled={disabled || isSubmitting}
              invalid={Boolean(errors.bio)}
              {...register("bio")}
            />
          </FormField>

          <div className="flex flex-wrap items-center justify-end gap-3 border-t border-border pt-4">
            <Button
              type="button"
              variant="outline"
              size="md"
              disabled={disabled || isSubmitting || !isDirty}
              leftIcon={<RotateCcw className="h-4 w-4" />}
              onClick={handleReset}
            >
              Khôi phục
            </Button>
            <Button
              type="submit"
              variant="primary"
              size="md"
              isLoading={isSubmitting}
              loadingLabel="Đang lưu thay đổi..."
              disabled={disabled}
              leftIcon={<Save className="h-4 w-4" />}
            >
              Lưu thay đổi
            </Button>
          </div>
        </form>
      </CardContent>
    </Card>
  );
}
