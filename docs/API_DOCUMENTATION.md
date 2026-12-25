# API DOCUMENTATION – COOKLY

> **Phạm vi & Trạng thái hiện tại (Batch 02 – WP04-E2.1 `COMPLETED`):** Tài liệu này quy định thiết kế REST API dùng chung cho Website (Next.js) và Mobile App (Expo). Backend đã triển khai OpenAPI `bearerAuth` (`/swagger-ui.html`, `/v3/api-docs`), `GET /api/v1/health`, `GET /api/v1/auth/csrf`, cụm Core Authentication API (`POST /register`, `/login`, `/refresh`, `/logout`, `/logout-all`, `GET /me`), Email Verification (`POST /email/verify`, `/email/resend`), Password Management (`POST /password/forgot`, `/password/reset`, `/password/change` kèm `V4` `auth_version` vô hiệu hóa Access Token cũ), Google OAuth (`POST /oauth/google`), **First Admin Bootstrap (`WP04-E1` — `COMPLETED`)**, và **Trusted Proxy & Client IP Resolution (`WP04-E2.1` — `COMPLETED`)** cho `ClientRequestMetadata`. Chính sách **Brute-Force Guard & `429 Retry-After` (`WP04-E2.2`, `WP04-E2.3`, `WP04-E2.4`)** và Business Controllers (`WP05+`) giữ nguyên `NOT_STARTED` để triển khai ở các bước tiếp theo.

---

## 1. Nguyên tắc thiết kế REST API

1. **Single Unified API:** Mọi endpoint được phục vụ từ một Backend Spring Boot duy nhất dưới tiền tố `/api/v1`. Không tách API riêng theo nền tảng Web hay Mobile.
2. **RESTful Resource Naming:**
   - Sử dụng danh từ số nhiều viết thường dạng `kebab-case` (ví dụ: `/api/v1/meal-plans`, `/api/v1/shopping-lists`).
   - Sử dụng HTTP Method đúng ngữ nghĩa: `GET` (đọc), `POST` (tạo mới hoặc action nghiệp vụ), `PUT` (thay thế toàn bộ), `PATCH` (cập nhật một phần hoặc chuyển trạng thái), `DELETE` (xóa).
3. **Data Format:**
   - Request/Response JSON sử dụng `camelCase` cho tên trường.
   - Ngày giờ chuẩn ISO-8601 UTC (`2026-12-21T16:35:00Z`); ngày thuần dùng `YYYY-MM-DD`.
   - Upload ảnh đơn lẻ và gói `cookly_recipes_import.zip` sử dụng `multipart/form-data`.
4. **Pagination, Sorting & Filtering:**
   - Query params chuẩn: `?page=0&size=20&sort=publishedAt,desc`.
   - Kết quả phân trang luôn trả kèm metadata (`page`, `size`, `totalElements`, `totalPages`, `hasNext`).
5. **Tài liệu tương tác & Kiểm thử:**
   - Swagger UI / OpenAPI 3 (`/swagger-ui.html`, `/v3/api-docs`) dùng scheme `bearerAuth` (`type: http`, `scheme: bearer`, `bearerFormat: JWT`) gắn có chọn lọc theo từng operation cần Bearer JWT (tuyệt đối không gắn toàn cục cho public endpoints) phục vụ dev & kiểm thử Bearer endpoints.
   - Postman Collection đồng bộ theo từng Batch.

---

## 2. Quy chuẩn Response & Error Handling

### 2.1. Success Response Envelope
```json
{
  "success": true,
  "timestamp": "2026-12-21T16:35:00Z",
  "message": "Operation succeeded",
  "data": {},
  "meta": {
    "page": 0,
    "size": 20,
    "totalElements": 0,
    "totalPages": 0
  }
}
```
*(Trường `meta` chỉ xuất hiện ở các endpoint có phân trang; trường `data` được lược bỏ ở các phản hồi không mang payload như `ApiResponse.ok(message)`).*

