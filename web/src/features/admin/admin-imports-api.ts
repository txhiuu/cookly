import { apiClient } from "@/lib/api-client";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  normalizeApiError,
  readHeaderCaseInsensitive,
} from "@/lib/errors";
import type { ApiResponse, PageMeta } from "@/types/api";
import {
  ADMIN_IMPORT_BATCH_STATUS_OPTIONS,
  ADMIN_IMPORT_SORT_WHITELIST,
  type AdminImportBatchListParams,
  type AdminImportBatchListResult,
  type AdminImportSortField,
  type ImportBatchAction,
  type ImportBatchDetailResponse,
  type ImportBatchItemResponse,
  type ImportBatchItemStatus,
  type ImportBatchResultPayload,
  type ImportBatchStatus,
  type ImportBatchSummaryResponse,
  type ImportedRecipeOutcome,
  type ImportIssue,
} from "./types";

const ADMIN_IMPORTS_BASE_PATH = "/admin/imports";

/**
 * Backend archive and workbook limits mirrored strictly from `RecipeImportProperties`.
 * Client checks are UX pre-checks only; Backend performs authoritative enforcement.
 */
export const IMPORT_MAX_ARCHIVE_BYTES = 52_428_800; // 50 MiB
export const IMPORT_MAX_EXPANDED_BYTES = 157_286_400; // 150 MiB
export const IMPORT_MAX_ENTRIES = 1000;
export const IMPORT_MAX_ENTRY_BYTES = 10_485_760; // 10 MiB
export const IMPORT_MAX_WORKBOOK_BYTES = 15_728_640; // 15 MiB
export const IMPORT_MAX_RECIPES_PER_BATCH = 200;
export const IMPORT_PREVIEW_TTL_HOURS = 24;
export const IMPORT_CONFIRMING_LEASE_SECONDS = 300;
export const IMPORT_REQUIRED_WORKBOOK_FILENAME = "cookly_recipes.xlsx";
export const IMPORT_REQUIRED_SHEETS = [
  "Recipes",
  "Ingredients",
  "CookingSteps",
  "RecipeImages",
] as const;

export const DEFAULT_IMPORT_TEMPLATE_FILENAME = "cookly_recipes_template.xlsx";
export const DEFAULT_ADMIN_IMPORT_PAGE_SIZE = 10;
export const DEFAULT_ADMIN_IMPORT_SORT = "createdAt,desc";

const PREVIEW_UPLOAD_TIMEOUT_MS = 90_000;
const CONFIRM_EXECUTION_TIMEOUT_MS = 180_000;
const TEMPLATE_DOWNLOAD_TIMEOUT_MS = 30_000;

const ALLOWED_STATUS_SET = new Set<string>(ADMIN_IMPORT_BATCH_STATUS_OPTIONS);
const ALLOWED_SORT_SET = new Set<string>(ADMIN_IMPORT_SORT_WHITELIST);
const CONTROL_CHARS_PATTERN = /[\u0000-\u001F\u007F]/;

export interface ImportArchiveClientCheckResult {
  ok: boolean;
  errorMessage?: string;
}

export interface DownloadImportTemplateResult {
  blob: Blob;
  filename: string;
  sizeBytes: number;
}

export interface MappedImportError {
  title: string;
  message: string;
  errorCode: string;
  isRetryable: boolean;
  shouldRefetchBatch: boolean;
  requiresReupload: boolean;
  isMediaDisabled: boolean;
  isAmbiguousConfirmOutcome: boolean;
  isRateLimited: boolean;
  retryAfterSeconds: number | null;
}

export const IMPORT_BATCH_STATUS_META: Record<
  ImportBatchStatus,
  { label: string; description: string }
> = {
  PREVIEWED: {
    label: "Sẵn sàng Import",
    description:
      "Dữ liệu workbook và tệp ảnh hợp lệ. Chờ Admin kiểm tra và xác nhận thực thi.",
  },
  PREVIEW_FAILED: {
    label: "Preview có lỗi",
    description:
      "Phát hiện lỗi cấu trúc hoặc dữ liệu chặn Confirm. Cần sửa gói ZIP và tải lên bản mới.",
  },
  CONFIRMING: {
    label: "Đang Import",
    description:
      "Máy chủ đang giữ lease xử lý: upload ảnh và ghi dữ liệu công thức theo transaction.",
  },
  COMPLETED: {
    label: "Hoàn tất",
    description:
      "Đợt Import đã thực thi thành công. Công thức đã vào trạng thái DRAFT hoặc PENDING_REVIEW.",
  },
  FAILED: {
    label: "Thất bại",
    description:
      "Quá trình Confirm gặp sự cố và đã rollback ảnh tạm. Vui lòng tạo bản Preview mới.",
  },
  CANCELLED: {
    label: "Đã hủy",
    description:
      "Admin đã hủy đợt Preview này; tệp staging đã được thu hồi.",
  },
  EXPIRED: {
    label: "Hết hạn",
    description:
      "Bản Preview đã quá thời hạn lưu trữ 24 giờ và không thể xác nhận lại.",
  },
};

