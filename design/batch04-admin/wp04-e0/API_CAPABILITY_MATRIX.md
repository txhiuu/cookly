# WP04-E0 — API Capability Matrix

> **Trạng thái tài liệu:** `DESIGN_REVIEW` (`WP04-E0-R1 = REVIEW ACCEPTED`, `WP04-E0-R2.2 = DESIGN_REVIEW` đồng bộ sau Gemini Review).
> **Nguồn:** đọc trực tiếp source Backend và Web trong working tree (chưa commit). Chưa chạy live integration E2E cho toàn bộ màn hình WP04-E.
> **Quyền của mọi dòng `/api/v1/admin/**`:** `ROLE_ADMIN` (`@PreAuthorize("hasRole('ADMIN')")` ở mức controller/class).
> **Envelope & Lỗi:** Response bọc trong `ApiResponse<T>`; danh sách kèm `PageMeta(page, size, totalElements, totalPages, hasNext)`. Lỗi theo `ErrorResponse(success, timestamp, status, errorCode, message, path, fieldErrors)`.

**Phân loại trạng thái triển khai trong tài liệu này:**
- **`IMPLEMENTED AND VERIFIED`**: Đã kiểm chứng trực tiếp trong source code Backend hiện có (`RecipeAdminController`, `RecipeServiceImpl`, `RecipeMapper`, `AdminUserController`, `AdminUserServiceImpl`, `UserServiceImpl`, `User`, DTOs, `CorsConfig`, `GlobalExceptionHandler`).
- **`IMPLEMENTED BUT NOT LIVE-VERIFIED`**: Thuộc phạm vi code hiện có (hoặc hạ tầng Batch 03 / D1 / D2) nhưng chưa chạy live integration/browser end-to-end cho luồng Admin Recipe/User mới.
- **`PROPOSED BACKEND CHANGE`**: Hợp đồng mới dự kiến triển khai ở `WP04-E1A` và `WP04-E2A` — **CHƯA TỒN TẠI trong Backend hiện tại**.
- **`FUTURE FRONTEND IMPLEMENTATION`**: Giao diện Admin dự kiến triển khai ở `WP04-E1B1`, `WP04-E1B2`, `WP04-E2B`.

**Ký hiệu bảng khả năng API hiện tại:** `S` = SUPPORTED (`IMPLEMENTED AND VERIFIED` qua source) · `P` = PARTIALLY SUPPORTED · `N` = NOT SUPPORTED (cần `PROPOSED BACKEND CHANGE` hoặc không hỗ trợ).

## Lỗi dùng chung

| HTTP | errorCode | Khi nào |
|---|---|---|
| 401 | `UNAUTHORIZED`, `INVALID_ACCESS_TOKEN` | Thiếu token, hoặc `auth_version` không còn khớp |
| 403 | `FORBIDDEN` | Không có ROLE_ADMIN |
| 403 | `ACCOUNT_LOCKED`, `ACCOUNT_DISABLED` | Tài khoản người gọi bị khóa / vô hiệu hóa |
| 400 | `VALIDATION_ERROR`, `BAD_REQUEST`, `INVALID_REQUEST_BODY` | Sai kiểu, sai ràng buộc, sort không hỗ trợ |
| 409 | `OPTIMISTIC_LOCK_CONFLICT`, `DATA_INTEGRITY_VIOLATION` | Ghi đồng thời / ràng buộc DB |
| 500 | `INTERNAL_SERVER_ERROR` | Lỗi không xử lý |

## 1. Recipe Management

