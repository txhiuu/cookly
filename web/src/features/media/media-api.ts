import { apiClient } from "@/lib/api-client";
import { ApiError } from "@/lib/errors";
import type { ApiResponse } from "@/types/api";

export const MAX_MEDIA_FILE_SIZE_BYTES = 5_242_880; // 5 MB (matches MediaProperties.maxFileSizeBytes)
export const MAX_MEDIA_WIDTH = 4096;
export const MAX_MEDIA_HEIGHT = 4096;
export const MAX_MEDIA_PIXELS = 16_777_216;
export const MAX_MEDIA_FILENAME_LENGTH = 255;

export const ALLOWED_MEDIA_MIME_TYPES = new Set([
  "image/jpeg",
  "image/png",
  "image/webp",
]);

export const ALLOWED_MEDIA_EXTENSIONS = new Set([
  "jpg",
  "jpeg",
  "png",
  "webp",
]);

export type MediaAssetScope =
  | "RECIPE_IMAGE"
  | "CATEGORY_IMAGE"
  | "INGREDIENT_IMAGE"
  | "COMMUNITY_POST_IMAGE";

export type MediaAssetStatus =
  | "UPLOAD_PENDING"
  | "STAGED"
  | "ATTACHED"
  | "DELETE_PENDING"
  | "DELETE_FAILED"
  | "DELETED";

export interface MediaUploadResponse {
  assetId: string;
  publicId: string;
  imageUrl: string;
  format: string;
  width: number;
  height: number;
  bytes: number;
  scope: MediaAssetScope;
  status: MediaAssetStatus;
  stagedExpiresAt: string | null;
}

export interface ClientImageValidationResult {
  ok: boolean;
  errorMessage?: string;
}

const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

const CONTROL_CHARS_PATTERN = /[\u0000-\u001F\u007F]/;

function validateFilename(filename: string): string | null {
  const trimmed = filename.trim();
  if (!trimmed || trimmed.length > MAX_MEDIA_FILENAME_LENGTH) {
    return "Tên tệp ảnh không hợp lệ hoặc vượt quá 255 ký tự.";
  }
  if (
    CONTROL_CHARS_PATTERN.test(trimmed) ||
    trimmed.includes("/") ||
    trimmed.includes("\\") ||
    trimmed.includes("..")
  ) {
    return "Tên tệp ảnh chứa ký tự không an toàn.";
  }
  const dotIdx = trimmed.lastIndexOf(".");
  if (dotIdx <= 0 || dotIdx === trimmed.length - 1) {
    return "Ảnh tải lên phải có phần mở rộng hợp lệ (.jpg, .png, .webp).";
  }
  const ext = trimmed.slice(dotIdx + 1).toLowerCase();
  if (!ALLOWED_MEDIA_EXTENSIONS.has(ext)) {
    return "Chỉ hỗ trợ định dạng ảnh JPEG, PNG hoặc WebP tĩnh.";
  }
  return null;
}

async function inspectImageMagicBytes(file: File): Promise<string | null> {
  if (typeof file.slice !== "function") {
    return null;
  }
  const headerSlice = file.slice(0, 32);
  if (typeof headerSlice.arrayBuffer !== "function") {
    return null;
  }

  let bytes: Uint8Array;
  try {
    const buffer = await headerSlice.arrayBuffer();
    bytes = new Uint8Array(buffer);
  } catch {
    return null;
  }

  if (bytes.length < 4) {
    return "Tệp ảnh bị lỗi hoặc không đầy đủ dữ liệu.";
  }

  // JPEG: FF D8 FF
  const isJpeg = bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff;
  // PNG: 89 50 4E 47 0D 0A 1A 0A
  const isPng =
    bytes.length >= 8 &&
    bytes[0] === 0x89 &&
    bytes[1] === 0x50 &&
    bytes[2] === 0x4e &&
    bytes[3] === 0x47 &&
    bytes[4] === 0x0d &&
    bytes[5] === 0x0a &&
    bytes[6] === 0x1a &&
    bytes[7] === 0x0a;
  // RIFF....WEBP
  const isWebp =
    bytes.length >= 12 &&
    bytes[0] === 0x52 &&
    bytes[1] === 0x49 &&
    bytes[2] === 0x46 &&
    bytes[3] === 0x46 &&
    bytes[8] === 0x57 &&
    bytes[9] === 0x45 &&
    bytes[10] === 0x42 &&
    bytes[11] === 0x50;

  if (!isJpeg && !isPng && !isWebp) {
    return "Nội dung tệp không phải ảnh JPEG, PNG hoặc WebP hợp lệ.";
  }

  if (
    isWebp &&
    bytes.length >= 30 &&
    bytes[12] === 0x56 &&
    bytes[13] === 0x50 &&
    bytes[14] === 0x38 &&
    bytes[15] === 0x58 &&
    (bytes[20] & 0x02) !== 0
  ) {
    return "Không hỗ trợ ảnh WebP động; vui lòng chọn WebP tĩnh, PNG hoặc JPEG.";
  }

  return null;
}