export const IMPORT_ACTION_META: Record<
  ImportBatchAction,
  {
    label: string;
    variant: "sage" | "butter" | "danger";
  }
> = {
  CREATE: { label: "Tạo mới", variant: "sage" },
  UPDATE: { label: "Cập nhật", variant: "butter" },
  ERROR: { label: "Lỗi", variant: "danger" },
};

export const IMPORT_ITEM_STATUS_META: Record<
  ImportBatchItemStatus,
  {
    label: string;
    variant: "sage" | "danger";
  }
> = {
  VALID: { label: "Hợp lệ", variant: "sage" },
  INVALID: { label: "Không hợp lệ", variant: "danger" },
  APPLIED: { label: "Đã áp dụng", variant: "sage" },
  FAILED: { label: "Thất bại", variant: "danger" },
};

export function validateImportArchiveFile(
  file: File | null | undefined,
): ImportArchiveClientCheckResult {
  if (!file) {
    return {
      ok: false,
      errorMessage: "Vui lòng chọn một gói nén .zip để kiểm tra Preview.",
    };
  }

  const trimmedName = file.name.trim();
  if (!trimmedName || CONTROL_CHARS_PATTERN.test(trimmedName)) {
    return {
      ok: false,
      errorMessage: "Tên tệp tải lên không hợp lệ hoặc chứa ký tự điều khiển.",
    };
  }

  const lower = trimmedName.toLowerCase();
  if (lower.endsWith(".xlsx") || lower.endsWith(".xls")) {
    return {
      ok: false,
      errorMessage:
        "Backend chỉ tiếp nhận gói nén .zip. Vui lòng nén `cookly_recipes.xlsx` cùng thư mục `images/` (nếu có) thành một tệp `.zip` duy nhất rồi tải lên.",
    };
  }

  if (!lower.endsWith(".zip")) {
    return {
      ok: false,
      errorMessage:
        "Định dạng không được hỗ trợ. Chỉ chấp nhận một tệp nén `.zip` chứa `cookly_recipes.xlsx`.",
    };
  }

  if (file.size <= 0) {
    return {
      ok: false,
      errorMessage: "Gói nén `.zip` đang rỗng (0 bytes).",
    };
  }

  if (file.size > IMPORT_MAX_ARCHIVE_BYTES) {
    return {
      ok: false,
      errorMessage: `Dung lượng gói ZIP vượt quá giới hạn tối đa ${formatImportFileSize(IMPORT_MAX_ARCHIVE_BYTES)} của máy chủ.`,
    };
  }

  return { ok: true };
}

export function formatImportFileSize(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes < 0) {
    return "0 B";
  }
  if (bytes < 1024) {
    return `${bytes} B`;
  }
  if (bytes < 1024 * 1024) {
    return `${(bytes / 1024).toFixed(1)} KB`;
  }
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function isValidAdminImportSort(sortValue: string): boolean {
  const parts = sortValue.split(",");
  if (parts.length !== 2) {
    return false;
  }
  const [field, direction] = parts;
  return (
    ALLOWED_SORT_SET.has(field as AdminImportSortField) &&
    (direction === "asc" || direction === "desc")
  );
}

export function buildAdminImportListQueryString(
  params: AdminImportBatchListParams = {},
): string {
  const search = new URLSearchParams();

  if (params.status && ALLOWED_STATUS_SET.has(params.status)) {
    search.set("status", params.status);
  }

  const page =
    typeof params.page === "number" &&
    Number.isInteger(params.page) &&
    params.page >= 0
      ? params.page
      : 0;
  search.set("page", String(page));

  const size =
    typeof params.size === "number" &&
    Number.isInteger(params.size) &&
    params.size >= 1 &&
    params.size <= 100
      ? params.size
      : DEFAULT_ADMIN_IMPORT_PAGE_SIZE;
  search.set("size", String(size));

  const safeSort =
    typeof params.sort === "string" && isValidAdminImportSort(params.sort)
      ? params.sort
      : DEFAULT_ADMIN_IMPORT_SORT;
  search.append("sort", safeSort);
  if (!safeSort.startsWith("id,")) {
    search.append("sort", "id,asc");
  }

  return search.toString();
}

