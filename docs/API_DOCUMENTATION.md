# API DOCUMENTATION – COOKLY

> **Phạm vi & Trạng thái hiện tại (Batch 04 – Backend & Admin Studio `COMPLETED`):** Tài liệu này quy định thiết kế REST API dùng chung cho Website (Next.js) và Mobile App (Expo). Toàn bộ API nền tảng Auth (`WP04`), Catalog (`WP05`), Recipe Core (`WP06`), Media Lifecycle (`WP07`), Admin Dashboard/Governance/User Concurrency (`WP04-B/E1A/E2A`) và Admin Bulk ZIP/Excel Recipe Import (`WP04-C/C-R1` — 6 endpoints) đã triển khai và kiểm chứng trên PostgreSQL `18.7` (`V1`–`V11`); các module Engagement/Community/Planner/Notifications/Content-Reports thuộc **Batch 05+**.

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
   - Postman Collection chính thức **15 thư mục / 94 requests** (`Auth`, `Catalog`, `Recipes` + `If-Match`/`version`, `Media`, `14 – Admin Governance`, `15 – Admin Bulk ZIP/Excel Recipe Import` — đã kiểm chứng contract tự động qua `PostmanCollectionContractUnitTest`, chưa chạy Newman / Postman Runner thực tế): [docs/postman/README.md](postman/README.md).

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
*(Các `errorCode` chuẩn bổ sung tại `GlobalExceptionHandler` & Spring Security / Auth / Media handlers: `BAD_REQUEST`, `INVALID_REQUEST_BODY`, `VALIDATION_ERROR`, `WEAK_PASSWORD`, `PASSWORD_CONFIRMATION_MISMATCH`, `INVALID_CURRENT_PASSWORD`, `PASSWORD_SAME_AS_OLD`, `LOCAL_PASSWORD_NOT_SET`, `UNAUTHORIZED`, `INVALID_ACCESS_TOKEN`, `INVALID_CREDENTIALS`, `INVALID_OR_EXPIRED_TOKEN`, `INVALID_GOOGLE_TOKEN`, `ACCOUNT_UNAVAILABLE`, `REFRESH_TOKEN_INVALID`, `REFRESH_TOKEN_EXPIRED`, `REFRESH_TOKEN_REUSED`, `REFRESH_CONCURRENT_CONFLICT`, `EMAIL_ALREADY_EXISTS`, `USERNAME_ALREADY_EXISTS`, `ACCOUNT_LINK_REQUIRES_VERIFICATION`, `GOOGLE_ACCOUNT_MISMATCH`, `ACCOUNT_LOCKED`, `ACCOUNT_DISABLED`, `ORIGIN_NOT_ALLOWED`, `CSRF_TOKEN_INVALID`, `FORBIDDEN`, `RESOURCE_NOT_FOUND`, `MEDIA_ASSET_NOT_FOUND`, `DUPLICATE_RESOURCE`, `DATA_INTEGRITY_VIOLATION`, `METHOD_NOT_ALLOWED`, `UNSUPPORTED_MEDIA_TYPE`, `RATE_LIMIT_EXCEEDED`, `RATE_LIMITER_UNAVAILABLE`, `GOOGLE_OAUTH_NOT_CONFIGURED`, `GOOGLE_AUTH_UNAVAILABLE`, `INVALID_MEDIA_SCOPE`, `MEDIA_SCOPE_FORBIDDEN`, `MEDIA_SCOPE_MISMATCH`, `MEDIA_ASSET_FORBIDDEN`, `MEDIA_ASSET_ALREADY_ATTACHED`, `MEDIA_ASSET_NOT_STAGED`, `MEDIA_ASSET_EXPIRED`, `MEDIA_ASSET_NOT_ATTACHED`, `MEDIA_ASSET_INVALID_URL`, `MEDIA_FILE_REQUIRED`, `MEDIA_EMPTY_FILE`, `MEDIA_FILE_TOO_LARGE`, `MEDIA_INVALID_FILENAME`, `MEDIA_UNSUPPORTED_FORMAT`, `MEDIA_MIME_MISMATCH`, `MEDIA_CORRUPT_IMAGE`, `MEDIA_IMAGE_DIMENSIONS_EXCEEDED`, `MEDIA_MULTIPLE_FILES_NOT_ALLOWED`, `MEDIA_INVALID_MULTIPART`, `MEDIA_STORAGE_DISABLED`, `MEDIA_STORAGE_TIMEOUT`, `MEDIA_STORAGE_UNAVAILABLE`, `INTERNAL_SERVER_ERROR`).*

