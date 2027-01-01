import type { RoleName, UserStatus } from "@/features/auth/types";
import type {
  RecipeReviewSummaryResponse,
  ReviewModerationStatus,
} from "@/features/interaction/types";
import type {
  ReportModerationAction,
  ReportReasonType,
  ReportStatus,
  ReportTargetType,
} from "@/features/moderation/types";
import type {
  RecipeDetailResponse,
  RecipeDifficulty,
  RecipeImageType,
  RecipeSourceType,
  RecipeSummaryResponse,
  UserSummaryResponse,
} from "@/features/recipes/types";

export const ADMIN_QUEUE_LIMIT_OPTIONS = [5, 10, 20] as const;
export type AdminQueueLimit = (typeof ADMIN_QUEUE_LIMIT_OPTIONS)[number];
export const DEFAULT_ADMIN_QUEUE_LIMIT: AdminQueueLimit = 5;

/**
 * Exact TypeScript projection of Backend `AdminDashboardSummaryResponse.RecipeSourceStats`.
 */
export interface AdminRecipeSourceStats {
  manual: number | null;
  imported: number | null;
  userSubmission: number | null;
}

/**
 * Exact TypeScript projection of Backend `AdminDashboardSummaryResponse.RecipeStats`.
 */
export interface AdminRecipeStats {
  totalNonDeleted: number | null;
  draft: number | null;
  pendingReview: number | null;
  published: number | null;
  rejected: number | null;
  archived: number | null;
  softDeleted: number | null;
  bySource: AdminRecipeSourceStats | null;
}

/**
 * Exact TypeScript projection of Backend `AdminDashboardSummaryResponse.UserStats`.
 */
export interface AdminUserStats {
  total: number | null;
  active: number | null;
  locked: number | null;
  disabled: number | null;
  emailVerified: number | null;
  activeAdmins: number | null;
}

/**
 * Exact TypeScript projection of Backend `AdminDashboardSummaryResponse.CatalogStats`.
 */
export interface AdminCatalogStats {
  totalCategories: number | null;
  activeCategories: number | null;
  inactiveCategories: number | null;
  totalIngredients: number | null;
  activeIngredients: number | null;
  inactiveIngredients: number | null;
}

/**
 * Exact TypeScript projection of Backend `AdminDashboardSummaryResponse.MediaStats`.
 */
export interface AdminMediaStats {
  totalAssets: number | null;
  uploadPending: number | null;
  staged: number | null;
  attached: number | null;
  deletePending: number | null;
  deleted: number | null;
  deleteFailed: number | null;
}

/**
 * Pending review queue item matching Backend `RecipeSummaryResponse`, including admin lifecycle fields.
 */
export interface AdminPendingRecipeSummary
  extends Omit<RecipeSummaryResponse, "status"> {
  status: RecipeSummaryResponse["status"] | "ARCHIVED";
  archivedAt?: string | null;
  version?: number;
  deleted?: boolean;
}

/**
 * Normalized frontend projection of Backend `AdminDashboardSummaryResponse`.
 * Missing fields remain explicitly `null` rather than being fabricated as `0`.
 */
export interface AdminDashboardSummary {
  recipes: AdminRecipeStats | null;
  users: AdminUserStats | null;
  catalog: AdminCatalogStats | null;
  media: AdminMediaStats | null;
  pendingReviewQueue: AdminPendingRecipeSummary[] | null;
}

export const ADMIN_CATEGORY_SORT_WHITELIST = [
  "sortOrder",
  "name",
  "code",
  "slug",
  "active",
  "createdAt",
  "updatedAt",
] as const;

export type AdminCategorySortField =
  (typeof ADMIN_CATEGORY_SORT_WHITELIST)[number];

export type AdminCategorySortOptionValue =
  | "sortOrder,asc"
  | "name,asc"
  | "name,desc"
  | "code,asc"
  | "updatedAt,desc"
  | "active,desc";

export const ADMIN_CATEGORY_SORT_OPTIONS: readonly {
  value: AdminCategorySortOptionValue;
  label: string;
}[] = [
  { value: "sortOrder,asc", label: "Thứ tự ưu tiên ↑" },
  { value: "name,asc", label: "Tên (A → Z)" },
  { value: "name,desc", label: "Tên (Z → A)" },
  { value: "code,asc", label: "Mã danh mục (A → Z)" },
  { value: "updatedAt,desc", label: "Cập nhật mới nhất" },
  { value: "active,desc", label: "Trạng thái hiển thị" },
] as const;