### 2.2. Error Response Format
```json
{
  "success": false,
  "timestamp": "2026-12-21T16:35:00Z",
  "status": 400,
  "errorCode": "VALIDATION_ERROR",
  "message": "Request validation failed",
  "path": "/api/v1/recipes",
  "fieldErrors": [
    {
      "field": "title",
      "message": "Title must not be blank"
    }
  ]
}
```
*(Các `errorCode` chuẩn bổ sung tại `GlobalExceptionHandler` & Spring Security / Auth handlers: `BAD_REQUEST`, `INVALID_REQUEST_BODY`, `VALIDATION_ERROR`, `WEAK_PASSWORD`, `PASSWORD_CONFIRMATION_MISMATCH`, `INVALID_CURRENT_PASSWORD`, `PASSWORD_SAME_AS_OLD`, `LOCAL_PASSWORD_NOT_SET`, `UNAUTHORIZED`, `INVALID_ACCESS_TOKEN`, `INVALID_CREDENTIALS`, `INVALID_OR_EXPIRED_TOKEN`, `INVALID_GOOGLE_TOKEN`, `ACCOUNT_UNAVAILABLE`, `REFRESH_TOKEN_INVALID`, `REFRESH_TOKEN_EXPIRED`, `REFRESH_TOKEN_REUSED`, `REFRESH_CONCURRENT_CONFLICT`, `EMAIL_ALREADY_EXISTS`, `USERNAME_ALREADY_EXISTS`, `ACCOUNT_LINK_REQUIRES_VERIFICATION`, `GOOGLE_ACCOUNT_MISMATCH`, `ACCOUNT_LOCKED`, `ACCOUNT_DISABLED`, `ORIGIN_NOT_ALLOWED`, `CSRF_TOKEN_INVALID`, `FORBIDDEN`, `RESOURCE_NOT_FOUND`, `DUPLICATE_RESOURCE`, `DATA_INTEGRITY_VIOLATION`, `METHOD_NOT_ALLOWED`, `GOOGLE_OAUTH_NOT_CONFIGURED`, `GOOGLE_AUTH_UNAVAILABLE`, `INTERNAL_SERVER_ERROR`).*

> **Quy chuẩn User DTO (WP03):** Các payload trả về thông tin người dùng (`UserResponse` cho chủ tài khoản/quản trị và `UserSummaryResponse` cho hiển thị công khai) tuyệt đối không chứa `passwordHash` hay `deletedAt`. `UserSummaryResponse` ẩn thêm `email` và `status` nội bộ.

### 2.3. HTTP Status Codes chuẩn
- `200 OK`: Đọc/cập nhật thành công.
- `201 Created`: Tạo tài nguyên mới thành công.
- `204 No Content`: Xóa hoặc thao tác không cần payload trả về.
- `400 Bad Request`: Dữ liệu đầu vào hoặc file ZIP/Excel sai định dạng/ràng buộc.
- `401 Unauthorized`: Thiếu JWT, JWT hết hạn hoặc không hợp lệ.
- `403 Forbidden`: Đã đăng nhập nhưng không đủ vai trò (`ADMIN` / chủ sở hữu tài nguyên).
- `404 Not Found`: Không tìm thấy tài nguyên (hoặc công thức chưa `PUBLISHED` đối với `GUEST`).
- `409 Conflict`: Trùng dữ liệu duy nhất (`email`, `username`, `recipe_code` khi tạo mới...).
- `422 Unprocessable Entity`: Vi phạm chuyển đổi trạng thái nghiệp vụ (ví dụ publish công thức thiếu bước nấu/ảnh).

---

## 3. Chiến lược Xác thực & Phân quyền

- Header chuẩn cho mọi request cần xác thực Bearer JWT (`bearerAuth` trong OpenAPI):
  `Authorization: Bearer <accessToken>`
- **Phạm vi Swagger UI `Authorize` vs Web Cookie + CSRF:** Nút `Authorize` (`bearerAuth`) trên Swagger UI chỉ đính kèm header `Authorization: Bearer <token>` để kiểm thử các endpoint yêu cầu Access Token (như `/api/v1/auth/me`, `/api/v1/admin/**`, và các API tài nguyên cần xác thực). Swagger `bearerAuth` **không** đại diện hoặc thay thế được luồng **Web `HttpOnly` Cookie + Signed Double-Submit CSRF (`__Host-cookly_sid`, `__Host-cookly_csrf_token`, `X-CSRF-TOKEN`) + `Origin`/`Referer` Validation**; các endpoint công khai và Web cookie-only không bị gắn yêu cầu `bearerAuth`.
- Ma trận vai trò:
  - `GUEST`: Truy cập các endpoint public (`GET` danh mục, công thức `PUBLISHED`, đánh giá/bình luận công khai, bài cộng đồng công khai, smart search, auth endpoints).
  - `USER`: Toàn bộ quyền `GUEST` + quản lý profile, favorites, reviews, comments, community posts, meal plans, shopping lists, notifications, push device registration, báo cáo vi phạm.
  - `ADMIN`: Toàn bộ quyền quản trị dưới `/api/v1/admin/**` (quản lý user, category, ingredient master, recipe CRUD & publish, moderation, ZIP/Excel import).