function normalizePageMeta(
  rawMeta: PageMeta | undefined,
  fallbackPage: number,
  fallbackSize: number,
  itemCount: number,
): PageMeta {
  if (
    rawMeta &&
    typeof rawMeta.page === "number" &&
    typeof rawMeta.size === "number" &&
    typeof rawMeta.totalElements === "number" &&
    typeof rawMeta.totalPages === "number" &&
    typeof rawMeta.hasNext === "boolean"
  ) {
    return rawMeta;
  }
  return {
    page: fallbackPage,
    size: fallbackSize,
    totalElements: itemCount,
    totalPages: itemCount > 0 ? 1 : 0,
    hasNext: false,
  };
}

function sanitizeIssueList(raw: unknown): ImportIssue[] {
  if (!Array.isArray(raw)) {
    return [];
  }
  return raw
    .filter((item): item is ImportIssue => typeof item === "object" && item !== null)
    .map((issue) => ({
      sheet: typeof issue.sheet === "string" ? issue.sheet : "Archive",
      rowNumber:
        typeof issue.rowNumber === "number" && Number.isInteger(issue.rowNumber)
          ? issue.rowNumber
          : null,
      column: typeof issue.column === "string" ? issue.column : null,
      code: typeof issue.code === "string" ? issue.code : "IMPORT_ISSUE",
      message: typeof issue.message === "string" ? issue.message : "",
    }));
}

function sanitizeItemList(raw: unknown): ImportBatchItemResponse[] {
  if (!Array.isArray(raw)) {
    return [];
  }
  return raw
    .filter(
      (item): item is ImportBatchItemResponse =>
        typeof item === "object" && item !== null && typeof item.id === "string",
    )
    .map((item) => ({
      id: item.id,
      rowNumber: typeof item.rowNumber === "number" ? item.rowNumber : 0,
      recipeCode: typeof item.recipeCode === "string" ? item.recipeCode : null,
      title: typeof item.title === "string" ? item.title : null,
      action:
        item.action === "CREATE" ||
        item.action === "UPDATE" ||
        item.action === "ERROR"
          ? item.action
          : "ERROR",
      status:
        item.status === "VALID" ||
        item.status === "INVALID" ||
        item.status === "APPLIED" ||
        item.status === "FAILED"
          ? item.status
          : "INVALID",
      targetRecipeId:
        typeof item.targetRecipeId === "string" ? item.targetRecipeId : null,
      targetRecipeVersion:
        typeof item.targetRecipeVersion === "number"
          ? item.targetRecipeVersion
          : null,
      targetStatus: item.targetStatus ?? null,
      ingredientCount:
        typeof item.ingredientCount === "number" ? item.ingredientCount : 0,
      cookingStepCount:
        typeof item.cookingStepCount === "number" ? item.cookingStepCount : 0,
      imageCount: typeof item.imageCount === "number" ? item.imageCount : 0,
      errors: sanitizeIssueList(item.errors),
      warnings: sanitizeIssueList(item.warnings),
    }));
}

export function normalizeImportResultPayload(
  raw: ImportBatchResultPayload | null | undefined,
): ImportBatchResultPayload | null {
  if (!raw || typeof raw !== "object" || typeof raw.batchId !== "string") {
    return null;
  }
  const outcomes: ImportedRecipeOutcome[] = Array.isArray(raw.items)
    ? raw.items
        .filter(
          (item): item is ImportedRecipeOutcome =>
            typeof item === "object" &&
            item !== null &&
            typeof item.recipeId === "string",
        )
        .map((outcome) => ({
          rowNumber:
            typeof outcome.rowNumber === "number" ? outcome.rowNumber : 0,
          recipeCode:
            typeof outcome.recipeCode === "string" ? outcome.recipeCode : "",
          action:
            outcome.action === "CREATE" ||
            outcome.action === "UPDATE" ||
            outcome.action === "ERROR"
              ? outcome.action
              : "CREATE",
          recipeId: outcome.recipeId,
          slug: typeof outcome.slug === "string" ? outcome.slug : "",
          recipeStatus: outcome.recipeStatus ?? "PENDING_REVIEW",
          version: typeof outcome.version === "number" ? outcome.version : 0,
          uploadedImageCount:
            typeof outcome.uploadedImageCount === "number"
              ? outcome.uploadedImageCount
              : 0,
        }))
    : [];

  return {
    batchId: raw.batchId,
    status: ALLOWED_STATUS_SET.has(raw.status) ? raw.status : "COMPLETED",
    createdCount: typeof raw.createdCount === "number" ? raw.createdCount : 0,
    updatedCount: typeof raw.updatedCount === "number" ? raw.updatedCount : 0,
    errorItemCount:
      typeof raw.errorItemCount === "number" ? raw.errorItemCount : 0,
    confirmedAt: typeof raw.confirmedAt === "string" ? raw.confirmedAt : null,
    completedAt: typeof raw.completedAt === "string" ? raw.completedAt : null,
    items: outcomes,
  };
}