export type AdminCategoryActiveFilter = "all" | "active" | "inactive";

/**
 * Exact TypeScript projection of Backend `CategoryResponse`.
 */
export interface AdminCategoryResponse {
  id: string;
  code: string;
  name: string;
  slug: string;
  description: string | null;
  imageUrl: string | null;
  imagePublicId: string | null;
  sortOrder: number;
  active: boolean;
  createdAt: string;
  updatedAt: string;
  aliases?: string[];
}

export interface AdminCategoryListParams {
  q?: string;
  active?: boolean | null;
  page?: number;
  size?: number;
  sort?: string;
}

export interface AdminCategoryListResult {
  items: AdminCategoryResponse[];
  meta: {
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    hasNext: boolean;
  };
}

/**
 * Exact TypeScript projection of Backend `CreateCategoryRequest` and `UpdateCategoryRequest`.
 */
export interface AdminCategoryUpsertPayload {
  code: string;
  name: string;
  slug: string | null;
  description: string | null;
  imageUrl: string | null;
  imagePublicId: string | null;
  sortOrder: number;
  active: boolean;
}

/**
 * Exact 12 canonical values of Backend `com.cookly.ingredient.entity.IngredientGroup`.
 */
export const INGREDIENT_GROUPS = [
  "MEAT_SEAFOOD",
  "VEGETABLE",
  "FRUIT",
  "SPICE",
  "HERB",
  "GRAIN",
  "DAIRY",
  "OIL_SAUCE",
  "EGG_TOFU",
  "NUT_SEED",
  "BEVERAGE",
  "OTHER",
] as const;

export type CanonicalIngredientGroup = (typeof INGREDIENT_GROUPS)[number];

export const INGREDIENT_GROUP_META: Record<
  CanonicalIngredientGroup,
  { label: string; badgeVariant: "neutral" | "sage" | "terracotta" | "butter" | "outline" }
> = {
  MEAT_SEAFOOD: { label: "Thịt & Hải sản", badgeVariant: "terracotta" },
  VEGETABLE: { label: "Rau củ", badgeVariant: "sage" },
  FRUIT: { label: "Trái cây", badgeVariant: "butter" },
  SPICE: { label: "Gia vị khô", badgeVariant: "butter" },
  HERB: { label: "Rau thơm", badgeVariant: "sage" },
  GRAIN: { label: "Ngũ cốc & Tinh bột", badgeVariant: "neutral" },
  DAIRY: { label: "Sữa & Phô mai", badgeVariant: "outline" },
  OIL_SAUCE: { label: "Dầu & Nước chấm", badgeVariant: "butter" },
  EGG_TOFU: { label: "Trứng & Đậu phụ", badgeVariant: "neutral" },
  NUT_SEED: { label: "Hạt & Ngũ cốc dầu", badgeVariant: "neutral" },
  BEVERAGE: { label: "Đồ uống", badgeVariant: "outline" },
  OTHER: { label: "Khác", badgeVariant: "outline" },
} as const;

export function getIngredientGroupDisplay(rawGroup: string | null | undefined): {
  code: string;
  label: string;
  badgeVariant: "neutral" | "sage" | "terracotta" | "butter" | "outline";
} {
  const code = (rawGroup ?? "").trim() || "OTHER";
  if (code in INGREDIENT_GROUP_META) {
    const meta = INGREDIENT_GROUP_META[code as CanonicalIngredientGroup];
    return { code, label: meta.label, badgeVariant: meta.badgeVariant };
  }
  return { code, label: code, badgeVariant: "outline" };
}

/**
 * Exact Backend `IngredientAdminController.ADMIN_SORT_FIELDS`.
 * Note: `id` is intentionally absent from Backend ingredient sort allowlist.
 */
export const ADMIN_INGREDIENT_SORT_WHITELIST = [
  "name",
  "code",
  "ingredientGroup",
  "active",
  "createdAt",
  "updatedAt",
] as const;

export type AdminIngredientSortField =
  (typeof ADMIN_INGREDIENT_SORT_WHITELIST)[number];

export type AdminIngredientSortOptionValue =
  | "name,asc"
  | "name,desc"
  | "code,asc"
  | "ingredientGroup,asc"
  | "updatedAt,desc"
  | "createdAt,desc"
  | "active,desc";