function readBrowserImageDimensions(
  file: File,
): Promise<{ width: number; height: number } | null> {
  if (
    typeof Image === "undefined" ||
    typeof URL === "undefined" ||
    typeof URL.createObjectURL !== "function"
  ) {
    return Promise.resolve(null);
  }

  return new Promise((resolve) => {
    let objectUrl: string | null = null;
    let settled = false;
    const finish = (dims: { width: number; height: number } | null) => {
      if (settled) return;
      settled = true;
      clearTimeout(timeoutId);
      if (objectUrl) {
        URL.revokeObjectURL(objectUrl);
        objectUrl = null;
      }
      resolve(dims);
    };

    const timeoutId = setTimeout(() => finish(null), 250);

    try {
      objectUrl = URL.createObjectURL(file);
      const img = new Image();
      img.onload = () =>
        finish({ width: img.naturalWidth, height: img.naturalHeight });
      img.onerror = () => finish(null);
      img.src = objectUrl;
    } catch {
      finish(null);
    }
  });
}

/**
 * Validates file size, filename, MIME, magic bytes, and pixel bounds before invoking Backend upload.
 * Backend `ImageValidationService` always performs authoritative validation and EXIF stripping.
 */
export async function validateMediaFileBeforeUpload(
  file: File | null | undefined,
): Promise<ClientImageValidationResult> {
  if (!file) {
    return { ok: false, errorMessage: "Vui lòng chọn một tệp ảnh." };
  }

  const filenameError = validateFilename(file.name ?? "");
  if (filenameError) {
    return { ok: false, errorMessage: filenameError };
  }

  if (file.size <= 0) {
    return { ok: false, errorMessage: "Tệp ảnh rỗng, vui lòng chọn ảnh khác." };
  }

  if (file.size > MAX_MEDIA_FILE_SIZE_BYTES) {
    return {
      ok: false,
      errorMessage: "Ảnh vượt quá giới hạn tối đa 5 MB.",
    };
  }

  if (file.type && !ALLOWED_MEDIA_MIME_TYPES.has(file.type.toLowerCase())) {
    return {
      ok: false,
      errorMessage: "Định dạng ảnh không được hỗ trợ (chỉ nhận JPEG, PNG, WebP).",
    };
  }

  const magicByteError = await inspectImageMagicBytes(file);
  if (magicByteError) {
    return { ok: false, errorMessage: magicByteError };
  }

  const dimensions = await readBrowserImageDimensions(file);
  if (dimensions && dimensions.width > 0 && dimensions.height > 0) {
    if (
      dimensions.width > MAX_MEDIA_WIDTH ||
      dimensions.height > MAX_MEDIA_HEIGHT ||
      dimensions.width * dimensions.height > MAX_MEDIA_PIXELS
    ) {
      return {
        ok: false,
        errorMessage:
          "Kích thước ảnh vượt quá giới hạn 4096×4096 px (16,7 triệu điểm ảnh).",
      };
    }
  }

  return { ok: true };
}