| Module | Screen | Action | Method | Endpoint | Request DTO | Response DTO | Permission | Error cases | Mức |
|---|---|---|---|---|---|---|---|---|---|
| Recipe | List | Liệt kê, tìm, lọc | GET | `/api/v1/admin/recipes` | query (bảng dưới) | `RecipeSummaryResponse[]` + `PageMeta` | ADMIN | 400 sort/size, `SEARCH_KEYWORD_TOO_LONG` | S |
| Recipe | Detail | Xem | GET | `/api/v1/admin/recipes/{id}` | — | `RecipeDetailResponse` | ADMIN | 404 (kể cả đã xóa mềm) | S |
| Recipe | Create | Tạo nháp | POST | `/api/v1/admin/recipes` | `CreateRecipeRequest` | 201 `RecipeDetailResponse` | ADMIN | 400 (`INVALID_TEXT_INPUT`, `DUPLICATE_RECIPE_INGREDIENT`, `INVALID_COOKING_STEPS`, `INGREDIENT_INACTIVE`, `UNSUPPORTED_INGREDIENT_UNIT`, `INVALID_STEP_IMAGE_REFERENCE`, `MULTIPLE_PRIMARY_IMAGES`, `MEDIA_*`), 404, 409 `RECIPE_CODE_ALREADY_EXISTS` / `RECIPE_SLUG_ALREADY_EXISTS` | S |
| Recipe | Edit | Cập nhật toàn bộ | PUT | `/api/v1/admin/recipes/{id}` | `UpdateRecipeRequest` (có `version`) | `RecipeDetailResponse` | ADMIN | như Create + 409 `RECIPE_VERSION_CONFLICT`, 422 `RECIPE_INCOMPLETE` (PUBLISHED/PENDING_REVIEW) | S |
| Recipe | List/Detail | Xóa mềm | DELETE | `/api/v1/admin/recipes/{id}` | — | `ApiResponse<Void>` | ADMIN | 404 | S |
| Recipe | List | Khôi phục | PATCH | `/api/v1/admin/recipes/{id}/restore` | — | `RecipeDetailResponse` (DRAFT) | ADMIN | 404, 422, 409 `RECIPE_SLUG_ALREADY_EXISTS`, `RECIPE_CODE_ALREADY_EXISTS`, `CATEGORY_DELETED`, `INGREDIENT_DELETED` | S |
| Recipe | Edit | Sắp xếp bước nấu | PUT | `/{id}` | `cookingSteps[].stepNumber` (liên tục từ 1) | `RecipeDetailResponse` | ADMIN | 400 `INVALID_COOKING_STEPS`, `INVALID_STEP_IMAGE_REFERENCE`, 409 | S |
| Recipe | Edit | Sắp xếp ảnh | PUT | `/{id}` | `images[].sortOrder` (≥0) | `RecipeDetailResponse` | ADMIN | 400, 409 | S |
| Recipe | List | Lọc “chỉ đã xóa” | — | — | — | — | — | Chỉ có `includeDeleted=true` (trộn cả hai) | N |
| Recipe | Detail | Xem recipe đã xóa mềm | GET | `/{id}` | — | — | — | 404 | N |
| Recipe | List | Bulk action | — | — | — | — | — | — | N |
| Recipe | Edit | Đổi `recipeCode` | — | — | `UpdateRecipeRequest` không có field | — | — | — | N |

### Query của List

| Param | Kiểu | Ghi chú |
|---|---|---|
| `q` | string | title, summary, recipeCode, slug, tên nguyên liệu; từ ≥3 ký tự có thêm độ tương đồng tiêu đề (pg_trgm) |
| `status` | `DRAFT, PENDING_REVIEW, PUBLISHED, REJECTED, ARCHIVED` | |
| `sourceType` | `MANUAL, IMPORT, USER_SUBMISSION` | |
| `category` | UUID, slug hoặc code | |
| `difficulty` | `EASY, MEDIUM, HARD` | |
| `maxCookTime`, `maxCalories` | int ≥0 | |
| `tag` | slug hoặc tên | |
| `authorId` | UUID | UI chỉ đặt qua “Công thức cùng tác giả” |
| `includeDeleted` | boolean | mặc định `false` |
| `page`, `size` | ≥0; 1..100 (mặc định 20) | |
| `sort` | `publishedAt, archivedAt, createdAt, updatedAt, title, cookTimeMinutes, prepTimeMinutes, servings, difficulty, status, sourceType, recipeCode, id` | mặc định `createdAt,desc` + `id,asc` |

### DTO