export const ADMIN_INGREDIENT_SORT_OPTIONS: readonly {
  value: AdminIngredientSortOptionValue;
  label: string;
}[] = [
  { value: "name,asc", label: "Tên (A → Z)" },
  { value: "name,desc", label: "Tên (Z → A)" },
  { value: "code,asc", label: "Mã nguyên liệu (A → Z)" },
  { value: "ingredientGroup,asc", label: "Nhóm nguyên liệu (A → Z)" },
  { value: "updatedAt,desc", label: "Cập nhật mới nhất" },
  { value: "createdAt,desc", label: "Mới tạo gần nhất" },
  { value: "active,desc", label: "Trạng thái hiển thị" },
] as const;

export type AdminIngredientActiveFilter = "all" | "active" | "inactive";

/**
 * Exact TypeScript projection of Backend `IngredientResponse`.
 */
export interface AdminIngredientResponse {
  id: string;
  code: string;
  name: string;
  normalizedName: string;
  ingredientGroup: string;
  defaultUnit: string;
  allowedUnits: string[];
  imageUrl: string | null;
  imagePublicId: string | null;
  active: boolean;
  createdAt: string;
  updatedAt: string;
  aliases?: string[];
}

export interface AdminIngredientListParams {
  q?: string;
  ingredientGroup?: string | null;
  active?: boolean | null;
  page?: number;
  size?: number;
  sort?: string;
}

export interface AdminIngredientListResult {
  items: AdminIngredientResponse[];
  meta: {
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    hasNext: boolean;
  };
}

/**
 * Exact TypeScript projection of Backend `CreateIngredientRequest` / `UpdateIngredientRequest`.
 */
export interface AdminIngredientUpsertPayload {
  code: string;
  name: string;
  ingredientGroup: string;
  defaultUnit: string;
  allowedUnits: string[];
  imageUrl: string | null;
  imagePublicId: string | null;
  active: boolean;
  aliases?: string[];
}

export type AdminRecipeStatus = RecipeSummaryResponse["status"] | "ARCHIVED";

export const ADMIN_RECIPE_STATUS_OPTIONS: readonly AdminRecipeStatus[] = [
  "DRAFT",
  "PENDING_REVIEW",
  "PUBLISHED",
  "REJECTED",
  "ARCHIVED",
] as const;

export const ADMIN_RECIPE_SOURCE_OPTIONS: readonly RecipeSourceType[] = [
  "MANUAL",
  "IMPORT",
  "USER_SUBMISSION",
] as const;

export const ADMIN_RECIPE_DIFFICULTY_OPTIONS: readonly RecipeDifficulty[] = [
  "EASY",
  "MEDIUM",
  "HARD",
] as const;

/**
 * Exact allowlist from Backend `RecipeAdminController.ADMIN_SORT_FIELDS`.
 */
export const ADMIN_RECIPE_SORT_WHITELIST = [
  "publishedAt",
  "archivedAt",
  "createdAt",
  "updatedAt",
  "title",
  "cookTimeMinutes",
  "prepTimeMinutes",
  "servings",
  "difficulty",
  "status",
  "sourceType",
  "recipeCode",
  "id",
] as const;

export type AdminRecipeSortField = (typeof ADMIN_RECIPE_SORT_WHITELIST)[number];

export type AdminRecipeSortOptionValue =
  | "createdAt,desc"
  | "updatedAt,desc"
  | "title,asc"
  | "title,desc"
  | "recipeCode,asc"
  | "publishedAt,desc"
  | "cookTimeMinutes,asc"
  | "status,asc";

export const ADMIN_RECIPE_SORT_OPTIONS: readonly {
  value: AdminRecipeSortOptionValue;
  label: string;
}[] = [
  { value: "createdAt,desc", label: "Mới tạo nhất" },
  { value: "updatedAt,desc", label: "Cập nhật gần nhất" },
  { value: "title,asc", label: "Tên công thức (A → Z)" },
  { value: "title,desc", label: "Tên công thức (Z → A)" },
  { value: "recipeCode,asc", label: "Mã công thức (A → Z)" },
  { value: "publishedAt,desc", label: "Xuất bản gần nhất" },
  { value: "cookTimeMinutes,asc", label: "Thời gian nấu tăng dần" },
  { value: "status,asc", label: "Theo trạng thái" },
] as const;