---

## 4. Danh mục các API Modules đề xuất

### Module 1: Authentication (`/api/v1/auth`)

> Chi tiết luồng token, CSRF Double-Submit Cookie (Web) và JSON Body / SecureStore (Mobile) xem tại [AUTHENTICATION_ARCHITECTURE.md](AUTHENTICATION_ARCHITECTURE.md).

| Method | Endpoint | Quyền | Refresh Transport | Mô tả |
| :--- | :--- | :---: | :---: | :--- |
| `GET` | `/api/v1/auth/csrf` | `GUEST` | Web: `__Host-` HttpOnly Cookies | Cấp Signed CSRF token (HMAC-SHA256, 256-bit nonce) trong JSON (`CsrfTokenResponse`), set cookie `__Host-cookly_csrf_token` & `__Host-cookly_sid` (`PRE_AUTH` hoặc bảo toàn `AUTH_SESSION`) với `HttpOnly=true`, `Cache-Control: no-store` |
| `POST` | `/api/v1/auth/register` | `GUEST` | Web: HttpOnly Cookie / Mobile: Body | Đăng ký tài khoản `USER` mới (`email`, `username?`, `password`, `fullName`); gửi email xác minh nếu SMTP bật, không tự đánh dấu đã xác minh |
| `POST` | `/api/v1/auth/login` | `GUEST` | Web: HttpOnly Cookie / Mobile: Body | Đăng nhập bằng `email` + `password`; trả `accessToken`, `user`, `csrfToken` (Web cookie) hoặc `refreshToken` (Mobile body) |
| `POST` | `/api/v1/auth/refresh` | `GUEST` (Refresh Token) | Web: Cookie + `X-CSRF-TOKEN` / Mobile: Body | Xoay vòng Refresh Token (`token_family_id`), phát hiện reuse và cấp Access Token mới |
| `POST` | `/api/v1/auth/logout` | `USER/ADMIN` | Web: Cookie + `X-CSRF-TOKEN` / Mobile: Body | Thu hồi Refresh Token của thiết bị hiện tại và xóa cookie (trên Web); yêu cầu đã xác thực Access Token |
| `POST` | `/api/v1/auth/logout-all` | `USER/ADMIN` | Web: Cookie + `X-CSRF-TOKEN` (khi mang cookie) / Bearer | Thu hồi toàn bộ Refresh Token còn hiệu lực trên mọi thiết bị của người dùng hiện tại |
| `GET` | `/api/v1/auth/me` | `USER/ADMIN` | Bearer Access Token | Lấy hồ sơ & danh sách vai trò của tài khoản đang đăng nhập |
| `POST` | `/api/v1/auth/email/verify` | `GUEST` | N/A | Xác minh email thông qua token một lần gửi qua email (`emailVerified = true`) |
| `POST` | `/api/v1/auth/email/resend` | `GUEST` | N/A | Gửi lại email xác minh (giữ thông báo `200 OK` trung tính kể cả khi trong cooldown `60s` để chống user enumeration) |
| `POST` | `/api/v1/auth/password/forgot` | `GUEST` | N/A | Yêu cầu gửi email đặt lại mật khẩu (trả `200 OK` trung tính chống user enumeration; token `PASSWORD_RESET` TTL `900s`, cooldown `60s`) |
| `POST` | `/api/v1/auth/password/reset` | `GUEST` | N/A | Đặt lại mật khẩu mới bằng token `PASSWORD_RESET` một lần (`PESSIMISTIC_WRITE`), tăng `auth_version` (vô hiệu hóa Access Token cũ) và thu hồi toàn bộ Refresh Token (`PASSWORD_RESET`) |
| `POST` | `/api/v1/auth/password/change` | `USER/ADMIN` | Bearer JWT *(+ Web CSRF nếu mang cookie)* | Đổi mật khẩu khi đang đăng nhập (`currentPassword`, `newPassword`, `confirmPassword`), tăng `auth_version`, thu hồi toàn bộ Refresh Token (`PASSWORD_CHANGED`) và xóa Web cookies (`Max-Age=0`) |
| `POST` | `/api/v1/auth/oauth/google` | `GUEST` | Web: HttpOnly Cookie (`PRE_AUTH`->`AUTH_SESSION` CSRF) / Mobile: Body | Xác thực Google ID Token (`RS256`, `iss`, `aud` từ `GOOGLE_CLIENT_IDS`, `exp`/`iat`, `sub`, `email_verified=true`) ở Backend, liên kết an toàn qua `user_auth_identities` (chặn Pre-Account Hijacking `409 ACCOUNT_LINK_REQUIRES_VERIFICATION`), phục hồi concurrency và cấp phát token Cookly |