export function normalizeImportBatchDetailResponse(
  raw: ImportBatchDetailResponse,
): ImportBatchDetailResponse {
  if (
    !raw ||
    typeof raw.batchId !== "string" ||
    !raw.batchId.trim() ||
    !ALLOWED_STATUS_SET.has(raw.status)
  ) {
    throw new ApiError({
      status: 500,
      errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
      message: "Phản hồi chi tiết đợt import từ máy chủ không hợp lệ.",
      hasBackendErrorContract: false,
    });
  }

  return {
    batchId: raw.batchId,
    status: raw.status,
    originalFilename:
      typeof raw.originalFilename === "string" ? raw.originalFilename : "",
    archiveSha256:
      typeof raw.archiveSha256 === "string" ? raw.archiveSha256 : "",
    archiveSizeBytes:
      typeof raw.archiveSizeBytes === "number" ? raw.archiveSizeBytes : 0,
    totalRecipes: typeof raw.totalRecipes === "number" ? raw.totalRecipes : 0,
    createCount: typeof raw.createCount === "number" ? raw.createCount : 0,
    updateCount: typeof raw.updateCount === "number" ? raw.updateCount : 0,
    errorItemCount:
      typeof raw.errorItemCount === "number" ? raw.errorItemCount : 0,
    validCount: typeof raw.validCount === "number" ? raw.validCount : 0,
    warningCount: typeof raw.warningCount === "number" ? raw.warningCount : 0,
    errorCount: typeof raw.errorCount === "number" ? raw.errorCount : 0,
    canConfirm: Boolean(raw.canConfirm),
    uploadedById: typeof raw.uploadedById === "string" ? raw.uploadedById : "",
    uploadedByEmail:
      typeof raw.uploadedByEmail === "string" ? raw.uploadedByEmail : null,
    confirmedById:
      typeof raw.confirmedById === "string" ? raw.confirmedById : null,
    confirmedByEmail:
      typeof raw.confirmedByEmail === "string" ? raw.confirmedByEmail : null,
    expiresAt: typeof raw.expiresAt === "string" ? raw.expiresAt : "",
    confirmedAt: typeof raw.confirmedAt === "string" ? raw.confirmedAt : null,
    completedAt: typeof raw.completedAt === "string" ? raw.completedAt : null,
    cancelledAt: typeof raw.cancelledAt === "string" ? raw.cancelledAt : null,
    failureReason:
      typeof raw.failureReason === "string" ? raw.failureReason : null,
    version: typeof raw.version === "number" ? raw.version : 0,
    createdAt: typeof raw.createdAt === "string" ? raw.createdAt : "",
    updatedAt: typeof raw.updatedAt === "string" ? raw.updatedAt : "",
    globalErrors: sanitizeIssueList(raw.globalErrors),
    items: sanitizeItemList(raw.items),
    result: normalizeImportResultPayload(raw.result),
  };
}

export function normalizeImportBatchSummaryResponse(
  raw: ImportBatchSummaryResponse,
): ImportBatchSummaryResponse {
  if (
    !raw ||
    typeof raw.batchId !== "string" ||
    !raw.batchId.trim() ||
    !ALLOWED_STATUS_SET.has(raw.status)
  ) {
    throw new ApiError({
      status: 500,
      errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
      message: "Phản hồi danh sách đợt import từ máy chủ không hợp lệ.",
      hasBackendErrorContract: false,
    });
  }

  return {
    batchId: raw.batchId,
    status: raw.status,
    originalFilename:
      typeof raw.originalFilename === "string" ? raw.originalFilename : "",
    archiveSha256:
      typeof raw.archiveSha256 === "string" ? raw.archiveSha256 : "",
    archiveSizeBytes:
      typeof raw.archiveSizeBytes === "number" ? raw.archiveSizeBytes : 0,
    totalRecipes: typeof raw.totalRecipes === "number" ? raw.totalRecipes : 0,
    validCount: typeof raw.validCount === "number" ? raw.validCount : 0,
    warningCount: typeof raw.warningCount === "number" ? raw.warningCount : 0,
    errorCount: typeof raw.errorCount === "number" ? raw.errorCount : 0,
    globalErrorCount:
      typeof raw.globalErrorCount === "number" ? raw.globalErrorCount : 0,
    canConfirm: Boolean(raw.canConfirm),
    uploadedById: typeof raw.uploadedById === "string" ? raw.uploadedById : "",
    uploadedByEmail:
      typeof raw.uploadedByEmail === "string" ? raw.uploadedByEmail : null,
    confirmedById:
      typeof raw.confirmedById === "string" ? raw.confirmedById : null,
    confirmedByEmail:
      typeof raw.confirmedByEmail === "string" ? raw.confirmedByEmail : null,
    expiresAt: typeof raw.expiresAt === "string" ? raw.expiresAt : "",
    confirmedAt: typeof raw.confirmedAt === "string" ? raw.confirmedAt : null,
    completedAt: typeof raw.completedAt === "string" ? raw.completedAt : null,
    cancelledAt: typeof raw.cancelledAt === "string" ? raw.cancelledAt : null,
    failureReason:
      typeof raw.failureReason === "string" ? raw.failureReason : null,
    version: typeof raw.version === "number" ? raw.version : 0,
    createdAt: typeof raw.createdAt === "string" ? raw.createdAt : "",
    updatedAt: typeof raw.updatedAt === "string" ? raw.updatedAt : "",
  };
}