/**
 * Exact TypeScript projection of Backend `RecipeSummaryResponse` for Admin lists.
 */
export interface AdminRecipeSummaryResponse
  extends Omit<RecipeSummaryResponse, "status"> {
  status: AdminRecipeStatus;
  archivedAt: string | null;
  version: number;
  deleted: boolean;
}

/**
 * Exact TypeScript projection of Backend `RecipeDetailResponse` for Admin endpoints.
 */
export interface AdminRecipeDetailResponse
  extends Omit<RecipeDetailResponse, "status"> {
  status: AdminRecipeStatus;
  archivedAt: string | null;
  version: number;
}

export interface AdminRecipeListParams {
  q?: string;
  status?: AdminRecipeStatus | null;
  sourceType?: RecipeSourceType | null;
  category?: string | null;
  difficulty?: RecipeDifficulty | null;
  maxCookTime?: number | null;
  maxCalories?: number | null;
  tag?: string | null;
  authorId?: string | null;
  includeDeleted?: boolean;
  page?: number;
  size?: number;
  sort?: string;
}

export interface AdminRecipeListResult {
  items: AdminRecipeSummaryResponse[];
  meta: {
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    hasNext: boolean;
  };
}

export interface AdminRecipeIngredientPayload {
  ingredientId: string | null;
  ingredientName: string | null;
  groupName: string | null;
  quantity: number | null;
  unit: string | null;
  preparationNote: string | null;
  optional: boolean;
  sortOrder: number;
}

export interface AdminCookingStepPayload {
  stepNumber: number;
  title: string | null;
  instruction: string;
  durationSeconds: number | null;
  tip: string | null;
}

export interface AdminRecipeImagePayload {
  imageType: RecipeImageType;
  stepNumber: number | null;
  cloudinaryPublicId: string;
  imageUrl: string;
  altText: string | null;
  primary: boolean;
  sortOrder: number;
}

export interface AdminRecipeNutritionPayload {
  calories: number | null;
  proteinG: number | null;
  carbsG: number | null;
  fatG: number | null;
  fiberG: number | null;
  sugarG: number | null;
  sodiumMg: number | null;
  servingUnit: string | null;
}

/**
 * Exact TypeScript projection of Backend `CreateRecipeRequest`.
 */
export interface AdminCreateRecipePayload {
  recipeCode: string | null;
  title: string;
  slug: string | null;
  summary: string | null;
  description: string | null;
  categoryId: string;
  difficulty: RecipeDifficulty;
  prepTimeMinutes: number;
  cookTimeMinutes: number;
  servings: number;
  ingredients: AdminRecipeIngredientPayload[];
  cookingSteps: AdminCookingStepPayload[];
  images: AdminRecipeImagePayload[];
  nutrition: AdminRecipeNutritionPayload | null;
  tags: string[];
}

/**
 * Exact TypeScript projection of Backend `UpdateRecipeRequest`.
 * Excludes immutable `recipeCode` and requires matching `version`.
 */
export interface AdminUpdateRecipePayload {
  title: string;
  slug: string | null;
  summary: string | null;
  description: string | null;
  categoryId: string;
  difficulty: RecipeDifficulty;
  prepTimeMinutes: number;
  cookTimeMinutes: number;
  servings: number;
  ingredients: AdminRecipeIngredientPayload[];
  cookingSteps: AdminCookingStepPayload[];
  images: AdminRecipeImagePayload[];
  nutrition: AdminRecipeNutritionPayload | null;
  tags: string[];
  version: number;
}

export type AdminModerationQueueSortOptionValue =
  | "createdAt,asc"
  | "createdAt,desc"
  | "updatedAt,desc"
  | "title,asc"
  | "recipeCode,asc";

export const ADMIN_MODERATION_QUEUE_SORT_OPTIONS: readonly {
  value: AdminModerationQueueSortOptionValue;
  label: string;
}[] = [
  { value: "createdAt,asc", label: "Ngày tạo sớm nhất (mặc định hàng đợi)" },
  { value: "createdAt,desc", label: "Ngày tạo mới nhất" },
  { value: "updatedAt,desc", label: "Cập nhật gần nhất" },
  { value: "title,asc", label: "Tên công thức (A → Z)" },
  { value: "recipeCode,asc", label: "Mã công thức (A → Z)" },
] as const;

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.entity.ModerationAction`.
 */
export type AdminModerationAction =
  | "SUBMIT_REVIEW"
  | "PUBLISH"
  | "REJECT"
  | "ARCHIVE"
  | "UNARCHIVE"
  | "SOFT_DELETE"
  | "RESTORE";

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.ModerationLogResponse`.
 */