#### Khác biệt truyền/nhận Refresh Token giữa Web và Mobile
- **Web (`X-Client-Platform: WEB`, mặc định cho trình duyệt):**
  - Trước khi gửi request có sử dụng hoặc phát hành Auth Cookie (`/login`, `/register`, `/refresh`, `/logout`, `/oauth/google`, và các request mang `cookly_refresh_token` như cookie-based `/logout-all`), Web gọi `GET /api/v1/auth/csrf` (`withCredentials: true`) để nhận Signed CSRF token trong JSON và bộ cookie `HttpOnly` Host-only (`__Host-cookly_csrf_token` + `__Host-cookly_sid` với `Path=/` trên Production HTTPS, hoặc `cookly_csrf_token` + `cookly_sid` với `Path=/api/v1/auth` ở Local HTTP `dev`).
  - Các endpoint pre-auth (`/login`, `/register`, `/oauth/google`) xác minh ngữ cảnh **`PRE_AUTH`** (`pre_...`), còn các luồng phiên (`/refresh`, `/logout`, request mang `cookly_refresh_token`) xác minh ngữ cảnh **`AUTH_SESSION`** (`auth_<token_family_id>`) — giữ nguyên hiệu lực CSRF xuyên suốt Refresh Token Rotation trong cùng một family.
  - `login`, `register` set cookie `HttpOnly` (`cookly_refresh_token`, `Path=/api/v1/auth`) kèm session binding cookie (`auth_<token_family_id>`), nâng cấp cookie CSRF sang ngữ cảnh `AUTH_SESSION` và trả `data.csrfToken` (cùng `data.refreshToken = null`) trong JSON body. Khi `/refresh`, backend rotate `cookly_refresh_token`, làm mới cookie `auth_<token_family_id>`, đồng thời giữ nguyên cookie CSRF `AUTH_SESSION` đang hợp lệ (`data.csrfToken = null`); mọi request mang Web `cookly_refresh_token` cookie nhưng khai báo `X-Client-Platform: IOS|ANDROID` sẽ bị từ chối `400 BAD_REQUEST` để chống rò rỉ refresh token sang JSON body.
  - Khi gọi các luồng cookie Web, trình duyệt gửi kèm cookie + header `X-CSRF-TOKEN` và `Origin` (hoặc `Referer`) hợp lệ thuộc `CORS_ALLOWED_ORIGINS` (từ chối sibling subdomain, duplicate cookie và token sai chữ ký/sai session).
- **Mobile (`X-Client-Platform: IOS | ANDROID`):**
  - `login`, `register`, `refresh`, `oauth/google` trả `refreshToken` trực tiếp trong JSON response body để Mobile lưu vào `Expo SecureStore`, không dùng cookie.
  - Khi gọi `/refresh` hoặc `/logout`, Mobile gửi `{ "refreshToken": "..." }` trong JSON request body.

### Module 2: User & Profile (`/api/v1/profile`)
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/profile` | `USER/ADMIN` | Xem hồ sơ cá nhân |
| `PATCH` | `/api/v1/profile` | `USER/ADMIN` | Cập nhật tên hiển thị, bio |
| `POST` | `/api/v1/profile/avatar` | `USER/ADMIN` | Upload ảnh đại diện lên Cloudinary |

### Module 3: Categories & Master Ingredients (`/api/v1/categories`, `/api/v1/ingredients`)
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/categories` | `GUEST` | Lấy danh sách danh mục món ăn đang hoạt động |
| `GET` | `/api/v1/categories/{slug}` | `GUEST` | Chi tiết danh mục theo slug |
| `GET` | `/api/v1/ingredients` | `GUEST` | Tìm kiếm/gợi ý nguyên liệu chuẩn hóa (autocomplete cho Smart Search & Shopping List) |

