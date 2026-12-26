import axios from "axios";
import { apiClient } from "@/lib/api-client";
import { ApiError, BACKEND_ERROR_CODES, normalizeApiError } from "@/lib/errors";
import type { ApiResponse } from "@/types/api";
import type {
  RecipeDetailResponse,
  RecipeDifficulty,
  RecipeImageType,
} from "./types";

export interface RecipeIngredientRequestPayload {
  ingredientId?: string | null;
  ingredientName?: string | null;
  groupName?: string | null;
  quantity?: number | null;
  unit?: string | null;
  preparationNote?: string | null;
  optional?: boolean;
  sortOrder?: number;
}

export interface CookingStepRequestPayload {
  stepNumber: number;
  title?: string | null;
  instruction: string;
  durationSeconds?: number | null;
  tip?: string | null;
}

export interface RecipeImageRequestPayload {
  imageType: RecipeImageType;
  stepNumber?: number | null;
  cloudinaryPublicId: string;
  imageUrl: string;
  altText?: string | null;
  primary: boolean;
  sortOrder: number;
}

export interface RecipeNutritionRequestPayload {
  calories?: number | null;
  proteinG?: number | null;
  carbsG?: number | null;
  fatG?: number | null;
  fiberG?: number | null;
  sugarG?: number | null;
  sodiumMg?: number | null;
  servingUnit?: string | null;
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.CreateRecipeRequest`.
 * Excludes server-managed fields (`authorId`, `status`, `sourceType`, review fields).
 */
export interface CreateRecipeRequestPayload {
  title: string;
  summary?: string | null;
  description?: string | null;
  categoryId: string;
  difficulty: RecipeDifficulty;
  prepTimeMinutes: number;
  cookTimeMinutes: number;
  servings: number;
  ingredients: RecipeIngredientRequestPayload[];
  cookingSteps: CookingStepRequestPayload[];
  images: RecipeImageRequestPayload[];
  nutrition?: RecipeNutritionRequestPayload | null;
  tags: string[];
}

/**
 * Creates a user recipe in `DRAFT` status via `POST /api/v1/recipes`.
 * Tracks transport-level dispatch so pre-dispatch cancellations can be
 * distinguished cleanly from post-dispatch cancellations whose commit outcome is unknown.
 */
export async function createRecipeDraft(
  payload: CreateRecipeRequestPayload,
  options?: { signal?: AbortSignal },
): Promise<RecipeDetailResponse> {
  if (options?.signal?.aborted) {
    throw new ApiError({
      status: 0,
      errorCode: BACKEND_ERROR_CODES.REQUEST_ABORTED,
      message:
        "Yêu cầu tạo công thức đã được hủy trước khi gửi tới máy chủ.",
      isAborted: true,
      wasDispatched: false,
      hasBackendErrorContract: false,
    });
  }

  const dispatchTracker = { dispatched: false };
  const baseAdapter = apiClient.defaults.adapter ?? axios.defaults.adapter;

  try {
    const response = await apiClient.post<ApiResponse<RecipeDetailResponse>>(
      "/recipes",
      payload,
      {
        signal: options?.signal,
        _dispatchTracker: dispatchTracker,
        adapter: async (reqConfig) => {
          dispatchTracker.dispatched = true;
          const resolvedAdapter = axios.getAdapter(baseAdapter, reqConfig);
          return resolvedAdapter(reqConfig);
        },
      },
    );
    return response.data.data;
  } catch (error) {
    const normalized = normalizeApiError(error);
    if (normalized.isAborted) {
      throw new ApiError({
        status: normalized.status,
        errorCode: normalized.errorCode,
        message: normalized.message,
        fieldErrors: [...normalized.fieldErrors],
        retryAfter: normalized.retryAfter,
        requestId: normalized.requestId,
        path: normalized.path,
        isNetworkError: normalized.isNetworkError,
        isAborted: true,
        wasDispatched:
          normalized.wasDispatched !== undefined
            ? normalized.wasDispatched
            : dispatchTracker.dispatched,
        hasBackendErrorContract: normalized.hasBackendErrorContract,
      });
    }
    throw normalized;
  }
}

/**
 * Transitions an owned `DRAFT` recipe into `PENDING_REVIEW` via
 * `POST /api/v1/recipes/{id}/submit-review`.
 */
export async function submitRecipeForReview(
  recipeId: string,
): Promise<RecipeDetailResponse> {
  const response = await apiClient.post<ApiResponse<RecipeDetailResponse>>(
    `/recipes/${encodeURIComponent(recipeId)}/submit-review`,
    {},
  );
  return response.data.data;
}

export type PublishPhase = "upload" | "create" | "submit" | "discard";

export type CreateOutcomeState =
  | "IDLE"
  | "UNKNOWN_CREATE_OUTCOME"
  | "KNOWN_DRAFT";

const DEFINITIVE_CREATE_REJECTION_STATUSES = new Set<number>([
  400, 401, 403, 404, 405, 409, 413, 415, 422, 429,
]);

/**
 * Backend `errorCode` allowlist proven by Spring Security, CSRF, Rate-Limit,
 * Bean Validation, GlobalExceptionHandler, and `@Transactional` domain guards
 * to reject `POST /api/v1/recipes` without committing a new `DRAFT`.
 */
const DEFINITIVE_CREATE_REJECTION_CODES = new Set<string>([
  BACKEND_ERROR_CODES.VALIDATION_ERROR,
  BACKEND_ERROR_CODES.BAD_REQUEST,
  BACKEND_ERROR_CODES.INVALID_REQUEST_BODY,
  BACKEND_ERROR_CODES.UNSUPPORTED_MEDIA_TYPE,
  BACKEND_ERROR_CODES.MEDIA_FILE_TOO_LARGE,
  "METHOD_NOT_ALLOWED",
  BACKEND_ERROR_CODES.UNAUTHORIZED,
  BACKEND_ERROR_CODES.INVALID_ACCESS_TOKEN,
  BACKEND_ERROR_CODES.REFRESH_TOKEN_INVALID,
  BACKEND_ERROR_CODES.REFRESH_TOKEN_EXPIRED,
  BACKEND_ERROR_CODES.REFRESH_TOKEN_REUSED,
  BACKEND_ERROR_CODES.REFRESH_CONCURRENT_CONFLICT,
  BACKEND_ERROR_CODES.CSRF_TOKEN_INVALID,
  BACKEND_ERROR_CODES.ORIGIN_NOT_ALLOWED,
  BACKEND_ERROR_CODES.FORBIDDEN,
  BACKEND_ERROR_CODES.ACCOUNT_LOCKED,
  BACKEND_ERROR_CODES.ACCOUNT_DISABLED,
  "ACCOUNT_NOT_ACTIVE",
  BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
  BACKEND_ERROR_CODES.RESOURCE_NOT_FOUND,
  "CATEGORY_NOT_FOUND",
  "INGREDIENT_NOT_FOUND",
  "UNSUPPORTED_INGREDIENT_UNIT",
  "INVALID_COOKING_STEPS",
  "MULTIPLE_PRIMARY_IMAGES",
  "RECIPE_INCOMPLETE",
  "MEDIA_ASSET_NOT_FOUND",
  "MEDIA_SCOPE_MISMATCH",
  "MEDIA_PUBLIC_ID_REQUIRED",
  "MEDIA_ASSET_FORBIDDEN",
  BACKEND_ERROR_CODES.DUPLICATE_RESOURCE,
  "CONFLICT",
  "DATA_INTEGRITY_VIOLATION",
  "RECIPE_CODE_ALREADY_EXISTS",
  "RECIPE_SLUG_ALREADY_EXISTS",
  "TAG_SLUG_CONFLICT",
  "RECIPE_CODE_GENERATION_FAILED",
  "MEDIA_ASSET_NOT_STAGED",
  "MEDIA_ASSET_EXPIRED",
  "MEDIA_ASSET_NOT_ATTACHED",
]);

/**
 * Returns true only when `POST /api/v1/recipes` cancellation was explicitly
 * proven to happen BEFORE the request left the client transport.
 */
export function isPreDispatchCreateAbortError(error: unknown): boolean {
  const apiError = normalizeApiError(error);
  return apiError.isAborted && apiError.wasDispatched === false;
}

/**
 * Fail-closed outcome classifier for `POST /api/v1/recipes`: returns true for
 * network/socket drops, timeouts (`ECONNABORTED`/`ETIMEDOUT`), resets (`ECONNRESET`),
 * any `5xx` (`500`, `502`, `503`, `504`), HTTP `408`, non-Backend proxy errors without
 * structured `errorCode`, unknown `4xx` codes, and cancellations not proven pre-dispatch.
 */
export function isAmbiguousCreateOutcomeError(error: unknown): boolean {
  const apiError = normalizeApiError(error);

  if (apiError.isAborted) {
    return apiError.wasDispatched !== false;
  }

  if (apiError.isNetworkError || apiError.status === 0 || apiError.status >= 500) {
    return true;
  }

  if (!apiError.hasBackendErrorContract) {
    return true;
  }

  if (!DEFINITIVE_CREATE_REJECTION_STATUSES.has(apiError.status)) {
    return true;
  }

  return !DEFINITIVE_CREATE_REJECTION_CODES.has(apiError.errorCode);
}

export interface MappedRecipePublishError {
  title: string;
  message: string;
  tone: "error" | "warning" | "info";
  fieldErrors: Record<string, string>;
  requiresReauth: boolean;
}

export function mapRecipePublishApiError(
  error: unknown,
  phase: PublishPhase,
): MappedRecipePublishError {
  const apiError = normalizeApiError(error);
  const fieldErrors: Record<string, string> = {};

  for (const detail of apiError.fieldErrors) {
    if (detail.field && detail.message.trim() && !fieldErrors[detail.field]) {
      fieldErrors[detail.field] = detail.message.trim();
    }
  }

  if (phase === "create" && isPreDispatchCreateAbortError(error)) {
    return {
      title: "Yêu cầu đã được hủy trước khi gửi",
      message:
        "Yêu cầu tạo công thức đã được hủy trước khi gửi tới máy chủ nên chưa có bản nháp nào được tạo. Toàn bộ dữ liệu bạn đã nhập vẫn được giữ nguyên để tiếp tục.",
      tone: "info",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (phase === "create" && isAmbiguousCreateOutcomeError(error)) {
    return {
      title: "Không thể xác định công thức đã được lưu hay chưa",
      message:
        "Không nhận được phản hồi xác nhận từ chối rõ ràng sau khi gửi yêu cầu (mất kết nối, timeout, hủy giữa chừng hoặc lỗi 5xx/cổng trung gian). Backend có thể đã tạo bản nháp và gắn ảnh tải lên; chức năng tự động đối soát/Idempotency-Key hoặc tra cứu bản nháp cá nhân hiện chưa được hỗ trợ. Hệ thống đã khóa tạo mới và khóa xóa ảnh tạm; dữ liệu và trạng thái bảo vệ chỉ tồn tại trong bộ nhớ trang hiện tại (sẽ mất nếu tải lại, đóng tab hoặc quay lại/rời trang).",
      tone: "warning",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (apiError.isNetworkError) {
    return {
      title: "Không thể kết nối tới máy chủ",
      message:
        phase === "upload"
          ? "Chưa thể tải ảnh lên vì mất kết nối máy chủ. Bạn có thể thử lại sau khi kết nối ổn định."
          : "Hệ thống Backend hiện chưa phản hồi. Dữ liệu bạn đã nhập vẫn được giữ lại để thử lại an toàn.",
      tone: "warning",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (
    apiError.status === 401 ||
    apiError.errorCode === BACKEND_ERROR_CODES.UNAUTHORIZED ||
    apiError.errorCode === BACKEND_ERROR_CODES.INVALID_ACCESS_TOKEN ||
    apiError.errorCode === BACKEND_ERROR_CODES.REFRESH_TOKEN_EXPIRED ||
    apiError.errorCode === BACKEND_ERROR_CODES.REFRESH_TOKEN_INVALID
  ) {
    return {
      title: "Phiên đăng nhập đã hết hạn",
      message:
        "Vui lòng đăng nhập lại để tiếp tục tải ảnh hoặc gửi công thức của bạn.",
      tone: "warning",
      fieldErrors,
      requiresReauth: true,
    };
  }

  if (
    apiError.errorCode === BACKEND_ERROR_CODES.CSRF_TOKEN_INVALID ||
    apiError.errorCode === BACKEND_ERROR_CODES.ORIGIN_NOT_ALLOWED
  ) {
    return {
      title: "Phiên bảo mật CSRF cần làm mới",
      message:
        "Yêu cầu chưa qua kiểm tra bảo mật CSRF/Origin. Hãy làm mới trang hoặc thử gửi lại.",
      tone: "warning",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED) {
    const retryHint =
      apiError.retryAfter && apiError.retryAfter > 0
        ? ` Vui lòng thử lại sau ${apiError.retryAfter} giây.`
        : " Vui lòng đợi ít phút rồi thử lại.";
    return {
      title: "Thao tác quá nhanh",
      message: `Bạn đã vượt giới hạn gửi yêu cầu.${retryHint}`,
      tone: "warning",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (apiError.status === 403 || apiError.errorCode === BACKEND_ERROR_CODES.FORBIDDEN) {
    return {
      title: "Không có quyền thực hiện thao tác",
      message:
        apiError.message ||
        "Tài khoản hiện tại không đủ quyền hoặc không sở hữu tài nguyên này.",
      tone: "error",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (
    apiError.errorCode === "MEDIA_STORAGE_UNAVAILABLE" ||
    apiError.status === 503
  ) {
    return {
      title:
        phase === "upload"
          ? "Dịch vụ tải ảnh đang tắt hoặc tạm gián đoạn"
          : "Dịch vụ tạm thời gián đoạn",
      message:
        phase === "upload"
          ? "Máy chủ Cloudinary Media hiện chưa được kích hoạt hoặc đang gián đoạn. Bạn vẫn có thể lưu hoặc gửi công thức chưa kèm ảnh."
          : "Dịch vụ Backend tạm thời chưa sẵn sàng. Bạn hãy thử lại sau ít phút.",
      tone: "warning",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (apiError.errorCode === "MEDIA_ASSET_NOT_STAGED" || apiError.errorCode === "MEDIA_ASSET_EXPIRED") {
    return {
      title: "Ảnh tạm cần được tải lại",
      message:
        "Một hoặc nhiều ảnh đã hết hạn staging hoặc đã được gắn trước đó. Hãy gỡ ảnh lỗi và tải lại ảnh mới trước khi gửi.",
      tone: "warning",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (apiError.errorCode === "UNSUPPORTED_INGREDIENT_UNIT") {
    return {
      title: "Đơn vị nguyên liệu chưa hợp lệ",
      message: apiError.message,
      tone: "error",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (apiError.errorCode === "RECIPE_INCOMPLETE") {
    return {
      title: "Công thức chưa đủ điều kiện gửi duyệt",
      message:
        "Công thức cần có ít nhất 1 nguyên liệu và 1 bước thực hiện trước khi gửi kiểm duyệt.",
      tone: "warning",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (apiError.errorCode === "TAG_SLUG_CONFLICT") {
    return {
      title: "Thẻ gắn công thức bị trùng nghĩa",
      message:
        "Hai thẻ bạn nhập tạo thành cùng một đường dẫn (slug). Hãy giữ một thẻ đại diện duy nhất.",
      tone: "error",
      fieldErrors,
      requiresReauth: false,
    };
  }

  if (apiError.errorCode === BACKEND_ERROR_CODES.VALIDATION_ERROR) {
    return {
      title: "Dữ liệu công thức chưa hợp lệ",
      message:
        Object.keys(fieldErrors).length > 0
          ? "Vui lòng kiểm tra lại các trường thông tin được đánh dấu bên dưới."
          : apiError.message,
      tone: "error",
      fieldErrors,
      requiresReauth: false,
    };
  }

  return {
    title:
      phase === "upload"
        ? "Tải ảnh lên thất bại"
        : phase === "discard"
          ? "Chưa thể xóa ảnh tạm trên máy chủ"
          : phase === "submit"
            ? "Chưa thể gửi công thức đi duyệt"
            : "Lưu công thức không thành công",
    message: apiError.message || "Không thể hoàn tất thao tác. Vui lòng thử lại.",
    tone: "error",
    fieldErrors,
    requiresReauth: false,
  };
}