export interface AdminModerationLogResponse {
  id: string;
  recipeId: string;
  actor: UserSummaryResponse | null;
  action: AdminModerationAction;
  fromStatus: AdminRecipeStatus | null;
  toStatus: AdminRecipeStatus;
  reason: string | null;
  createdAt: string;
}

export interface AdminModerationLogListParams {
  page?: number;
  size?: number;
}

export interface AdminModerationLogListResult {
  items: AdminModerationLogResponse[];
  meta: {
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    hasNext: boolean;
  };
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipe.dto.RejectRecipeRequest`.
 */
export interface AdminRejectRecipePayload {
  rejectionReason: string;
}

/**
 * Pairs server Recipe detail payload with the opaque HTTP `ETag` response header
 * captured directly from the same HTTP exchange (never synthesized from `version`).
 */
export interface AdminRecipeDetailWithEtag {
  recipe: AdminRecipeDetailResponse;
  etag: string | null;
}

export const ADMIN_USER_STATUS_OPTIONS: readonly UserStatus[] = [
  "ACTIVE",
  "LOCKED",
  "DISABLED",
] as const;

export const ADMIN_USER_ROLE_OPTIONS: readonly RoleName[] = [
  "USER",
  "ADMIN",
] as const;

export const ADMIN_USER_SORT_WHITELIST = [
  "createdAt",
  "updatedAt",
  "email",
  "username",
  "fullName",
  "status",
  "emailVerified",
  "lastLoginAt",
  "id",
] as const;

export type AdminUserSortField = (typeof ADMIN_USER_SORT_WHITELIST)[number];

export type AdminUserSortOptionValue =
  | "createdAt,desc"
  | "lastLoginAt,desc"
  | "fullName,asc"
  | "email,asc"
  | "updatedAt,desc"
  | "status,asc";

export const ADMIN_USER_SORT_OPTIONS: readonly {
  value: AdminUserSortOptionValue;
  label: string;
}[] = [
  { value: "createdAt,desc", label: "Mới tạo nhất" },
  { value: "lastLoginAt,desc", label: "Đăng nhập gần nhất" },
  { value: "fullName,asc", label: "Họ tên (A → Z)" },
  { value: "email,asc", label: "Email (A → Z)" },
  { value: "updatedAt,desc", label: "Cập nhật gần nhất" },
  { value: "status,asc", label: "Theo trạng thái" },
] as const;

/**
 * Exact safe TypeScript projection of Backend `UserResponse` for Admin Governance (WP04-E2A/B).
 * Strictly excludes `passwordHash`, `authVersion`, `refreshToken`, `tokenHash`, and `deletedAt`.
 */
export interface AdminUserResponse {
  id: string;
  email: string;
  username: string | null;
  fullName: string;
  avatarUrl: string | null;
  bio: string | null;
  status: UserStatus;
  emailVerified: boolean;
  emailVerifiedAt: string | null;
  lastLoginAt: string | null;
  roles: RoleName[];
  createdAt: string;
  updatedAt: string;
  adminVersion: number;
}

export interface AdminUserListParams {
  q?: string;
  status?: UserStatus | null;
  role?: RoleName | null;
  emailVerified?: boolean | null;
  page?: number;
  size?: number;
  sort?: string;
}

export interface AdminUserListResult {
  items: AdminUserResponse[];
  meta: {
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    hasNext: boolean;
  };
}

/**
 * Exact TypeScript projection of Backend `UpdateAdminUserStatusRequest`.
 */
export interface AdminUpdateUserStatusPayload {
  status: UserStatus;
  expectedAdminVersion: number;
}

/**
 * Exact TypeScript projection of Backend `UpdateAdminUserRolesRequest`.
 */
export interface AdminUpdateUserRolesPayload {
  roles: RoleName[];
  expectedAdminVersion: number;
}

export const ADMIN_IMPORT_BATCH_STATUS_OPTIONS = [
  "PREVIEWED",
  "PREVIEW_FAILED",
  "CONFIRMING",
  "COMPLETED",
  "FAILED",
  "CANCELLED",
  "EXPIRED",
] as const;

export type ImportBatchStatus =
  (typeof ADMIN_IMPORT_BATCH_STATUS_OPTIONS)[number];

export type ImportBatchAction = "CREATE" | "UPDATE" | "ERROR";

export type ImportBatchItemStatus = "VALID" | "INVALID" | "APPLIED" | "FAILED";

export const ADMIN_IMPORT_SORT_WHITELIST = [
  "id",
  "createdAt",
  "updatedAt",
  "expiresAt",
  "confirmedAt",
  "completedAt",
  "status",
  "totalRecipes",
  "errorCount",
  "originalFilename",
] as const;

export type AdminImportSortField = (typeof ADMIN_IMPORT_SORT_WHITELIST)[number];

export type AdminImportSortOptionValue =
  | "createdAt,desc"
  | "updatedAt,desc"
  | "expiresAt,asc"
  | "completedAt,desc"
  | "errorCount,desc"
  | "totalRecipes,desc"
  | "status,asc";

export const ADMIN_IMPORT_SORT_OPTIONS: readonly {
  value: AdminImportSortOptionValue;
  label: string;
}[] = [
  { value: "createdAt,desc", label: "Mới tạo gần nhất" },
  { value: "updatedAt,desc", label: "Cập nhật gần nhất" },
  { value: "completedAt,desc", label: "Hoàn tất gần nhất" },
  { value: "expiresAt,asc", label: "Sắp hết hạn nhất" },
  { value: "errorCount,desc", label: "Nhiều lỗi nhất" },
  { value: "totalRecipes,desc", label: "Nhiều công thức nhất" },
  { value: "status,asc", label: "Theo trạng thái" },
] as const;

/**
 * Exact TypeScript projection of Backend `com.cookly.recipeimport.dto.ImportIssue`.
 */
export interface ImportIssue {
  sheet: string;
  rowNumber: number | null;
  column: string | null;
  code: string;
  message: string;
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipeimport.dto.ImportBatchItemResponse`.
 */
export interface ImportBatchItemResponse {
  id: string;
  rowNumber: number;
  recipeCode: string | null;
  title: string | null;
  action: ImportBatchAction;
  status: ImportBatchItemStatus;
  targetRecipeId: string | null;
  targetRecipeVersion: number | null;
  targetStatus: AdminRecipeStatus | null;
  ingredientCount: number;
  cookingStepCount: number;
  imageCount: number;
  errors: ImportIssue[];
  warnings: ImportIssue[];
}

/**
 * Exact TypeScript projection of Backend `ImportBatchResultPayload.ImportedRecipeOutcome`.
 */
export interface ImportedRecipeOutcome {
  rowNumber: number;
  recipeCode: string;
  action: ImportBatchAction;
  recipeId: string;
  slug: string;
  recipeStatus: AdminRecipeStatus;
  version: number;
  uploadedImageCount: number;
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipeimport.model.ImportBatchResultPayload`.
 */
export interface ImportBatchResultPayload {
  batchId: string;
  status: ImportBatchStatus;
  createdCount: number;
  updatedCount: number;
  errorItemCount: number;
  confirmedAt: string | null;
  completedAt: string | null;
  items: ImportedRecipeOutcome[];
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipeimport.dto.ImportBatchDetailResponse`.
 */
export interface ImportBatchDetailResponse {
  batchId: string;
  status: ImportBatchStatus;
  originalFilename: string;
  archiveSha256: string;
  archiveSizeBytes: number;
  totalRecipes: number;
  createCount: number;
  updateCount: number;
  errorItemCount: number;
  validCount: number;
  warningCount: number;
  errorCount: number;
  canConfirm: boolean;
  uploadedById: string;
  uploadedByEmail: string | null;
  confirmedById: string | null;
  confirmedByEmail: string | null;
  expiresAt: string;
  confirmedAt: string | null;
  completedAt: string | null;
  cancelledAt: string | null;
  failureReason: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
  globalErrors: ImportIssue[];
  items: ImportBatchItemResponse[];
  result: ImportBatchResultPayload | null;
}

/**
 * Exact TypeScript projection of Backend `com.cookly.recipeimport.dto.ImportBatchSummaryResponse`.
 */
export interface ImportBatchSummaryResponse {
  batchId: string;
  status: ImportBatchStatus;
  originalFilename: string;
  archiveSha256: string;
  archiveSizeBytes: number;
  totalRecipes: number;
  validCount: number;
  warningCount: number;
  errorCount: number;
  globalErrorCount: number;
  canConfirm: boolean;
  uploadedById: string;
  uploadedByEmail: string | null;
  confirmedById: string | null;
  confirmedByEmail: string | null;
  expiresAt: string;
  confirmedAt: string | null;
  completedAt: string | null;
  cancelledAt: string | null;
  failureReason: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface AdminImportBatchListParams {
  status?: ImportBatchStatus | null;
  page?: number;
  size?: number;
  sort?: string;
}

export interface AdminImportBatchListResult {
  items: ImportBatchSummaryResponse[];
  meta: {
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    hasNext: boolean;
  };
}

export interface AdminModerationReportSummaryResponse {
  id: string;
  targetType: ReportTargetType;
  targetId: string;
  reporter: UserSummaryResponse | null;
  targetAuthor: UserSummaryResponse | null;
  targetContentSnapshot: string;
  reasonType: ReportReasonType;
  reasonDetail: string | null;
  status: ReportStatus;
  resolutionAction: ReportModerationAction | null;
  resolutionNote: string | null;
  resolvedBy: UserSummaryResponse | null;
  resolvedAt: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
}

export interface ReportModerationLogResponse {
  id: string;
  moderationReportId: string;
  actor: UserSummaryResponse | null;
  action: ReportModerationAction;
  fromStatus: ReportStatus | null;
  toStatus: ReportStatus;
  note: string | null;
  targetSnapshotAtAction: string;
  createdAt: string;
}

export interface AdminModerationReportDetailResponse {
  id: string;
  targetType: ReportTargetType;
  targetId: string;
  reporter: UserSummaryResponse | null;
  targetAuthor: UserSummaryResponse | null;
  targetContentSnapshot: string;
  currentTargetState: string;
  currentTargetContent: string | null;
  targetReviewEtag: string | null;
  reasonType: ReportReasonType;
  reasonDetail: string | null;
  status: ReportStatus;
  resolutionAction: ReportModerationAction | null;
  resolutionNote: string | null;
  resolvedBy: UserSummaryResponse | null;
  resolvedAt: string | null;
  version: number;
  createdAt: string;
  updatedAt: string;
  logs: ReportModerationLogResponse[];
}

export interface AdminModerationReportDetailWithEtag {
  report: AdminModerationReportDetailResponse;
  etag: string | null;
}

export interface AdminModerationReportListParams {
  status?: ReportStatus | null;
  targetType?: ReportTargetType | null;
  reasonType?: ReportReasonType | null;
  page?: number;
  size?: number;
  sort?: "createdAt,asc" | "createdAt,desc" | "updatedAt,desc";
}

export interface AdminModerationReportListResult {
  items: AdminModerationReportSummaryResponse[];
  meta: {
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    hasNext: boolean;
  };
}

export interface AdminModerateReportPayload {
  action: ReportModerationAction;
  note?: string | null;
}

export interface AdminReviewDetailResponse {
  id: string;
  recipeId: string;
  recipeTitle: string;
  recipeStatus: AdminRecipeStatus;
  user: UserSummaryResponse | null;
  rating: number;
  comment: string | null;
  moderationStatus: ReviewModerationStatus;
  moderationReason: string | null;
  moderatedBy: UserSummaryResponse | null;
  moderatedAt: string | null;
  version: number;
  deletedAt: string | null;
  createdAt: string;
  updatedAt: string;
  recipeSummary: RecipeReviewSummaryResponse | null;
}

export interface AdminReviewDetailWithEtag {
  review: AdminReviewDetailResponse;
  etag: string | null;
}

export type ReviewAuditModerationAction =
  | AdminModerationAction
  | "RESTORE_REVIEW";

export interface ReviewModerationLogResponse {
  id: string;
  reviewId: string;
  recipeId: string;
  actor: UserSummaryResponse | null;
  action: ReviewAuditModerationAction;
  fromStatus: string | null;
  toStatus: string;
  reason: string | null;
  createdAt: string;
}

export interface AdminReviewModerationLogListResult {
  items: ReviewModerationLogResponse[];
  meta: {
    page: number;
    size: number;
    totalElements: number;
    totalPages: number;
    hasNext: boolean;
  };
}

export interface AdminRestoreReviewPayload {
  reason?: string | null;
}