- `RecipeSummaryResponse`: `id`, `recipeCode`, `title`, `slug`, `summary`, `category`, `author`, `difficulty`, `prepTimeMinutes`, `cookTimeMinutes`, `totalTimeMinutes`, `servings`, `status`, `sourceType`, **`coverImageUrl`**, `calories`, `tags`, `publishedAt`, `archivedAt`, `createdAt`, `updatedAt`, `version`, **`deleted`** (không có `submittedAt`).
- `RecipeDetailResponse`: `id`, `recipeCode`, `title`, `slug`, `summary`, `description`, `category`, `author`, `difficulty`, `prepTimeMinutes`, `cookTimeMinutes`, `totalTimeMinutes`, `servings`, `status`, `sourceType`, `reviewedBy`, `reviewedAt`, `rejectionReason`, `publishedAt`, `archivedAt`, `createdAt`, `updatedAt`, `version`, `ingredients`, `cookingSteps`, `images`, `nutrition`, `tags` (không có `coverImageUrl`, `calories`, `deleted`, `submittedAt`).
- `CreateRecipeRequest`: `recipeCode?` (≤64), `title*` (≤200), `slug?` (≤220), `summary` (≤500), `description` (≤20000), `categoryId*`, `difficulty*`, `prepTimeMinutes*` / `cookTimeMinutes*` (≥0), `servings*` (≥1), `ingredients` (≤100), `cookingSteps` (≤100), `images` (≤50), `nutrition`, `tags` (≤20, mỗi tag ≤60).
- `UpdateRecipeRequest`: như trên, **bỏ** `recipeCode`, **thêm** `version*` (`@NotNull @Min(0)`). Trả `409 RECIPE_VERSION_CONFLICT` khi lệch (`IMPLEMENTED AND VERIFIED`). Khi sửa công thức `PUBLISHED` hoặc `PENDING_REVIEW`, bắt buộc ≥1 nguyên liệu và ≥1 bước (`422 RECIPE_INCOMPLETE`), trạng thái giữ nguyên và có hiệu lực công khai ngay nếu đang `PUBLISHED`.
- `RecipeIngredientRequest`: `ingredientId?`, `ingredientName` (bắt buộc nếu không có `ingredientId`), `groupName`, `quantity` (≥0.001), `unit`, `preparationNote`, `optional`, `sortOrder`.
- `CookingStepRequest`: `stepNumber*` (≥1, không trùng, **liên tục từ 1 không có khoảng trống** -> `400 INVALID_COOKING_STEPS`), `title`, `instruction*`, `durationSeconds`, `tip`. Không có field `id` trên request; Backend xóa và tạo lại toàn bộ `CookingStep` (UUID mới) trong `executeUpdateOnLockedRecipe`, ánh xạ ảnh `STEP` theo `stepNumber`.
- `RecipeImageRequest`: `imageType*` (`COVER`, `GALLERY`, `STEP`), `stepNumber` (bắt buộc hợp lệ với `STEP`, bắt buộc `null` với `COVER`/`GALLERY` -> `400 INVALID_STEP_IMAGE_REFERENCE`), `cloudinaryPublicId*`, `imageUrl*`, `altText`, `primary` (tối đa 1 ảnh `primary=true` toàn công thức -> `400 MULTIPLE_PRIMARY_IMAGES`), `sortOrder` (≥0, `null` lấy index).
  - **Hành vi & khoảng trống Backend đã xác minh khi audit:** Backend hiện **không** cấm đặt `primary=true` cho `GALLERY`/`STEP`, **không** tự chọn `primary` khi chưa ảnh nào được đánh dấu, và **không** ràng buộc duy nhất `sortOrder`. Khi đọc `coverImageUrl`, `RecipeMapper.resolveCoverImageUrl` chọn theo thứ tự: (1) ảnh `primary == true` (`sortOrder ASC`, `cloudinaryPublicId ASC`), (2) ảnh `imageType == COVER`, (3) ảnh bất kỳ có `sortOrder` nhỏ nhất. Vì vậy `WP04-E1B1` phải giữ `clientKey` ổn định khi reorder, đánh số lại `sortOrder = 0..n-1`, ánh xạ lại `STEP.stepNumber`, khóa tối đa 1 `primary` và hiển thị rõ ảnh nào làm Cover/Thumbnail.
- `RecipeNutritionRequest`: `calories`, `proteinG`, `carbsG`, `fatG`, `fiberG`, `sugarG`, `sodiumMg`, `servingUnit`. `nutrition = null` khi `PUT` sẽ **xóa** dữ liệu dinh dưỡng cũ.

## 2. Recipe Moderation