export function isTrustedUploadedImageUrl(url: string): boolean {
  try {
    const parsed = new URL(url);
    return parsed.protocol === "https:" && parsed.hostname === "res.cloudinary.com";
  } catch {
    return false;
  }
}

/**
 * Uploads a single validated image into durable `STAGED` storage via `POST /api/v1/media/images`.
 */
export async function uploadImageToStaging(
  file: File,
  scope: MediaAssetScope,
  options?: {
    signal?: AbortSignal;
    onUploadProgress?: (progressPercent: number) => void;
  },
): Promise<MediaUploadResponse> {
  const precheck = await validateMediaFileBeforeUpload(file);
  if (!precheck.ok) {
    throw new ApiError({
      status: 400,
      errorCode: "CLIENT_MEDIA_VALIDATION_FAILED",
      message: precheck.errorMessage ?? "Tệp ảnh không hợp lệ.",
    });
  }

  const formData = new FormData();
  formData.append("file", file);
  formData.append("scope", scope);

  const response = await apiClient.post<ApiResponse<MediaUploadResponse>>(
    "/media/images",
    formData,
    {
      timeout: 30_000,
      signal: options?.signal,
      onUploadProgress: options?.onUploadProgress
        ? (progressEvent) => {
            if (
              typeof progressEvent.total === "number" &&
              progressEvent.total > 0
            ) {
              const percent = Math.min(
                100,
                Math.max(
                  0,
                  Math.round((progressEvent.loaded / progressEvent.total) * 100),
                ),
              );
              options.onUploadProgress?.(percent);
            }
          }
        : undefined,
    },
  );

  const uploaded = response.data?.data;
  if (
    !uploaded ||
    !UUID_PATTERN.test(uploaded.assetId) ||
    !uploaded.publicId?.trim() ||
    !isTrustedUploadedImageUrl(uploaded.imageUrl) ||
    uploaded.scope !== scope ||
    uploaded.status !== "STAGED"
  ) {
    throw new ApiError({
      status: 502,
      errorCode: "INVALID_MEDIA_UPLOAD_RESPONSE",
      message:
        "Máy chủ trả về dữ liệu ảnh tải lên không hợp lệ hoặc URL không thuộc Cloudinary HTTPS.",
    });
  }

  return uploaded;
}

export async function uploadRecipeImageToStaging(
  file: File,
  options?: {
    signal?: AbortSignal;
    onUploadProgress?: (progressPercent: number) => void;
  },
): Promise<MediaUploadResponse> {
  return uploadImageToStaging(file, "RECIPE_IMAGE", options);
}

export async function uploadCategoryImageToStaging(
  file: File,
  options?: { signal?: AbortSignal },
): Promise<MediaUploadResponse> {
  return uploadImageToStaging(file, "CATEGORY_IMAGE", options);
}

export async function uploadIngredientImageToStaging(
  file: File,
  options?: { signal?: AbortSignal },
): Promise<MediaUploadResponse> {
  return uploadImageToStaging(file, "INGREDIENT_IMAGE", options);
}

export async function uploadCommunityPostImageToStaging(
  file: File,
  options?: {
    signal?: AbortSignal;
    onUploadProgress?: (progressPercent: number) => void;
  },
): Promise<MediaUploadResponse> {
  return uploadImageToStaging(file, "COMMUNITY_POST_IMAGE", options);
}

/**
 * Discards an unattached `STAGED` asset owned by the current authenticated user
 * (or any unattached `STAGED` asset for ADMIN) via `DELETE /api/v1/media/images/staged/{assetId}`.
 */
export async function discardStagedMediaImage(assetId: string): Promise<void> {
  if (!UUID_PATTERN.test(assetId)) {
    throw new ApiError({
      status: 400,
      errorCode: "MEDIA_INVALID_ASSET_ID",
      message: "Mã tài sản ảnh tạm không hợp lệ.",
    });
  }

  await apiClient.delete<ApiResponse<void>>(
    `/media/images/staged/${encodeURIComponent(assetId)}`,
  );
}

export async function discardStagedRecipeImage(assetId: string): Promise<void> {
  return discardStagedMediaImage(assetId);
}