> **Quy chuẩn User DTO (WP03):** Các payload trả về thông tin người dùng (`UserResponse` cho chủ tài khoản/quản trị và `UserSummaryResponse` cho hiển thị công khai) tuyệt đối không chứa `passwordHash` hay `deletedAt`. `UserSummaryResponse` ẩn thêm `email` và `status` nội bộ.

### 2.3. HTTP Status Codes chuẩn
- `200 OK`: Đọc/cập nhật thành công.
- `201 Created`: Tạo tài nguyên mới thành công.
- `204 No Content`: Xóa hoặc thao tác không cần payload trả về.
- `400 Bad Request`: Dữ liệu đầu vào hoặc file ZIP/Excel sai định dạng/ràng buộc.
- `401 Unauthorized`: Thiếu JWT, JWT hết hạn hoặc không hợp lệ.
- `403 Forbidden`: Đã đăng nhập nhưng không đủ vai trò (`ADMIN` / chủ sở hữu tài nguyên).
- `404 Not Found`: Không tìm thấy tài nguyên (hoặc công thức chưa `PUBLISHED` đối với `GUEST`).
- `409 Conflict`: Trùng dữ liệu duy nhất (`email`, `username`, `recipe_code` khi tạo mới...) hoặc xung đột trạng thái tài nguyên media (`MEDIA_ASSET_ALREADY_ATTACHED`, `MEDIA_ASSET_NOT_STAGED`, `MEDIA_ASSET_EXPIRED`, `MEDIA_ASSET_NOT_ATTACHED`, `MEDIA_ASSET_INVALID_URL`).
- `413 Payload Too Large`: Tệp ảnh hoặc multipart request vượt giới hạn (`MEDIA_FILE_TOO_LARGE`: app limit `5 MB`, multipart `6 MB` file / `8 MB` request).
- `415 Unsupported Media Type`: Sai `Content-Type` khi gửi tới endpoint `multipart/form-data` (`UNSUPPORTED_MEDIA_TYPE`).
- `422 Unprocessable Entity`: Vi phạm chuyển đổi trạng thái nghiệp vụ (ví dụ publish công thức thiếu bước nấu/ảnh).
- `429 Too Many Requests`: Vượt ngưỡng Distributed Rate Limiting (`RATE_LIMIT_EXCEEDED`) trên các endpoint xác thực; luôn kèm header `Retry-After` (số nguyên giây >= 1), `Cache-Control: no-store`, CORS `Access-Control-Expose-Headers: Retry-After` và thông điệp thống nhất không lộ email/IP/trạng thái tài khoản.
- `503 Service Unavailable`: Dịch vụ phụ thuộc hoặc bộ giới hạn Fail-Closed tạm gián đoạn (`RATE_LIMITER_UNAVAILABLE`, `GOOGLE_AUTH_UNAVAILABLE`).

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
> **Quy ước thống kê endpoint (`/api/v1/auth/*`):** Gồm **12 Authentication business endpoints** (`11` `POST` + `GET /api/v1/auth/me`) và **`GET /api/v1/auth/csrf`** là **CSRF bootstrap endpoint riêng**.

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