| Module | Screen | Action | Method | Endpoint | Request DTO | Response DTO | Permission | Error cases | Mức |
|---|---|---|---|---|---|---|---|---|---|
| Moderation | Queue | Danh sách chờ duyệt | GET | `/api/v1/admin/recipes?status=PENDING_REVIEW&sort=createdAt,asc` | — | `RecipeSummaryResponse[]` | ADMIN | như List | P — không có `submittedAt`; UI dùng nhãn `Ngày tạo` (`createdAt`) |
| Moderation | Review | Xuất bản (từ DRAFT, PENDING_REVIEW) | PATCH | `/{id}/publish` | Hiện tại: không body, không `If-Match` | `RecipeDetailResponse` | ADMIN | 404, 422 `INVALID_RECIPE_STATE_TRANSITION`, `RECIPE_INCOMPLETE` | P — hiện last-write-wins; **PROPOSED (`WP04-E1A`): `If-Match` (`428`/`412`)** |
| Moderation | Review | Từ chối (từ PENDING_REVIEW) | PATCH | `/{id}/reject` | Hiện tại: `RejectRecipeRequest{rejectionReason*}` ≤2000, không HTML | `RecipeDetailResponse` | ADMIN | 400, 404, 422 `INVALID_RECIPE_STATE_TRANSITION` | P — hiện last-write-wins; **PROPOSED (`WP04-E1A`): `If-Match` (`428`/`412`)** |
| Moderation | Detail | Lưu trữ (từ PUBLISHED) | PATCH | `/{id}/archive` | — | `RecipeDetailResponse` | ADMIN | 404, 422 | S |
| Moderation | Detail | Bỏ lưu trữ → DRAFT | PATCH | `/{id}/unarchive` | — | `RecipeDetailResponse` | ADMIN | 404, 422 | S |
| Moderation | History | Đọc log | GET | `/{id}/moderation-logs?page&size` | — | `ModerationLogResponse[]` (id, recipeId, actor, action, fromStatus, toStatus, reason, createdAt) | ADMIN | 404 | S — mới nhất trước, bất biến |
| Moderation | History | Lọc log / log toàn hệ thống / sửa / xóa | — | — | — | — | — | — | N |
| Moderation | — | Gửi duyệt thay tác giả | — | chỉ có `POST /api/v1/recipes/{id}/submit-review` (chủ sở hữu) | — | — | chủ sở hữu | 422 | N (Admin) |
| Moderation | — | Xuất bản trực tiếp từ REJECTED / ARCHIVED | — | — | — | — | — | 422 | N |

`ModerationAction`: CREATE, SUBMIT_REVIEW, EDIT, PUBLISH, REJECT, ARCHIVE, UNARCHIVE, RESTORE, SOFT_DELETE, IMPORT_CREATE, IMPORT_UPDATE.

## 3. Admin User Management

| Module | Screen | Action | Method | Endpoint | Request DTO | Response DTO | Permission | Error cases | Mức |
|---|---|---|---|---|---|---|---|---|---|
| User | List | Tìm, lọc | GET | `/api/v1/admin/users` | `q, status, role, emailVerified, page, size, sort` | `UserResponse[]` + `PageMeta` | ADMIN | 400 | S |
| User | Detail | Xem | GET | `/api/v1/admin/users/{id}` | — | `UserResponse` | ADMIN | 404 | S |
| User | Detail | Đổi status | PATCH | `/{id}/status` | `UpdateAdminUserStatusRequest{status*: ACTIVE \| LOCKED \| DISABLED}` | `UserResponse` | ADMIN | 400, 404 `USER_NOT_FOUND`, 422 `SELF_ADMIN_ACTION_NOT_ALLOWED`, 409 `LAST_ACTIVE_ADMIN_REQUIRED` | S — chưa kiểm concurrency (`WP04-E2A`) |
| User | Detail | Thay toàn bộ role | PUT | `/{id}/roles` | `UpdateAdminUserRolesRequest{roles*: [USER, ADMIN]}` ≥1 | `UserResponse` | ADMIN | 400 `ROLES_REQUIRED`/`ROLES_INVALID`/`VALIDATION_ERROR`, 404, 422 `SELF_ADMIN_ACTION_NOT_ALLOWED`, 409 `LAST_ACTIVE_ADMIN_REQUIRED` | S — chưa kiểm concurrency (`WP04-E2A`) |
| User | Detail | Phát hiện sửa đồng thời | — | — | Hiện không có `admin_version` | — | — | last write wins trên cùng tài khoản | N — **PROPOSED (`WP04-E2A`): `admin_version` + `409 USER_VERSION_CONFLICT`** |
| User | — | Xóa user, tạo user, sửa profile, đặt lại mật khẩu, thu hồi phiên riêng lẻ | — | — | — | — | — | — | N |

