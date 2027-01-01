# Cookly Backend Postman Collection & Verification Guide

Bộ Postman chính thức của Cookly REST API dùng chung cho **Website (Next.js)**, **Mobile App (React Native + Expo)** và **Admin Dashboard**.

> **Lưu ý kiểm thử thực tế:** Collection và Environment dưới đây đã được kiểm chứng tự động qua `PostmanCollectionContractUnitTest` và tương ứng 1:1 với toàn bộ Spring Boot REST Controllers & Integration Tests (`WP04-F`, `WP05-B/C`, `WP06-E/F`, `WP07-C/D`, `Batch 04`, `Batch 05`). Trong môi trường Windows hiện tại chưa cài đặt `newman` CLI (`newman: not installed`), nên Collection chưa được thực thi qua Newman CLI runner; hãy import trực tiếp vào Postman Desktop hoặc cài Newman khi chạy trên máy/CI.

---

## 1. Tài nguyên cung cấp

| File | Mục đích |
| :--- | :--- |
| [Cookly_Auth_API.postman_collection.json](Cookly_Auth_API.postman_collection.json) | Collection Postman v2.1 gồm **20 thư mục (`146` requests)** bao phủ Authentication, Catalog (Categories & Ingredients + Aliases), Recipe Core (`If-Match` ETag + `version` + Lifecycle), Media Upload/Staged Cleanup (`COMMUNITY_POST_IMAGE`), Admin Dashboard & User Governance (`adminVersion`), Admin Bulk ZIP/Excel Recipe Import (`6` endpoints), Meal Planner & Shopping Lists (`16`), Notifications (`17`), Profile & Favorites (`18`), Reviews, 2-Level Comments & Community Showcase (`19`), và Content Reports & Admin Moderation Reports + Review Restore (`If-Match` ETag, `20`). |
| [Cookly_Local_Dev.postman_environment.json](Cookly_Local_Dev.postman_environment.json) | Environment mẫu cho local development (`baseUrl = http://localhost:8080`), **không chứa mật khẩu hoặc secret thật**. |

---

## 2. Biến Environment & Bảo mật (Non-Secret)

Toàn bộ token, mật khẩu và ID tạm đều được để **rỗng** trong file JSON committed vào Git:

| Nhóm biến | Vai trò |
| :--- | :--- |
| `baseUrl`, `webOrigin` | Endpoint Backend local (`http://localhost:8080`) và Origin hợp lệ của Next.js (`http://localhost:3000`). |
| `webUserEmail`, `mobileUserEmail`, `userPassword`, `newPassword` | Tài khoản test người dùng thường (nhập khi chạy local hoặc điền qua Registration). |
| `adminEmail`, `adminPassword` | Thông tin tài khoản First Admin bootstrap (từ `APP_BOOTSTRAP_ADMIN_*`). Không seed hay hardcode trong repository. |
| `webCsrfToken`, `webAccessToken`, `mobileAccessToken`, `mobileRefreshToken`, `userAccessToken`, `adminAccessToken` | Tự động điền bởi các test script sau `Login (Web/Mobile)` và `Admin Bootstrap Login`. |
| `categoryId`, `ingredientId`, `recipeId`, `recipeSlug`, `recipeEtag`, `recipeVersion` | Tự động lưu, cập nhật theo `ETag`/`version` và dọn dẹp theo thứ tự E2E trong các thư mục `09`–`14`. |
| `targetUserId`, `adminVersion` | Tự động trích xuất và dọn dẹp trong luồng Admin User Governance & `409 USER_VERSION_CONFLICT` (thư mục `14`). |
| `batchId` | Tự động trích xuất từ `POST /api/v1/admin/imports/preview` và sử dụng cho detail/confirm/cancel (thư mục `15`). |
| `mediaAssetId`, `mediaPublicId`, `mediaImageUrl`, `adminMedia*` | Tự động trích xuất từ `POST /api/v1/media/images` và dọn sạch khi gọi `DELETE /api/v1/media/images/staged/{assetId}` trong thư mục `13`. |
| `verificationToken`, `passwordResetToken`, `googleIdToken` | Token một lần / Google ID token (lấy từ MailHog hoặc Google Sign-In SDK khi test thực tế). |
| `mealPlanId`, `mealPlanEntryId`, `shoppingListId`, `shoppingListItemId` | ID runtime được tạo và trích xuất trong thư mục `16 – Meal Planner & Shopping Lists`. |
| `notificationId` | ID thông báo runtime tự động trích xuất từ `GET /api/v1/notifications` trong thư mục `17 – Notifications`. |
| `reviewId`, `reviewVersion`, `reviewEtag`, `commentId`, `commentVersion` | ID, optimistic `version` và strong `ETag` của Review/Comment cho thư mục `19` & `20` (Admin Review Restore). |
| `communityPostId`, `communityPostVersion`, `communityCommentId`, `communityCommentVersion` | ID & optimistic `version` bài viết cộng đồng và bình luận 2 cấp trong thư mục `19`. |
| `reportId`, `reportEtag` | ID & strong `ETag` (`"rpt-<32hex>"`) của báo cáo vi phạm cho luồng Admin `If-Match` Moderation trong thư mục `20`. |