### Module 3: Categories & Master Ingredients (`/api/v1/categories`, `/api/v1/ingredients`) *(Public GET `WP05-B` COMPLETED)*
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/categories` | `GUEST` | Danh sách phân trang Category đang hoạt động (`isActive = true`, `deletedAt IS NULL`), query `page` (`>=0`, mặc định `0`), `size` (`1..100`, mặc định `20`), `sort` (allowlist `sortOrder`, `name`, `code`, `slug`; mặc định `sortOrder,asc` rồi `name,asc`), trả `CategorySummaryResponse[]` + `meta` (`PageMeta`), không lộ `deletedAt`/`imagePublicId` |
| `GET` | `/api/v1/categories/{slug}` | `GUEST` | Chi tiết Category theo `slug` (không phân biệt hoa/thường); trả `404 RESOURCE_NOT_FOUND` nếu không tồn tại, đang `inactive` hoặc đã xóa mềm; trả `400 VALIDATION_ERROR` nếu slug rỗng/quá 120 ký tự |
| `GET` | `/api/v1/ingredients` | `GUEST` | Tìm kiếm / autocomplete Ingredient đang hoạt động (`isActive = true`, `deletedAt IS NULL`), query `q` (`2..100` ký tự khi khác rỗng; bỏ dấu `đ`/`Đ`, thoát `%`/`_`/`\`, khớp chính xác/prefix ưu tiên trước rồi tới PostgreSQL `pg_trgm` `similarity >= 0.2` cho từ khóa `>= 3` ký tự; tắt fuzzy cho từ 2 ký tự như `gà`, `bò`, `cá`, `ớt`), `ingredientGroup` (tùy chọn, ví dụ `MEAT_SEAFOOD`, `VEGETABLE`, `SPICE`, `HERB`, `GRAIN`, `DAIRY`, `OIL_SAUCE`, `EGG_TOFU`, `NUT_SEED`, `BEVERAGE`, `OTHER`), `page` (`>=0`), `size` (`1..50`, mặc định `10`), `sort` (`name`, `code`, `ingredientGroup` khi không truyền `q`); trả `IngredientSummaryResponse[]` + `meta` (`PageMeta`), không lộ `deletedAt`/`imagePublicId`/`normalizedName` |

### Module 4: Recipes, Steps, Images, Nutrition & Search (`/api/v1/recipes`) *(Core REST `WP06` đã nghiệm thu; tích hợp claim/release Cloudinary Media `WP07-D`)*
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/recipes` | `GUEST` | Danh sách công thức `PUBLISHED` hỗ trợ filter (`category`, `difficulty`, `maxCookTime`, `maxCalories`, `tag`, `q` kèm `pg_trgm`) & sort allowlist (`publishedAt`, `createdAt`, `updatedAt`, `title`, `cookTimeMinutes`, `prepTimeMinutes`, `servings`, `difficulty`, `id`) |
| `GET` | `/api/v1/recipes/{slugOrId}` | `GUEST` | Chi tiết công thức `PUBLISHED` (slug hoặc UUID, ẩn metadata kiểm duyệt và dữ liệu chưa xuất bản; chủ sở hữu đã xác thực truy vấn bằng UUID có thể xem chi tiết `DRAFT`/`REJECTED`/`PENDING_REVIEW` của chính mình; non-owner truy vấn private UUID bị `403`, trường hợp khác `404`; *cờ `isFavorited` thuộc Batch 05*) |
| `POST` | `/api/v1/recipes/search/smart-ingredients` | `GUEST` | **Smart Ingredient Search:** Public stateless `POST` nhận danh sách `ingredientIds`/`ingredientNames` + `includeOptionalIngredients`, xếp hạng `PUBLISHED` theo độ khớp; bảo vệ bằng IP rate limit (`RECIPE_SMART_SEARCH_IP`) |
| `GET` | `/api/v1/recipes/{id}/cooking-mode` | `GUEST` | Payload tinh gọn cho **Cooking Mode & Timer** (`PUBLISHED` only: các bước `1..N`, `durationSeconds`, `tip`, `coverImageUrl`, ảnh `STEP` theo từng bước) |
| `POST` | `/api/v1/recipes` | `USER/ADMIN` | Tạo công thức nháp (`DRAFT`, `USER_SUBMISSION`), `authorId` lấy tuyệt đối từ `CooklyUserPrincipal`; bảo vệ bằng Rate Limit `USER` + `IP` |
| `PUT` | `/api/v1/recipes/{id}` | `USER (owner)` | Cập nhật công thức nháp hoặc bị từ chối (`DRAFT`/`REJECTED`) của bản thân; yêu cầu trường `version` khớp lạc quan (`409 RECIPE_VERSION_CONFLICT` khi cũ, `403` nếu không phải tác giả, `422` nếu trạng thái khác; Admin cập nhật qua `/api/v1/admin/recipes/{id}`) |
| `POST` | `/api/v1/recipes/{id}/submit-review` | `USER (owner)` | Gửi công thức từ `DRAFT`/`REJECTED` sang `PENDING_REVIEW` (`422` nếu thiếu nguyên liệu/bước nấu) |
| `DELETE` | `/api/v1/recipes/{id}` | `USER (owner)` | Xóa mềm công thức thuộc sở hữu của người dùng hiện tại (`deletedAt = now`, giải phóng `slug`) |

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