`q` khớp email, username, fullName (case-insensitive). Sort: `createdAt, updatedAt, email, username, fullName, status, emailVerified, lastLoginAt, id`. User đã xóa mềm (`deleted_at IS NOT NULL`) không xuất hiện.

`UserResponse`: `id`, `email`, `username`, `fullName`, `avatarUrl`, `bio`, `status`, `emailVerified`, `emailVerifiedAt`, `lastLoginAt`, `roles`, `createdAt`, `updatedAt`. Tuyệt đối không chứa `passwordHash`, `authVersion`, `refreshToken`, `tokenHash`.

### Quy tắc bảo mật (Verified trong `UserServiceImpl` & `AdminUserServiceImpl`)

| # | Câu hỏi | Kết quả từ source |
|---|---|---|
| 1 | Tự khóa / tự vô hiệu hóa | Bị chặn ở Backend (`422 SELF_ADMIN_ACTION_NOT_ALLOWED`); UI disable kèm giải thích |
| 2 | Tự gỡ vai trò `ADMIN` | Bị chặn ở Backend (`422 SELF_ADMIN_ACTION_NOT_ALLOWED`); UI khóa checkbox `ADMIN` kèm giải thích |
| 3–4 | Admin hoạt động cuối cùng | Không thể khóa/vô hiệu hóa hoặc hạ quyền (`409 LAST_ACTIVE_ADMIN_REQUIRED`). Không có API xóa user |
| 5 | `auth_version` (nội bộ, không lộ ra API) | Tăng (`authVersion++`) khi status thực sự đổi hoặc tập role thực sự đổi |
| 6 | Refresh token | `AdminUserServiceImpl` gọi `revokeAllUserTokens` khi đổi role (`REASON_ADMIN_ROLE_CHANGE`) hoặc status mới ≠ `ACTIVE` (`REASON_ADMIN_STATUS_CHANGE`). Kích hoạt lại (`ACTIVE`) không thu hồi |
| 7 | Ai bị ảnh hưởng | User đích — kể cả chính Admin nếu tự thêm/bớt role `USER` (vẫn giữ `ADMIN`, làm Access Token cũ bị `401` và mất phiên hiện tại) |
| 8 | Chống race condition | `AdminProtectionLockExecutor` (`pg_advisory_xact_lock`) + khóa dòng `findByIdAndDeletedAtIsNullForUpdate` |

## 4. Contract đề xuất (`PROPOSED BACKEND CHANGE` — CHƯA TỒN TẠI trong Backend)

> **Lưu ý quan trọng:** Các hợp đồng dưới đây là thiết kế đã thống nhất tại `WP04-E0-R1`/`R2` cho **`WP04-E1A`** và **`WP04-E2A`**. Trong Backend hiện tại (`main` + working tree), `If-Match`, HTTP `412`/`428`, `ETag`, `users.admin_version` và `409 USER_VERSION_CONFLICT` **chưa được triển khai** (`CorsConfig` hiện cũng chưa mở `If-Match` trong `allowedHeaders` và `ETag` trong `exposedHeaders`, `GlobalExceptionHandler` chưa có handler `412`/`428`).

### 4.1. Recipe Moderation Conditional Requests (`WP04-E1A` — Proposed)

| Method | Endpoint | Header / Request | Response | Trạng thái lỗi đề xuất & bất biến |
|---|---|---|---|---|
| PATCH | `/api/v1/admin/recipes/{id}/publish` | Header `If-Match*` (đúng `ETag` opaque nhận từ HTTP response header của `GET` chi tiết, mở qua CORS `Access-Control-Expose-Headers: ETag` và `allowedHeaders: If-Match` tại `WP04-E1A`; **client không tự tạo `ETag` từ trường `version`**). Body: rỗng (`—`) | `RecipeDetailResponse` + HTTP `ETag` header mới | Thiếu `If-Match` hoặc chưa đọc được `ETag` -> **`428 PRECONDITION_REQUIRED`** (không tự retry, buộc refetch `GET`); `If-Match` cũ/lệch -> **`412 PRECONDITION_FAILED`** (zero DB write, zero `moderation_logs`, giữ lý do từ chối nếu reject). Khớp precondition nhưng sai state/thiếu nội dung -> `422`. |
| PATCH | `/api/v1/admin/recipes/{id}/reject` | Header `If-Match*` (từ `ETag` của `GET` header) + Body `RejectRecipeRequest{rejectionReason*}` | `RecipeDetailResponse` + HTTP `ETag` header mới | Như trên (`428` thiếu header/ETag, `412` lệch ETag -> không đổi status, không ghi `moderation_logs`). Sai state -> `422`. |