### Module 4: Recipes, Steps, Images, Nutrition & Search (`/api/v1/recipes`)
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/recipes` | `GUEST` | Danh sách công thức `PUBLISHED` hỗ trợ filter (`category`, `difficulty`, `maxCookTime`, `maxCalories`, `tag`, `q`) & sort |
| `GET` | `/api/v1/recipes/{slugOrId}` | `GUEST` | Chi tiết đầy đủ công thức (nguyên liệu, các bước nấu, hình ảnh, dinh dưỡng, trạng thái đã favorite nếu có user) |
| `POST` | `/api/v1/recipes/search/smart-ingredients` | `GUEST` | **Smart Ingredient Search:** Nhận danh sách `ingredientIds` hoặc tên nguyên liệu, trả công thức xếp hạng theo độ khớp |
| `GET` | `/api/v1/recipes/{id}/cooking-mode` | `GUEST` | Payload tinh gọn cho **Cooking Mode & Timer** (các bước, thời lượng giây, ảnh step) |
| `POST` | `/api/v1/recipes` | `USER/ADMIN` | Người dùng đề xuất/tạo công thức (mặc định `DRAFT` hoặc `PENDING_REVIEW`, không tự publish) |
| `PUT` | `/api/v1/recipes/{id}` | `USER (owner)/ADMIN` | Cập nhật công thức nháp/chờ duyệt của bản thân hoặc Admin chỉnh sửa |
| `POST` | `/api/v1/recipes/{id}/submit-review` | `USER (owner)` | Gửi công thức từ `DRAFT` sang `PENDING_REVIEW` |

### Module 5: Favorites, Reviews & Comments
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/favorites` | `USER/ADMIN` | Danh sách công thức yêu thích của người dùng |
| `POST` | `/api/v1/favorites/{recipeId}` | `USER/ADMIN` | Thêm vào yêu thích |
| `DELETE` | `/api/v1/favorites/{recipeId}` | `USER/ADMIN` | Bỏ yêu thích |
| `GET` | `/api/v1/recipes/{recipeId}/reviews` | `GUEST` | Danh sách đánh giá sao công khai + phân bổ sao |
| `POST` | `/api/v1/recipes/{recipeId}/reviews` | `USER/ADMIN` | Tạo hoặc cập nhật đánh giá sao (`1..5`) |
| `DELETE` | `/api/v1/recipes/{recipeId}/reviews/me` | `USER/ADMIN` | Xóa đánh giá của chính mình |
| `GET` | `/api/v1/recipes/{recipeId}/comments` | `GUEST` | Danh sách bình luận công khai (kèm replies) |
| `POST` | `/api/v1/recipes/{recipeId}/comments` | `USER/ADMIN` | Gửi bình luận hoặc trả lời bình luận |
| `DELETE` | `/api/v1/comments/{commentId}` | `USER (owner)/ADMIN` | Xóa bình luận của mình (hoặc Admin gỡ) |

### Module 6: Community & Reporting (`/api/v1/community`, `/api/v1/reports`)
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/community/posts` | `GUEST` | Bảng tin cộng đồng (`PUBLISHED`) |
| `POST` | `/api/v1/community/posts` | `USER/ADMIN` | Đăng bài chia sẻ thành phẩm nấu nướng (kèm upload ảnh Cloudinary) |
| `POST` | `/api/v1/community/posts/{postId}/like` | `USER/ADMIN` | Thả tim / bỏ thích bài viết |
| `GET` / `POST` | `/api/v1/community/posts/{postId}/comments` | `GUEST` / `USER` | Xem và bình luận trên bài cộng đồng |
| `POST` | `/api/v1/reports` | `USER/ADMIN` | Gửi báo cáo nội dung vi phạm (`RECIPE`, `REVIEW`, `COMMENT`, `COMMUNITY_POST`) |

### Module 7: Meal Planner & Shopping List
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/meal-plans` | `USER/ADMIN` | Lấy thực đơn theo khoảng ngày (`fromDate`, `toDate`) |
| `POST` | `/api/v1/meal-plans` | `USER/ADMIN` | Thêm món vào bữa ăn (`planDate`, `mealType`, `recipeId`, `servings`) |
| `PATCH` | `/api/v1/meal-plans/{id}` | `USER/ADMIN` | Điều chỉnh khẩu phần, buổi hoặc ghi chú |
| `DELETE` | `/api/v1/meal-plans/{id}` | `USER/ADMIN` | Xóa món khỏi thực đơn |
| `GET` | `/api/v1/shopping-lists` | `USER/ADMIN` | Danh sách các Shopping List của người dùng |
| `POST` | `/api/v1/shopping-lists` | `USER/ADMIN` | Tạo Shopping List mới (thủ công) |
| `POST` | `/api/v1/shopping-lists/generate-from-meal-plan` | `USER/ADMIN` | Tự động tổng hợp & gộp nguyên liệu từ Meal Planner trong khoảng ngày |
| `POST` | `/api/v1/shopping-lists/{listId}/items` | `USER/ADMIN` | Thêm nguyên liệu thủ công vào Shopping List |
| `PATCH` | `/api/v1/shopping-lists/{listId}/items/{itemId}` | `USER/ADMIN` | Đánh dấu `isChecked` khi đi chợ hoặc sửa số lượng |
| `DELETE` | `/api/v1/shopping-lists/{listId}/items/{itemId}` | `USER/ADMIN` | Xóa một mục khỏi danh sách |