---

## 3. Cấu trúc 20 Thư mục trong Collection

| Thư mục | Phạm vi kiểm thử |
| :--- | :--- |
| **01 – Health & CSRF** | Health check PostgreSQL, Actuator Health và `GET /api/v1/auth/csrf` (`PRE_AUTH` HMAC-SHA256 CSRF token). |
| **02 – Registration & Email Verification** | Đăng ký Web Cookie + CSRF vs Mobile IOS JSON body, xác minh email một lần và resend anti-enumeration. |
| **03 – Login & Current User** | Đăng nhập Web/Mobile (tự lưu `webAccessToken`, `mobileAccessToken`, `userAccessToken`) và `GET /api/v1/auth/me`. |
| **04 – Refresh Token & Logout** | Refresh rotation (`AUTH_SESSION` CSRF cho Web, opaque token cho Mobile), Logout thiết bị hiện tại và `logout-all`. |
| **05 – Password Management** | Forgot password (neutral response), Reset password one-time token và Change password. |
| **06 – Google OAuth** | Google ID token exchange cho Web & Mobile dùng chung Backend (`POST /api/v1/auth/oauth/google`). |
| **07 – Rate Limiting & Security** | Từ chối `401 UNAUTHORIZED`, `403 ORIGIN_NOT_ALLOWED`, `403 CSRF_TOKEN_INVALID`, `400 WEAK_PASSWORD` và probe `429 Retry-After`. |
| **08 – Admin Access & RBAC** | `Admin Bootstrap Login` (lưu `adminAccessToken`), xác minh `ROLE_USER` bị chặn `403` ở Actuator & `/api/v1/admin/**`. |
| **09 – Catalog: Categories & Ingredients** | Toàn bộ Admin CRUD (`POST`, `GET` list/detail, `PUT`, `PATCH /status`) và Public discovery/autocomplete cho Categories & Ingredients. |
| **10 – Recipes: User Authoring & Moderation** | E2E Lifecycle: USER tạo `DRAFT` (`userAccessToken`, lưu `recipeVersion`), cập nhật kèm `version`, `submit-review` -> ADMIN kiểm duyệt (`GET` detail lưu `recipeEtag`, `reject` với `If-Match`) -> USER resubmit -> ADMIN refresh `ETag` & `publish` với `If-Match`. |
| **11 – Recipes: Public Discovery & Smart Search** | `GUEST` tìm kiếm/lọc đa tiêu chí (`q`, `category`, `difficulty`, `maxCookTime`, `maxCalories`, `tag`), chi tiết công thức theo slug (ẩn metadata kiểm duyệt), `cooking-mode`, và `POST /search/smart-ingredients`. |
| **12 – Recipes & Catalog: RBAC, Admin CRUD & Cleanup** | Chặn `ROLE_USER` gọi `/api/v1/admin/recipes` (`403`), USER soft-delete công thức, ADMIN tạo/cập nhật (kèm `version`)/soft-delete công thức biên tập, và dọn dẹp mềm Category + Ingredient. |
| **13 – Media Upload & Staged Cleanup** | Upload `multipart/form-data` (`file` + `scope`: `RECIPE_IMAGE` cho `USER`/`ADMIN`, `CATEGORY_IMAGE`/`INGREDIENT_IMAGE` cho `ADMIN`), chặn `403 MEDIA_SCOPE_FORBIDDEN`, trích xuất `mediaAssetId`/`mediaPublicId`/`mediaImageUrl`, và xóa staged asset `DELETE /api/v1/media/images/staged/{assetId}` (yêu cầu chọn file ảnh local trước khi gửi; lưu ý `APP_MEDIA_ENABLED=true` khi chạy live). |
| **14 – Admin Governance, Moderation Lifecycle & Users** | `GET /api/v1/admin/dashboard/summary`, xác minh `428 PRECONDITION_REQUIRED` & `412 PRECONDITION_FAILED`, `publish` (`If-Match`) → `archive` → `unarchive` → `soft-delete` → `restore` → `GET /moderation-logs`, và User Governance (`GET /admin/users/{id}`, `409 USER_VERSION_CONFLICT`, `PATCH /status`, `PUT /roles` với `expectedAdminVersion`). |
| **15 – Admin Bulk ZIP/Excel Recipe Import** | `GET /template` (`.xlsx`), `POST /preview` (`multipart/form-data` chọn file `.zip`), `GET /imports` (history), `GET /imports/{batchId}` (detail), `POST /imports/{batchId}/confirm` (`200 COMPLETED` hoặc fail-closed `503 MEDIA_STORAGE_DISABLED` nếu ZIP có ảnh khi `APP_MEDIA_ENABLED=false`), và `DELETE /imports/{batchId}` (cancel batch). |
| **16 – Meal Planner & Shopping Lists** | `GET /api/v1/meal-plans`, `GET /current`, `POST /meal-plans`, `GET /{planId}/entries`, `PUT /{planId}/slots`, `PATCH/DELETE entries`, `POST/GET/PATCH/DELETE /api/v1/shopping-lists` và `generate-from-meal-plan` / `regenerate`. |
| **17 – Notifications** | `GET /api/v1/notifications/unread-count` (`Cache-Control: no-store`), `GET /api/v1/notifications` (pagination + `unreadOnly`, trích xuất `notificationId`), `PATCH /api/v1/notifications/{id}/read` (owner-only idempotent mark read), và `PATCH /api/v1/notifications/read-all`. |
| **18 – Profile & Favorites** | `GET` & `PUT /api/v1/profile` (`CooklyUserPrincipal`), thêm/liệt kê/gỡ `Favorites` (`/api/v1/favorites`, `/api/v1/favorites/{recipeId}` kể cả `includeUnavailable=true`). |
| **19 – Reviews, Comments & Community Showcase** | Reviews (`GET`/`POST`, `PUT /me` với `version`, `DELETE /me`), 2-level Recipe Comments (`GET`/`POST`/`PUT`/`DELETE`), và Community Showcase Posts + 2-level Comments (`/api/v1/community/posts*`, `/community/comments/*`, không Like/Follow theo `OPD-01`). |
| **20 – Content Reports & Admin Moderation (ETag + Review Restore)** | User `POST /api/v1/reports`, Admin queue `GET /api/v1/admin/moderation/reports`, `GET /{id}` (`reportEtag`), probe `428 PRECONDITION_REQUIRED`, `PATCH` (`START_REVIEW`, `HIDE_TARGET` kèm `If-Match`), `GET /admin/moderation/reviews/{id}` (`reviewEtag`), `428` & `PATCH /{id}/restore` (`If-Match` → `VISIBLE`), và `GET /moderation-logs` (`RESTORE_REVIEW`). |