*(Ghi chú prototype: Prototype HTML (`index.html`, `assets/fixtures.js`, `assets/app.js`) và 10 ảnh `screenshots/r2/01..10` đã đồng bộ R2.2: `_etag` mô phỏng chuỗi opaque server `ETag` header (không tự dựng từ `version`), `If-Match`, `428 PRECONDITION_REQUIRED`, `412 PRECONDITION_FAILED`, Editor `409` tách biệt kèm sao chép JSON, banner `PROPOSED FUTURE BACKEND CONTRACT — NOT CURRENTLY IMPLEMENTED`. Các ảnh R1 bị thay thế đã được chuyển ra kho lưu trữ ngoài repository.)*

### 4.2. User Governance Optimistic Concurrency (`WP04-E2A` — Proposed)

| Method | Endpoint | Database & Request đề xuất | Response | Lỗi mới & bất biến |
|---|---|---|---|---|
| PATCH | `/api/v1/admin/users/{id}/status` | Flyway migration thêm cột `users.admin_version BIGINT NOT NULL DEFAULT 0`. Request nhận `{status*, expectedVersion*}` (hoặc `adminVersion` ánh xạ `admin_version`, chốt tên DTO field tại `WP04-E2A`) | User DTO kèm `adminVersion` mới | **`409 USER_VERSION_CONFLICT`** nếu lệch `admin_version` (không đổi status, không tăng `auth_version`, không thu hồi refresh token). **Tuyệt đối không** dùng `updatedAt` và **không** dùng JPA `@Version` chung với `lastLoginAt` khi user đăng nhập. |
| PUT | `/api/v1/admin/users/{id}/roles` | Như trên (`{roles*, expectedVersion*}`) | User DTO kèm `adminVersion` mới | **`409 USER_VERSION_CONFLICT`** nếu lệch `admin_version` (không đổi role, không tăng `auth_version`, không thu hồi refresh token). |

Ràng buộc chi tiết: xem `D1`, `D2`, `D3`, `D4` trong [DESIGN_SPECIFICATION.md](DESIGN_SPECIFICATION.md).

## 5. Lộ trình triển khai & Dependency Matrix (Chính thức sau `WP04-E0-R1`)

| WP | Tên | Phạm vi chính | Prerequisite | Status |
|---|---|---|---|---|
| `WP04-E0` | Recipe & User Admin Design Spec + Prototype | Spec + API Matrix + Prototype + Gemini Review | WP04-D2 accepted | `DESIGN_REVIEW` |
| `WP04-E1A` | Moderation Concurrency Precondition (`If-Match` / `412` / `428`) | Conditional Request cho `publish` & `reject` + atomic moderation check/log + tests | WP04-E0 approved | `NOT_STARTED` |
| `WP04-E1B1` | Recipe Management UI | `/admin/recipes`, detail, create/edit, cooking steps & images reorder, archive/unarchive/delete/restore | WP04-E0 approved *(không phụ thuộc WP04-E1A)* | `NOT_STARTED` |
| `WP04-E1B2` | Recipe Moderation UI | `/admin/recipes/review`, review detail, history, `publish` / `reject` với `If-Match` (`412`/`428`) + reload-and-re-review | WP04-E0 approved **và WP04-E1A accepted** | `NOT_STARTED` |
| `WP04-E2A` | User Admin Optimistic Concurrency (`admin_version`) | Migration thêm `admin_version` cho `users` + `409 USER_VERSION_CONFLICT` + tests | WP04-E0 approved *(đề xuất tách riêng khỏi E1A)* | `NOT_STARTED` |
| `WP04-E2B` | User Management UI | `/admin/users`, `/admin/users/[id]`, filter, self-protection UI, status/roles concurrency conflict UX | WP04-E0 approved **và WP04-E2A accepted** | `NOT_STARTED` |