### Module 8: Notifications & Mobile Push Devices
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/notifications` | `USER/ADMIN` | Lấy danh sách thông báo & số lượng chưa đọc |
| `PATCH` | `/api/v1/notifications/{id}/read` | `USER/ADMIN` | Đánh dấu đã đọc một thông báo |
| `PATCH` | `/api/v1/notifications/read-all` | `USER/ADMIN` | Đánh dấu đã đọc toàn bộ |
| `POST` | `/api/v1/devices/push-token` | `USER/ADMIN` | Đăng ký hoặc làm mới Expo Push Token cho Mobile App |
| `DELETE` | `/api/v1/devices/push-token` | `USER/ADMIN` | Hủy đăng ký push token khi đăng xuất trên thiết bị |

### Module 9: Admin Dashboard, Management & Moderation (`/api/v1/admin`)
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/admin/dashboard/summary` | `ADMIN` | Số liệu tổng quan (tổng công thức theo trạng thái, người dùng, lượt import, báo cáo mở) |
| `GET` / `PATCH` | `/api/v1/admin/users`, `/api/v1/admin/users/{id}/status` | `ADMIN` | Quản trị danh sách tài khoản, khóa/mở khóa/đổi vai trò |
| `POST` / `PUT` / `DELETE` | `/api/v1/admin/categories/...` | `ADMIN` | CRUD danh mục món ăn |
| `POST` / `PUT` / `DELETE` | `/api/v1/admin/ingredients/...` | `ADMIN` | CRUD từ điển nguyên liệu chuẩn |
| `GET` | `/api/v1/admin/recipes` | `ADMIN` | Xem toàn bộ công thức ở mọi trạng thái (`DRAFT`, `PENDING_REVIEW`, `PUBLISHED`, `REJECTED`, `ARCHIVED`) |
| `PATCH` | `/api/v1/admin/recipes/{id}/publish` | `ADMIN` | Phê duyệt và xuất bản công thức công khai |
| `PATCH` | `/api/v1/admin/recipes/{id}/reject` | `ADMIN` | Từ chối công thức kèm lý do (`rejectionReason`) |
| `PATCH` | `/api/v1/admin/recipes/{id}/archive` | `ADMIN` | Lưu trữ / gỡ xuất bản công thức |
| `GET` / `PATCH` | `/api/v1/admin/moderation/reports`, `/api/v1/admin/moderation/reports/{id}` | `ADMIN` | Xem và xử lý báo cáo vi phạm (`Content Moderation`), ẩn bình luận/review/bài cộng đồng |

### Module 10: Admin Bulk ZIP/Excel Recipe Import (`/api/v1/admin/imports`)
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/admin/imports/template` | `ADMIN` | Tải file template chuẩn `cookly_recipes.xlsx` hoặc gói mẫu tham khảo |
| `POST` | `/api/v1/admin/imports/preview` | `ADMIN` | Upload `cookly_recipes_import.zip` (`multipart/form-data`), parse 4 sheet, kiểm tra ảnh & phát hiện trùng `recipe_code`, trả về kết quả Preview |
| `POST` | `/api/v1/admin/imports/{batchId}/confirm` | `ADMIN` | Xác nhận thực thi Import: upload ảnh lên Cloudinary, lưu PostgreSQL ở `DRAFT` hoặc `PENDING_REVIEW` (tuyệt đối không tự Publish) |
| `DELETE` | `/api/v1/admin/imports/{batchId}` | `ADMIN` | Hủy bỏ một phiên Preview chưa xác nhận và dọn dẹp tệp tạm |
| `GET` | `/api/v1/admin/imports` | `ADMIN` | Lịch sử các lần Import công thức |
| `GET` | `/api/v1/admin/imports/{batchId}` | `ADMIN` | Chi tiết từng dòng `recipe_code` và lỗi/kết quả trong một đợt Import |