function encodeBatchId(batchId: string): string {
  const trimmed = batchId.trim();
  if (!trimmed) {
    throw new ApiError({
      status: 400,
      errorCode: BACKEND_ERROR_CODES.BAD_REQUEST,
      message: "Thiếu mã định danh batch import.",
      hasBackendErrorContract: false,
    });
  }
  return encodeURIComponent(trimmed);
}

export function extractTemplateFilenameFromHeaders(
  headers: Parameters<typeof readHeaderCaseInsensitive>[0],
): string {
  const raw = readHeaderCaseInsensitive(headers, "content-disposition");
  if (!raw) {
    return DEFAULT_IMPORT_TEMPLATE_FILENAME;
  }

  const utf8Match = /filename\*=UTF-8''([^;]+)/i.exec(raw);
  const plainMatch = /filename="?([^";]+)"?/i.exec(raw);
  const rawCandidate = utf8Match?.[1] ?? plainMatch?.[1];
  if (!rawCandidate) {
    return DEFAULT_IMPORT_TEMPLATE_FILENAME;
  }

  let decoded = rawCandidate.trim();
  try {
    decoded = decodeURIComponent(decoded);
  } catch {
    // Keep trimmed candidate if percent decoding fails
  }

  const sanitized = decoded.replace(/[\\/:*?"<>|]/g, "").trim();
  if (!sanitized || !sanitized.toLowerCase().endsWith(".xlsx")) {
    return DEFAULT_IMPORT_TEMPLATE_FILENAME;
  }
  return sanitized;
}

export async function downloadImportTemplate(
  signal?: AbortSignal,
): Promise<DownloadImportTemplateResult> {
  try {
    const response = await apiClient.get<Blob | ArrayBuffer>(
      `${ADMIN_IMPORTS_BASE_PATH}/template`,
      {
        responseType: "blob",
        timeout: TEMPLATE_DOWNLOAD_TIMEOUT_MS,
        signal,
      },
    );

    const filename = extractTemplateFilenameFromHeaders(response.headers);
    const contentType =
      readHeaderCaseInsensitive(response.headers, "content-type") ??
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    const data = response.data;
    const blob =
      data instanceof Blob
        ? data
        : new Blob([data], {
            type: contentType,
          });

    if (blob.size <= 0) {
      throw new ApiError({
        status: 502,
        errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
        message: "Tệp mẫu tải về từ máy chủ bị rỗng.",
        hasBackendErrorContract: false,
      });
    }

    return {
      blob,
      filename,
      sizeBytes: blob.size,
    };
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export function triggerBrowserFileDownload(
  blob: Blob,
  filename: string,
): boolean {
  if (
    typeof window === "undefined" ||
    typeof document === "undefined" ||
    typeof URL === "undefined" ||
    typeof URL.createObjectURL !== "function"
  ) {
    return false;
  }

  const objectUrl = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = objectUrl;
  link.download = filename;
  link.rel = "noopener noreferrer";
  link.style.display = "none";

  document.body.appendChild(link);
  try {
    link.click();
  } finally {
    document.body.removeChild(link);
    setTimeout(() => {
      if (typeof URL.revokeObjectURL === "function") {
        URL.revokeObjectURL(objectUrl);
      }
    }, 1000);
  }
  return true;
}

export async function previewRecipeImport(
  file: File,
  options?: {
    signal?: AbortSignal;
    onUploadProgress?: (percent: number) => void;
  },
): Promise<ImportBatchDetailResponse> {
  const precheck = validateImportArchiveFile(file);
  if (!precheck.ok) {
    throw new ApiError({
      status: 400,
      errorCode: BACKEND_ERROR_CODES.IMPORT_INVALID_ARCHIVE_EXTENSION,
      message: precheck.errorMessage ?? "Gói nén import không hợp lệ.",
      hasBackendErrorContract: false,
    });
  }

  const formData = new FormData();
  formData.append("file", file);

  try {
    const response = await apiClient.post<
      ApiResponse<ImportBatchDetailResponse>
    >(`${ADMIN_IMPORTS_BASE_PATH}/preview`, formData, {
      timeout: PREVIEW_UPLOAD_TIMEOUT_MS,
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
    });

    if (!response.data?.data) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
        message: "Máy chủ không trả về dữ liệu Preview cho gói ZIP.",
        hasBackendErrorContract: false,
      });
    }

    return normalizeImportBatchDetailResponse(response.data.data);
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function confirmRecipeImport(
  batchId: string,
): Promise<ImportBatchResultPayload> {
  const encodedId = encodeBatchId(batchId);
  try {
    const response = await apiClient.post<
      ApiResponse<ImportBatchResultPayload>
    >(`${ADMIN_IMPORTS_BASE_PATH}/${encodedId}/confirm`, undefined, {
      timeout: CONFIRM_EXECUTION_TIMEOUT_MS,
    });

    const normalized = normalizeImportResultPayload(response.data?.data);
    if (!normalized) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
        message: "Máy chủ không trả về kết quả thực thi Import hợp lệ.",
        hasBackendErrorContract: false,
      });
    }
    return normalized;
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function cancelRecipeImport(
  batchId: string,
): Promise<ImportBatchDetailResponse> {
  const encodedId = encodeBatchId(batchId);
  try {
    const response = await apiClient.delete<
      ApiResponse<ImportBatchDetailResponse>
    >(`${ADMIN_IMPORTS_BASE_PATH}/${encodedId}`);

    if (!response.data?.data) {
      throw new ApiError({
        status: 500,
        errorCode: BACKEND_ERROR_CODES.UNKNOWN_ERROR,
        message: "Máy chủ không trả về trạng thái sau khi hủy đợt import.",
        hasBackendErrorContract: false,
      });
    }

    return normalizeImportBatchDetailResponse(response.data.data);
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function fetchImportBatches(
  params: AdminImportBatchListParams = {},
  signal?: AbortSignal,
): Promise<AdminImportBatchListResult> {
  const qs = buildAdminImportListQueryString(params);
  try {
    const response = await apiClient.get<
      ApiResponse<ImportBatchSummaryResponse[]>
    >(`${ADMIN_IMPORTS_BASE_PATH}?${qs}`, { signal });

    const body = response.data;
    const rawItems = Array.isArray(body?.data) ? body.data : [];
    const items = rawItems.map(normalizeImportBatchSummaryResponse);
    const page =
      typeof params.page === "number" && params.page >= 0 ? params.page : 0;
    const size =
      typeof params.size === "number" && params.size >= 1
        ? params.size
        : DEFAULT_ADMIN_IMPORT_PAGE_SIZE;

    return {
      items,
      meta: normalizePageMeta(body?.meta, page, size, items.length),
    };
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export async function fetchImportBatchDetail(
  batchId: string,
  signal?: AbortSignal,
): Promise<ImportBatchDetailResponse> {
  const encodedId = encodeBatchId(batchId);
  try {
    const response = await apiClient.get<
      ApiResponse<ImportBatchDetailResponse>
    >(`${ADMIN_IMPORTS_BASE_PATH}/${encodedId}`, { signal });

    if (!response.data?.data) {
      throw new ApiError({
        status: 404,
        errorCode: BACKEND_ERROR_CODES.RESOURCE_NOT_FOUND,
        message: "Không tìm thấy đợt import được yêu cầu.",
        hasBackendErrorContract: false,
      });
    }

    return normalizeImportBatchDetailResponse(response.data.data);
  } catch (error) {
    throw normalizeApiError(error);
  }
}

export function mapImportApiError(
  error: unknown,
  context: "upload" | "confirm" | "cancel" | "detail" | "list" | "template" = "upload",
): MappedImportError {
  const apiError = normalizeApiError(error);
  const code = apiError.errorCode;

  if (apiError.status === 429 || code === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED) {
    const retryAfterText = apiError.retryAfter
      ? ` Vui lòng thử lại sau ${apiError.retryAfter} giây.`
      : " Vui lòng chờ một lát trước khi thử lại.";
    return {
      title: "Thao tác bị giới hạn tần suất (429)",
      message: `${apiError.message}${retryAfterText}`,
      errorCode: code,
      isRetryable: true,
      shouldRefetchBatch: false,
      requiresReupload: false,
      isMediaDisabled: false,
      isAmbiguousConfirmOutcome: false,
      isRateLimited: true,
      retryAfterSeconds: apiError.retryAfter,
    };
  }

  if (code === BACKEND_ERROR_CODES.MEDIA_STORAGE_DISABLED) {
    return {
      title: "Kho lưu trữ ảnh Cloudinary đang tắt (503)",
      message:
        "Backend đang tắt upload Cloudinary (`APP_MEDIA_ENABLED=false`). Gói ZIP có chứa ảnh không thể upload ở bước Confirm; các ảnh/dữ liệu trong batch này đã được thu hồi an toàn và batch chuyển về FAILED.",
      errorCode: code,
      isRetryable: false,
      shouldRefetchBatch: true,
      requiresReupload: true,
      isMediaDisabled: true,
      isAmbiguousConfirmOutcome: false,
      isRateLimited: false,
      retryAfterSeconds: null,
    };
  }

  if (
    context === "confirm" &&
    (apiError.isNetworkError || apiError.status === 0)
  ) {
    return {
      title: "Mất kết nối trong lúc đang Confirm Import",
      message:
        "Yêu cầu xác nhận có thể đang chạy hoặc đã hoàn tất trên máy chủ. Không gửi lại file mới ngay — hãy bấm kiểm tra lại trạng thái Batch để xác minh kết quả thực tế.",
      errorCode: code,
      isRetryable: true,
      shouldRefetchBatch: true,
      requiresReupload: false,
      isMediaDisabled: false,
      isAmbiguousConfirmOutcome: true,
      isRateLimited: false,
      retryAfterSeconds: null,
    };
  }

  switch (code) {
    case BACKEND_ERROR_CODES.IMPORT_CONFIRM_IN_PROGRESS:
      return {
        title: "Batch đang được xử lý ở phiên khác (409)",
        message:
          "Đợt import này hiện đang giữ lease thực thi trên máy chủ. Hãy làm mới trạng thái batch để theo dõi khi hoàn tất.",
        errorCode: code,
        isRetryable: true,
        shouldRefetchBatch: true,
        requiresReupload: false,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.IMPORT_CONFIRM_LEASE_EXPIRED:
    case BACKEND_ERROR_CODES.IMPORT_CONFIRM_FENCING_CONFLICT:
      return {
        title: "Phiên xử lý Confirm hết hạn hoặc đã bị thay thế (409)",
        message:
          apiError.message ||
          "Lease xác nhận đã hết hạn hoặc có xung đột fencing token. Hệ thống đã dừng xử lý an toàn — vui lòng kiểm tra trạng thái batch và tải lên bản Preview mới.",
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: true,
        requiresReupload: true,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.IMPORT_BATCH_EXPIRED:
    case BACKEND_ERROR_CODES.IMPORT_BATCH_CANCELLED:
    case BACKEND_ERROR_CODES.IMPORT_BATCH_FAILED:
    case BACKEND_ERROR_CODES.IMPORT_STAGING_ARCHIVE_UNAVAILABLE:
    case BACKEND_ERROR_CODES.IMPORT_ARCHIVE_INTEGRITY_FAILED:
      return {
        title: "Không thể tiếp tục Batch hiện tại",
        message:
          apiError.message ||
          "Bản Preview đã hết hạn, bị hủy, thất bại hoặc gói nén staging không còn hợp lệ. Vui lòng tải lên lại gói ZIP mới.",
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: true,
        requiresReupload: true,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.IMPORT_BATCH_HAS_ERRORS:
      return {
        title: "Batch còn lỗi kiểm tra, bị chặn Confirm (409)",
        message:
          apiError.message ||
          "Vẫn còn lỗi chặn trong workbook hoặc tệp ảnh nên không thể xác nhận Import.",
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: true,
        requiresReupload: true,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.IMPORT_BATCH_ALREADY_COMPLETED:
    case BACKEND_ERROR_CODES.IMPORT_BATCH_NOT_CANCELLABLE:
    case BACKEND_ERROR_CODES.IMPORT_STATE_CONFLICT:
    case BACKEND_ERROR_CODES.RECIPE_VERSION_CONFLICT:
    case BACKEND_ERROR_CODES.RECIPE_CODE_ALREADY_EXISTS:
    case BACKEND_ERROR_CODES.RECIPE_SLUG_ALREADY_EXISTS:
      return {
        title: "Trạng thái dữ liệu đã thay đổi (409)",
        message:
          apiError.message ||
          "Trạng thái batch hoặc công thức đích trong cơ sở dữ liệu đã thay đổi từ lúc Preview. Đang cập nhật lại dữ liệu mới nhất.",
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: true,
        requiresReupload:
          code === BACKEND_ERROR_CODES.RECIPE_VERSION_CONFLICT ||
          code === BACKEND_ERROR_CODES.RECIPE_CODE_ALREADY_EXISTS ||
          code === BACKEND_ERROR_CODES.RECIPE_SLUG_ALREADY_EXISTS,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.IMPORT_INVALID_ARCHIVE_EXTENSION:
    case BACKEND_ERROR_CODES.IMPORT_ARCHIVE_REQUIRED:
    case BACKEND_ERROR_CODES.IMPORT_MULTIPLE_FILES_NOT_ALLOWED:
    case BACKEND_ERROR_CODES.IMPORT_EMPTY_ARCHIVE:
    case BACKEND_ERROR_CODES.IMPORT_INVALID_ARCHIVE:
    case BACKEND_ERROR_CODES.IMPORT_PATH_TRAVERSAL:
    case BACKEND_ERROR_CODES.IMPORT_WORKBOOK_MISSING:
    case BACKEND_ERROR_CODES.IMPORT_WORKBOOK_FILENAME_INVALID:
    case BACKEND_ERROR_CODES.IMPORT_MACROS_NOT_SUPPORTED:
    case BACKEND_ERROR_CODES.IMPORT_EXTERNAL_LINKS_NOT_ALLOWED:
    case BACKEND_ERROR_CODES.IMPORT_FORMULAS_NOT_ALLOWED:
    case BACKEND_ERROR_CODES.IMPORT_INVALID_CELL_ERROR:
    case BACKEND_ERROR_CODES.IMPORT_EMPTY_RECIPES_SHEET:
    case BACKEND_ERROR_CODES.IMPORT_INVALID_WORKBOOK:
      return {
        title: "Gói ZIP hoặc Workbook Excel không hợp lệ (400)",
        message: apiError.message,
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: false,
        requiresReupload: true,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.IMPORT_ARCHIVE_TOO_LARGE:
    case BACKEND_ERROR_CODES.IMPORT_ENTRY_TOO_LARGE:
    case BACKEND_ERROR_CODES.IMPORT_ARCHIVE_EXPANDED_TOO_LARGE:
    case BACKEND_ERROR_CODES.IMPORT_TOO_MANY_ARCHIVE_ENTRIES:
    case BACKEND_ERROR_CODES.IMPORT_COMPRESSION_RATIO_EXCEEDED:
    case BACKEND_ERROR_CODES.IMPORT_MAX_RECIPES_EXCEEDED:
    case BACKEND_ERROR_CODES.IMPORT_MAX_ROWS_EXCEEDED:
      return {
        title: "Vượt giới hạn dung lượng hoặc số dòng cho phép (413)",
        message: apiError.message,
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: false,
        requiresReupload: true,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.IMPORT_MISSING_REQUIRED_SHEET:
    case BACKEND_ERROR_CODES.IMPORT_MISSING_HEADER_ROW:
    case BACKEND_ERROR_CODES.IMPORT_MISSING_REQUIRED_COLUMNS:
    case BACKEND_ERROR_CODES.IMPORT_UNSUPPORTED_COLUMN:
    case BACKEND_ERROR_CODES.IMPORT_DUPLICATE_HEADER:
    case BACKEND_ERROR_CODES.IMPORT_STATUS_FORBIDDEN:
      return {
        title: "Cấu trúc cột hoặc sheet không đúng chuẩn (422)",
        message: apiError.message,
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: false,
        requiresReupload: true,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.RESOURCE_NOT_FOUND:
      return {
        title: "Không tìm thấy đợt Import (404)",
        message: "Mã batch không tồn tại hoặc đã bị xóa.",
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: false,
        requiresReupload: false,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.FORBIDDEN:
      return {
        title: "Không có quyền thực hiện (403)",
        message:
          apiError.message ||
          "Chỉ Quản trị viên (ROLE_ADMIN) mới được phép truy cập tính năng Import.",
        errorCode: code,
        isRetryable: false,
        shouldRefetchBatch: false,
        requiresReupload: false,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    case BACKEND_ERROR_CODES.RATE_LIMITER_UNAVAILABLE:
      return {
        title: "Dịch vụ kiểm soát tần suất tạm gián đoạn (503)",
        message: apiError.message,
        errorCode: code,
        isRetryable: true,
        shouldRefetchBatch: false,
        requiresReupload: false,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: null,
      };
    default:
      return {
        title: "Không thể xử lý yêu cầu Import",
        message: apiError.message,
        errorCode: code,
        isRetryable: apiError.status >= 500 || apiError.isNetworkError,
        shouldRefetchBatch: context === "confirm",
        requiresReupload: false,
        isMediaDisabled: false,
        isAmbiguousConfirmOutcome: false,
        isRateLimited: false,
        retryAfterSeconds: apiError.retryAfter,
      };
  }
}

export function getPublishedUpdateWarningItems(
  batch: ImportBatchDetailResponse | null | undefined,
): ImportBatchItemResponse[] {
  if (!batch) {
    return [];
  }
  return batch.items.filter(
    (item) =>
      item.action === "UPDATE" &&
      item.warnings.some((w) => w.code === "UPDATING_PUBLISHED_RECIPE"),
  );
}
