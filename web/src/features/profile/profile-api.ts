import type { UserResponse } from "@/features/auth/types";
import type { UpdateUserProfilePayload } from "@/features/profile/profile-schemas";
import { apiClient, type ApiResponse } from "@/lib/api-client";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  normalizeApiError,
} from "@/lib/errors";

function unwrapProfileResponse(
  responseData: ApiResponse<UserResponse> | undefined,
  fallbackMessage: string,
): UserResponse {
  if (!responseData?.success || !responseData.data) {
    throw new ApiError({
      status: 500,
      errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
      message: responseData?.message || fallbackMessage,
    });
  }
  return responseData.data;
}

export async function fetchMyProfile(
  signal?: AbortSignal,
): Promise<UserResponse> {
  try {
    const response = await apiClient.get<ApiResponse<UserResponse>>("/profile", {
      signal,
    });
    return unwrapProfileResponse(
      response.data,
      "Không thể tải thông tin hồ sơ cá nhân.",
    );
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function updateMyProfile(
  payload: UpdateUserProfilePayload,
): Promise<UserResponse> {
  try {
    const response = await apiClient.put<ApiResponse<UserResponse>>(
      "/profile",
      payload,
    );
    return unwrapProfileResponse(
      response.data,
      "Không thể cập nhật hồ sơ cá nhân lúc này.",
    );
  } catch (error) {
    throw normalizeApiError(error);
  }
}