### Module 9: Admin Dashboard, Management & Moderation (`/api/v1/admin`) *(Đã triển khai Batch 02 + Batch 04 `WP04-B/E1A/E2A`; riêng `/moderation/reports` thuộc Batch 05)*
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/admin/dashboard/summary` | `ADMIN` | Tổng hợp số liệu nền tảng (`recipes` gồm `archived`/`softDeleted`/`bySource`, `users` gồm `activeAdmins`, `catalog`, `media`, và `pendingReviewQueue` theo query `queueLimit` `1..20`, mặc định `5`) |
| `GET` | `/api/v1/admin/users` | `ADMIN` | Danh sách phân trang người dùng chưa xóa mềm (`q`, `status`, `role`, `emailVerified`, sort allowlist) kèm `roles` & `adminVersion` |
| `GET` | `/api/v1/admin/users/{id}` | `ADMIN` | Chi tiết metadata người dùng, danh sách `roles` và bộ đếm `adminVersion` (`404` nếu không tồn tại/đã xóa) |
| `PATCH` | `/api/v1/admin/users/{id}/status` | `ADMIN` | Chuyển trạng thái tài khoản (`ACTIVE`/`LOCKED`/`DISABLED`) với `expectedAdminVersion` (`409 USER_VERSION_CONFLICT` khi cũ, `422 SELF_ADMIN_ACTION_NOT_ALLOWED` tự khóa/vô hiệu hóa chính mình, `409 LAST_ACTIVE_ADMIN_REQUIRED` chặn khóa Admin hoạt động cuối cùng; tăng `adminVersion` & `authVersion` và thu hồi Refresh Tokens khi khóa/vô hiệu hóa) |
| `PUT` | `/api/v1/admin/users/{id}/roles` | `ADMIN` | Thay thế bộ vai trò (`USER`, `ADMIN`) với `expectedAdminVersion` (`409 USER_VERSION_CONFLICT` khi cũ, `422 SELF_ADMIN_ACTION_NOT_ALLOWED` tự gỡ quyền `ADMIN`, `409 LAST_ACTIVE_ADMIN_REQUIRED` chặn hạ quyền Admin hoạt động cuối cùng; tăng `adminVersion` & `authVersion` và thu hồi Refresh Tokens khi thay đổi thực sự) |
| `GET` | `/api/v1/admin/categories` | `ADMIN` | Danh sách phân trang Category quản trị (bao gồm `inactive`, loại soft-delete), lọc `q` (`<= 100` chars) & `active`, sort allowlist (`sortOrder`, `name`, `code`, `slug`, `active`, `createdAt`, `updatedAt`) |
| `GET` | `/api/v1/admin/categories/{id}` | `ADMIN` | Chi tiết Category theo UUID (`404` nếu không tồn tại hoặc đã xóa mềm) |
| `POST` | `/api/v1/admin/categories` | `ADMIN` | Tạo Category mới (`201 Created` + `Location`); tự sinh `slug` từ `name` nếu trống, trả `409` nếu trùng `code`/`name`/`slug` |
| `PUT` | `/api/v1/admin/categories/{id}` | `ADMIN` | Cập nhật Category theo UUID (`404` nếu không tồn tại, `409` nếu trùng `code`/`name`/`slug`) |
| `PATCH` | `/api/v1/admin/categories/{id}/status` | `ADMIN` | Bật/tắt trạng thái hiển thị `active` (`UpdateCategoryStatusRequest`) |
| `DELETE` | `/api/v1/admin/categories/{id}` | `ADMIN` | Xóa mềm Category (`deletedAt = now`, `active = false`), giải phóng `code`/`name`/`slug` tái sử dụng (bảo vệ `CATEGORY_IN_USE`) |
| `GET` | `/api/v1/admin/ingredients` | `ADMIN` | Danh sách & tìm kiếm từ điển nguyên liệu quản trị (bao gồm `inactive`), lọc `q` (`2..100` chars), `ingredientGroup`, `active`, sort allowlist (`name`, `code`, `ingredientGroup`, `active`, `createdAt`, `updatedAt`) |
| `GET` | `/api/v1/admin/ingredients/{id}` | `ADMIN` | Chi tiết nguyên liệu theo UUID (`404` nếu không tồn tại hoặc đã xóa mềm) |
| `POST` | `/api/v1/admin/ingredients` | `ADMIN` | Tạo nguyên liệu chuẩn (`201 Created` + `Location`); server tự sinh `normalizedName`, giữ `defaultUnit` trong `allowedUnits` JSONB, trả `409` nếu trùng `code`/`normalizedName` |
| `PUT` | `/api/v1/admin/ingredients/{id}` | `ADMIN` | Cập nhật nguyên liệu theo UUID (`404`/`409`) |
| `PATCH` | `/api/v1/admin/ingredients/{id}/status` | `ADMIN` | Bật/tắt trạng thái hoạt động `active` (`UpdateIngredientStatusRequest`) |
| `DELETE` | `/api/v1/admin/ingredients/{id}` | `ADMIN` | Xóa mềm nguyên liệu (`deletedAt = now`, `active = false`), giải phóng `code`/`normalizedName` (bảo vệ `INGREDIENT_IN_USE`) |
| `GET` | `/api/v1/admin/recipes` | `ADMIN` | Danh sách phân trang toàn bộ công thức (`DRAFT`, `PENDING_REVIEW`, `PUBLISHED`, `REJECTED`, `ARCHIVED`), tùy chọn `includeDeleted=true` (mặc định `false`), lọc `status`, `authorId`, `sourceType`, `category`, `difficulty`, `maxCookTime`, `maxCalories`, `tag`, `q` & sort allowlist gồm `archivedAt` |
| `GET` | `/api/v1/admin/recipes/{id}` | `ADMIN` | Chi tiết công thức quản trị gồm metadata kiểm duyệt (`reviewedBy`, `reviewedAt`, `rejectionReason`, `archivedAt`, `version`) và header **strong `ETag`** (`"rcp-<32hex>"`) |
| `POST` | `/api/v1/admin/recipes` | `ADMIN` | Tạo mới công thức biên tập (`MANUAL`, khởi tạo `DRAFT`), ghi `CREATE` moderation log và trả kèm strong `ETag` |
| `PUT` | `/api/v1/admin/recipes/{id}` | `ADMIN` | Cập nhật công thức bất kỳ chưa xóa mềm (bảo toàn tham chiếu cũ, chặn gán mới inactive; bắt buộc `version` trả `409 RECIPE_VERSION_CONFLICT` khi cũ), ghi `EDIT` log & trả `ETag` mới |
| `PATCH` | `/api/v1/admin/recipes/{id}/publish` | `ADMIN` | Phê duyệt & xuất bản (`DRAFT`/`PENDING_REVIEW` → `PUBLISHED`), **bắt buộc header strong `If-Match`** (`428 PRECONDITION_REQUIRED` nếu thiếu, `400 INVALID_IF_MATCH` nếu sai cú pháp/weak/`*`/nhiều header, `412 PRECONDITION_FAILED` nếu lệch ETag), ghi `PUBLISH` log |
| `PATCH` | `/api/v1/admin/recipes/{id}/reject` | `ADMIN` | Từ chối công thức `PENDING_REVIEW` kèm `rejectionReason`, **bắt buộc header strong `If-Match`** (`428`/`400`/`412`), ghi `REJECT` log |
| `PATCH` | `/api/v1/admin/recipes/{id}/archive` | `ADMIN` | Lưu trữ công thức `PUBLISHED` → `ARCHIVED`, set `archivedAt`, gỡ hiển thị công khai và ghi `ARCHIVE` log |
| `PATCH` | `/api/v1/admin/recipes/{id}/unarchive` | `ADMIN` | Đưa công thức `ARCHIVED` → `DRAFT` (không bao giờ tự publish lại), xóa `archivedAt` và ghi `UNARCHIVE` log |
| `PATCH` | `/api/v1/admin/recipes/{id}/restore` | `ADMIN` | Khôi phục công thức đã xóa mềm về `DRAFT` sau khi xác minh tính duy nhất `slug`/`recipeCode` và toàn vẹn Category/Ingredient (`409` nếu xung đột hoặc catalog đã bị xóa), ghi `RESTORE` log |
| `GET` | `/api/v1/admin/recipes/{id}/moderation-logs` | `ADMIN` | Lịch sử kiểm duyệt append-only bất biến (`V7`–`V8`) của công thức (bao gồm recipe đã xóa mềm), phân trang mới nhất trước |
| `DELETE` | `/api/v1/admin/recipes/{id}` | `ADMIN` | Xóa mềm công thức (`deletedAt = now`), giải phóng `slug` tái sử dụng và ghi `SOFT_DELETE` log |
| `GET` / `PATCH` | `/api/v1/admin/moderation/reports`, `/api/v1/admin/moderation/reports/{id}` | `ADMIN` | *(Dự kiến Batch 05)* Xem và xử lý báo cáo vi phạm (`Content Moderation`), ẩn bình luận/review/bài cộng đồng |

### Module 10: Admin Bulk ZIP/Excel Recipe Import (`/api/v1/admin/imports`) *(WP04-C / WP04-C-R1 COMPLETED)*
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `GET` | `/api/v1/admin/imports/template` | `ADMIN` | Tải tệp mẫu Excel chuẩn 4 sheet (`cookly_recipes_template.xlsx`: `Recipes`, `Ingredients`, `CookingSteps`, `RecipeImages`) kèm dữ liệu mẫu literal không công thức/macro (`Cache-Control: no-store`) |
| `POST` | `/api/v1/admin/imports/preview` | `ADMIN` | Upload 1 gói `cookly_recipes_import.zip` (`multipart/form-data`, field `file`), kiểm tra ZIP bomb/traversal/XXE/POI inflate ratio, parse 4 sheet, đối chiếu `recipe_code` (`CREATE` vs `UPDATE`), kiểm tra ảnh raster cục bộ không upload Cloudinary và tạo batch `PREVIEWED` hoặc `PREVIEW_FAILED` (bảo vệ bằng Distributed Rate Limit `IMPORT_PREVIEW_IP`/`USER`) |
| `POST` | `/api/v1/admin/imports/{batchId}/confirm` | `ADMIN` | Thực thi idempotent phiên `PREVIEWED` hợp lệ với fencing lease (`confirmAttemptId`), upload ảnh ngoài DB transaction qua `MediaService` (trả `503 MEDIA_STORAGE_DISABLED` nếu có ảnh khi `APP_MEDIA_ENABLED=false`), commit atomically ở `DRAFT`/`PENDING_REVIEW` kèm `IMPORT_CREATE`/`IMPORT_UPDATE` logs và tự dọn staged media nếu rollback (`422` nếu recipe đích đang `ARCHIVED`, `409` nếu version/deleted/batch conflict, rate limit `IMPORT_CONFIRM_IP`/`USER`) |
| `DELETE` | `/api/v1/admin/imports/{batchId}` | `ADMIN` | Hủy phiên `PREVIEWED`/`PREVIEW_FAILED` chưa confirm và xóa gói ZIP staging (`409` nếu đã `COMPLETED`/`CONFIRMING`) |
| `GET` | `/api/v1/admin/imports` | `ADMIN` | Lịch sử các đợt Import (`status` filter tùy chọn, `page`, `size`, `sort` mặc định `createdAt,desc`) |
| `GET` | `/api/v1/admin/imports/{batchId}` | `ADMIN` | Chi tiết đợt Import gồm trạng thái batch, `globalErrors`, từng item (`CREATE`/`UPDATE`/`ERROR` vs `VALID`/`INVALID`/`APPLIED`/`FAILED`) và `result` nếu đã Confirm |

### Module 11: Media Upload, Domain Binding & Cleanup Lifecycle (`/api/v1/media`) *(WP07-C/D COMPLETED)*
| Method | Endpoint | Quyền | Mô tả |
| :--- | :--- | :---: | :--- |
| `POST` | `/api/v1/media/images` | `USER` (`RECIPE_IMAGE`) / `ADMIN` (cả 3 scope) | Upload 1 ảnh (`multipart/form-data` parts `file` + `scope` [`RECIPE_IMAGE`, `CATEGORY_IMAGE`, `INGREDIENT_IMAGE`], tối đa 5 MB, JPEG/PNG/static WebP, 4096x4096, 16,777,216 px); tự động gỡ EXIF/GPS/IPTC/XMP ở backend + `fl_force_strip` Cloudinary, reserve `UPLOAD_PENDING` trước khi upload ngoài DB transaction → `STAGED` (24h), tự động cleanup/giữ recovery nếu `public_id` mismatch (`503 MEDIA_STORAGE_INVALID_RESPONSE`); rate limit `USER` + `IP` (`429` + `Retry-After`); trả `201 Created` + `Location` + `Cache-Control: no-store`. Khi gắn vào Recipe/Category/Ingredient dưới `APP_MEDIA_STRICT_ASSET_VERIFICATION=true`, ảnh `STAGED` được claim `STAGED → ATTACHED` và ghi đè URL bằng `MediaAsset.secureUrl` |
| `DELETE` | `/api/v1/media/images/staged/{assetId}` | `USER` (owner) / `ADMIN` | Hủy một asset đang `STAGED` (`DELETE_PENDING` commit trước khi gọi provider destroy ngoài DB transaction → `DELETED` khi `ok`/`not found`, giữ `DELETE_PENDING` khi lỗi upstream `503`); từ chối `ATTACHED` bằng `409`; idempotent khi đã `DELETED`. Ngoài ra, khi gỡ ảnh khỏi Recipe/Category/Ingredient mà không còn tham chiếu cross-module, hệ thống tự động chuyển `ATTACHED → DELETE_PENDING`, kích hoạt xóa nhanh `AFTER_COMMIT` và đảm bảo thu hồi định kỳ qua `MediaCleanupScheduler` |