---

## 4. Hướng dẫn chạy trên Local Development

1. Khởi động PostgreSQL Docker (`cookly-postgres` tại port `5433`, database `cookly_db`) và Backend Spring Boot profile `dev`.
2. Import [Cookly_Auth_API.postman_collection.json](Cookly_Auth_API.postman_collection.json) và [Cookly_Local_Dev.postman_environment.json](Cookly_Local_Dev.postman_environment.json) vào Postman.
3. Điền giá trị local vào environment đang chọn (`webUserEmail`, `mobileUserEmail`, `userPassword`, `adminEmail`, `adminPassword`) — **không lưu secret vào file JSON gốc trong Git**.
4. Chạy theo thứ tự:
   - **Web vs Mobile Auth:** `01` -> `02` -> `03` -> `04` -> `05` -> `06` -> `07` -> `08`.
   - **Catalog & Recipes E2E:** bảo đảm `03 – Login (Mobile IOS JSON Body)` (tạo `{{userAccessToken}}`) và `08 – Admin Bootstrap Login (Mobile IOS)` (tạo `{{adminAccessToken}}`) đã chạy thành công, sau đó chạy tuần tự `09` -> `10` -> `11` -> `12` -> `14`.
   - **Media Upload & Staged Cleanup:** bật `APP_MEDIA_ENABLED=true` với Cloudinary credentials hợp lệ trong `.env` local, chọn file JPEG/PNG/static WebP cho form field `file`, rồi chạy thư mục `13`.
   - **Admin Bulk Import:** tạo file `cookly_recipes_import.zip` theo `IMPORT_TEMPLATE_GUIDE.md` (có thể tải `.xlsx` từ request đầu thư mục `15`), chọn file `.zip` ở form field `file` tại request `Preview ZIP Import Archive`, rồi chạy tuần tự `15`.
5. Hoặc dùng **Postman Collection Runner** (chọn các thư mục tương ứng) / `newman run docs/postman/Cookly_Auth_API.postman_collection.json -e docs/postman/Cookly_Local_Dev.postman_environment.json` sau khi điền biến runtime.
6. Khi cần thử nhanh qua OpenAPI UI: mở `/swagger-ui.html`, nhấn **Authorize** và dán `Bearer` JWT Access Token (áp dụng cho các endpoint dùng `Authorization: Bearer`; không thay thế hoàn toàn HttpOnly Cookie + `Origin` + `X-CSRF-TOKEN` của Web).
