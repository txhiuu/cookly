# AUTHENTICATION & AUTHORIZATION ARCHITECTURE – COOKLY

> **Phạm vi tài liệu (Batch 02 – WP04 / Step 1):** Thiết kế kiến trúc tổng thể hệ thống xác thực và phân quyền dùng chung cho **Website (Next.js)**, **Mobile App (React Native + Expo)** và **Backend (Spring Boot 4.2.1)** trước khi triển khai mã nguồn ở các bước tiếp theo của WP04.

---

## 1. Mục tiêu & Nguyên tắc kiến trúc

1. **Một hệ thống Authentication duy nhất:** Website và Mobile App sử dụng chung:
   - Cơ sở dữ liệu người dùng (`users`, `roles`, `user_roles`, `user_auth_identities`, `refresh_tokens`, `auth_verification_tokens`).
   - Chiến lược JWT Access Token + Opaque Refresh Token rotation.
   - Quy tắc RBAC (`GUEST`, `USER`, `ADMIN`) và trạng thái tài khoản (`ACTIVE`, `LOCKED`, `DISABLED`).
2. **Bảo mật theo đặc thù nền tảng nhưng đồng nhất Engine:**
   - Logic phát hành, băm, luân chuyển, thu hồi token và xác thực người dùng ở `AuthService` dùng chung 100%.
   - Chỉ khác biệt ở **tầng vận chuyển Refresh Token** và **cơ chế chống CSRF** tại ranh giới HTTP (`HttpOnly Cookie + Double-Submit CSRF` cho Web vs `JSON Body + Expo SecureStore` cho Mobile).
3. **Không giả lập bảo mật:** Không hardcode mật khẩu Admin mặc định, không giả lập đăng nhập Google thành công, không đánh dấu `email_verified = true` khi email chưa được xác minh thực tế.

---

## 2. Sơ đồ kiến trúc tổng quan

```mermaid
flowchart TB
    subgraph WebClient["Web Client (Next.js)"]
        WebMem["Access Token (In-Memory State)"]
        WebCookie["Refresh Token (HttpOnly Cookie) + CSRF Cookie"]
    end

    subgraph MobileClient["Mobile App (React Native + Expo)"]
        MobMem["Access Token (Zustand Memory)"]
        MobSecure["Refresh Token (Expo SecureStore)"]
    end

    subgraph Backend["Spring Boot 4.2.1 Security & Auth Layer"]
        Cors["CorsConfig (Explicit Origins, Credentials=true)"]
        CsrfFilter["Cookie Auth CSRF & Origin Guard (/auth/refresh, /logout, /logout-all)"]
        JwtFilter["JwtAuthenticationFilter (Bearer Validation + Active User Check)"]
        AuthCtrl["AuthController (/api/v1/auth/*)"]
        AuthSvc["AuthService (Token Rotation, Reuse Detection, Account Linking)"]
        GoogleVer["GoogleIdTokenVerifier (JWKS Verification)"]
        MailSvc["EmailService (SMTP via Env Vars)"]
    end

    PG["PostgreSQL 18 (V1 Schema)"]

    WebMem -->|"Authorization: Bearer JWT"| JwtFilter
    WebCookie -->|"Cookie + X-CSRF-TOKEN + Origin"| CsrfFilter
    MobMem -->|"Authorization: Bearer JWT"| JwtFilter
    MobSecure -->|"JSON Body refreshToken"| AuthCtrl

    Cors --> CsrfFilter --> JwtFilter --> AuthCtrl --> AuthSvc
    AuthSvc --> GoogleVer
    AuthSvc --> MailSvc
    AuthSvc --> PG
    JwtFilter -->|"Verify ACTIVE & non-deleted"| PG
```

---

## 3. Chiến lược Token (Token Lifecycle)

### 3.1. Access Token (JWT)
| Thuộc tính | Đặc tả thiết kế |
| :--- | :--- |
| **Định dạng & Thuật toán** | JWT ký đối xứng `HMAC-SHA256` (`HS256`, secret tối thiểu 256-bit / 32 bytes biểu diễn dạng **Base64** qua `JWT_SECRET` để tránh sai encoding); `JwtService` ghim chặt `HS256` cả khi ký lẫn khi verify header, từ chối `alg=none` hoặc thuật toán HMAC/bất đối xứng khác (`HS384`, `HS512`, ...). |
| **Validation lúc khởi động** | Fail-fast tại `JwtConfig` (`InitializingBean`): cấm secret rỗng, Base64 không hợp lệ, nhỏ hơn 32 bytes, entropy thấp/lặp byte, chứa dấu hiệu placeholder (`change_me`, `default`, `placeholder`...), và **cấm secret `test-only`** ở mọi profile ngoài `test` (`prod`, `dev`...). |
| **Thời hạn (TTL)** | Ngắn hạn, mặc định `15 phút` (`900` giây), cấu hình qua `JWT_ACCESS_EXPIRATION_SECONDS`. |
| **Claims chuẩn** | `iss` (`cookly-api`), `aud` (`cookly-clients`), `sub` (`users.id` dạng UUID), `jti` (UUID duy nhất cho mỗi token), `iat`, `exp`. |
| **Custom Claims tối giản** | `roles`: danh sách vai trò tham chiếu `["USER"]` hoặc `["USER", "ADMIN"]`; **`auth_version`**: bộ đếm nguyên không âm (`long >= 0`) đồng bộ với `users.auth_version` trong PostgreSQL (`V4`) để vô hiệu hóa tức thì toàn bộ Access Token cũ khi đổi/đặt lại mật khẩu. |
| **Dữ liệu bị cấm trong JWT** | Tuyệt đối không chứa `passwordHash`, dữ liệu cá nhân nhạy cảm, `bio`, hoặc secrets. |
| **Xác minh mỗi request** | `JwtAuthenticationFilter` kiểm tra chữ ký `HS256`, `iss`, `aud`, `exp`, bắt buộc claim `auth_version` hợp lệ (`long >= 0`, từ chối token thiếu/âm/sai kiểu), trích xuất `sub`, tải trạng thái `ACTIVE` & `deleted_at IS NULL` + authorities mới nhất từ PostgreSQL, và đối chiếu **`claims.authVersion() == principal.getAuthVersion()`** (nếu lệch trả `401 INVALID_ACCESS_TOKEN` và xóa `SecurityContext`). |

### 3.2. Refresh Token (Opaque + Rotation + Reuse Detection)
| Thuộc tính | Đặc tả thiết kế |
| :--- | :--- |
| **Định dạng** | Opaque random token 256-bit (`32 bytes` từ `SecureRandom`), mã hóa Base64URL. Không dùng JWT cho Refresh Token để thu nhỏ kích thước và kiểm soát thu hồi tức thì. |
| **Lưu trữ trong DB** | Tuyệt đối **không lưu token nguyên bản** trong PostgreSQL. Chỉ lưu digest `SHA-256` (chuỗi hex chữ thường 64 ký tự từ `TokenHashUtils.sha256`, so sánh constant-time bằng `MessageDigest.isEqual`) vào `refresh_tokens.token_hash`. |
| **Thời hạn (TTL)** | Dài hạn, cấu hình qua `JWT_REFRESH_EXPIRATION_SECONDS` (ví dụ `7 ngày` hoặc `30 ngày` cho Mobile, mặc định `7 ngày` = `604800` giây). |
| **Theo dõi chuỗi phiên** | Mỗi lần đăng nhập mới (`LOCAL` hoặc `GOOGLE`) tạo một `token_family_id = UUID.randomUUID()`. |
| **Rotation & Audit Chain** | Mỗi lần `/api/v1/auth/refresh` thành công: tạo token mới `RT_new` cùng `token_family_id` và `device_platform`, đánh dấu `RT_old.revoked_at = NOW()`, `RT_old.revoked_reason = 'ROTATED'`, `RT_old.replaced_by_token_id = RT_new.id`. |
| **Reuse Detection & Family Revocation** | Khi nhận một token đã có `revoked_at IS NOT NULL`: nếu nằm ngoài cơ chế xử lý đồng thời hợp lệ (hoặc `revoked_reason != 'ROTATED'`, hoặc token thay thế `RT_new` cũng đã bị dùng/thu hồi), hệ thống kết luận **lộ/tái sử dụng Refresh Token** và thu hồi toàn bộ các token còn hoạt động thuộc `token_family_id` đó (`revoked_at = NOW()`, `revoked_reason = 'REUSE_DETECTED'`), trả về `401 REFRESH_TOKEN_REUSED`. |

### 3.3. Xử lý đồng thời nhiều Refresh Requests (Concurrency Safety)
Trong thực tế, nhiều API request từ TanStack Query có thể nhận `401` cùng thời điểm (hoặc người dùng mở 2 tab trên trình duyệt):
1. **Lớp Client (Single-Flight Mutex):** Cả Axios interceptor của **Web** và **Mobile** giữ một `refreshPromise` đang chạy (lock cục bộ) để xếp hàng các request `401` và chỉ gửi đúng 1 HTTP `/auth/refresh`.
2. **Lớp Server (`PESSIMISTIC_WRITE` + Grace Window):**
   - Backend khóa dòng `refresh_tokens` bằng `SELECT ... FOR UPDATE` (`LockModeType.PESSIMISTIC_WRITE`) khi tra cứu theo `token_hash` để tuần tự hóa các request đến cùng lúc.
   - Nếu request thứ hai đến chậm hơn vài mili-giây trong **cửa sổ đồng thời ngắn** (ví dụ `<= 5 giây` kể từ `RT_old.revoked_at`, với `RT_old.revoked_reason = 'ROTATED'` và bản ghi `replaced_by_token_id` vẫn đang còn hiệu lực chưa bị thu hồi): Backend **không thu hồi `token_family_id`** (tránh làm văng phiên hợp lệ của request đầu tiên) mà trả `409 REFRESH_CONCURRENT_CONFLICT` để client/tab thứ hai đọc lại token mới (trên Web trình duyệt đã tự nhận cookie `RT_new` mới từ phản hồi của Tab 1) và thử lại an toàn.
   - Mọi trường hợp dùng lại token cũ ngoài cửa sổ `5 giây` hoặc dùng lại sau khi nhánh đã xoay tiếp đều kích hoạt **Family Revocation**.

---

## 4. Chiến lược lưu trữ & bảo mật phía Web (Next.js)

| Thành phần | Vị trí lưu & Thuộc tính | Lý do bảo mật |
| :--- | :--- | :--- |
| **Access Token** | Chỉ giữ trong **JavaScript memory** (React state/context hoặc store trong bộ nhớ). | Không lưu vào `localStorage` hay `sessionStorage` để giảm thiểu nguy cơ đánh cắp dài hạn qua XSS. Sau F5/tải lại trang, client gọi `/api/v1/auth/refresh` (dùng HttpOnly cookie) để khôi phục Access Token mới trong bộ nhớ. |
| **Refresh Token** | **HttpOnly Cookie** (`cookly_refresh_token`) | JavaScript không thể đọc được cookie `HttpOnly`. |
| **Thuộc tính Cookie** | `cookly_refresh_token`: `HttpOnly=true`, `Secure=true` mặc định trên Production HTTPS (`AUTH_COOKIE_SECURE`), `SameSite` qua `AUTH_COOKIE_SAME_SITE` (`Lax`/`Strict`/`None`), `Path=/api/v1/auth`, `Domain` qua `AUTH_REFRESH_COOKIE_DOMAIN` (rỗng = Host-only). Trên Production HTTPS, CSRF cookie (`__Host-cookly_csrf_token`) và session-binding cookie (`__Host-cookly_sid`) bắt buộc dùng prefix **`__Host-`**, `HttpOnly=true`, `Secure=true`, **Host-only** (cấm `Domain`), **`Path=/`**. Môi trường Local HTTP `dev` (`application-dev.yml`) dùng cấu hình tách biệt `cookly_csrf_token` / `cookly_sid` (`Path=/api/v1/auth`, `Secure=false`) để không làm suy giảm mặc định Production. | Thuộc tính `__Host-` ngăn chặn parent-domain / sibling-subdomain cookie injection; `HttpOnly=true` bảo vệ khỏi XSS đọc/giả mạo cookie; cấu hình `dev` tách biệt giữ tương thích HTTP local. |
| **Chống CSRF** | **Bootstrap `GET /api/v1/auth/csrf` + Signed Double-Submit Cookie (HMAC-SHA256) + Session Context Binding + Strict `Origin`/`Referer` + Duplicate Cookie Rejection** | (1) Token CSRF có cấu trúc `v1.<ctx>.<iat>.<exp>.<nonce256>.<hmacSha256>` ký bằng `CSRF_SECRET` (`>= 256-bit` Base64, tách biệt hoàn toàn với `JWT_SECRET` ở startup) và gắn với session-binding cookie `HttpOnly` (`__Host-cookly_sid`): ngữ cảnh **`PRE_AUTH`** (`pre_<256-bit>`) cho `/login`, `/register`, `/oauth/google` chống Login CSRF; ngữ cảnh **`AUTH_SESSION`** (`auth_<token_family_id>`) cho `/refresh`, `/logout`, `/logout-all` và mọi request mang `cookly_refresh_token` để token giữ nguyên hiệu lực xuyên suốt Refresh Token Rotation (`RT_1 -> RT_2`) trong cùng session family nhưng bị từ chối ở session khác hoặc ngữ cảnh khác. (2) `CookieCsrfValidationFilter` & `CsrfController` kiểm tra cả raw `Cookie` header lẫn `HttpServletRequest.getCookies()` để từ chối (`403`) cookie trùng tên và bỏ qua cookie không mang `__Host-`. (3) `OriginAllowlistValidator` so khớp chính xác `scheme + host + effectivePort` (chặn `*`, `"null"`, nhiều header `Origin`, sibling subdomain độc hại như `evil.cookly.vn`). Yêu cầu Mobile native không mang cookie được miễn CSRF; nếu mang Auth Cookie thì không được bypass kể cả khi gửi `X-Client-Platform: IOS\|ANDROID`. |
| **CORS** | `allowCredentials=true` với **Allowlist origin tường minh** (`CORS_ALLOWED_ORIGINS`), tuyệt đối **không dùng `*`**. `allowedHeaders` cho phép `Authorization`, `Content-Type`, `Accept`, `X-Requested-With`, `X-CSRF-TOKEN`, `X-Client-Platform`. | Ngăn trang web độc hại bên ngoài gọi kèm cookie người dùng. |

---

## 5. Chiến lược lưu trữ & bảo mật phía Mobile (React Native + Expo)

| Thành phần | Cơ chế | Ghi chú |
| :--- | :--- | :--- |
| **Access Token** | Giữ trong **Zustand memory store** | Gắn vào header `Authorization: Bearer <accessToken>` qua Axios interceptor. |
| **Refresh Token** | Lưu bằng **`Expo SecureStore`** | Được mã hóa ở cấp hệ điều hành (iOS Keychain / Android Keystore). Tuyệt đối **không dùng `AsyncStorage`**. |
| **Truyền Refresh Token** | Gửi trong **JSON request body** | Do Mobile không dùng Cookie Jar trình duyệt, Mobile gửi `X-Client-Platform: IOS` (hoặc `ANDROID`) kèm `{ "refreshToken": "..." }` tới `/api/v1/auth/refresh` và `/api/v1/auth/logout`. |
| **Nhận Token** | Nhận Access Token + Refresh Token trong **JSON response body** | Backend nhận diện platform Mobile (hoặc cấu hình transport `BODY`) để trả `refreshToken` trong JSON body thay vì set cookie; với Web (`WEB`), Backend set `HttpOnly` cookie và để `refreshToken = null` trong JSON body. |
| **Logout** | Thu hồi phía Backend + xóa `SecureStore` & memory | Xóa dữ liệu cục bộ ngay cả khi mất mạng để tránh kẹt phiên trên thiết bị. |

---

## 6. Chiến lược Google Authentication thống nhất (Web & Mobile)

### 6.1. Luồng thống nhất bằng Google ID Token
Cả **Web** và **Mobile** đều sử dụng cùng một endpoint Backend **`POST /api/v1/auth/oauth/google`**:
1. Client xác thực với Google (Web dùng Google Identity Services / OAuth PKCE; Mobile dùng Expo AuthSession / Google Sign-In) để lấy **Google ID Token** (`id_token`).
2. Client gửi `{ "idToken": "<googleIdToken>", "devicePlatform": "WEB|IOS|ANDROID" }` lên `POST /api/v1/auth/oauth/google` (tuyệt đối không chấp nhận `userId`, `email` hay `roles` rời ngoài token).
3. **Backend xác minh độc lập với Google (`GoogleIdTokenVerifierServiceImpl` dùng `google-api-client:2.9.3` + `GsonFactory` theo `ADR-022`):**
   - Bật/cấu hình qua biến môi trường: `APP_OAUTH_GOOGLE_ENABLED` (mặc định `false`), `GOOGLE_CLIENT_IDS` (danh sách Client ID Web/iOS/Android phân tách dấu phẩy; startup validator từ chối rỗng, placeholder hoặc key test ngoài profile `test`), và `GOOGLE_OAUTH_CLOCK_SKEW_SECONDS` (mặc định `30s`). Nếu chưa bật hoặc không tải được certs từ Google, fail-closed với `503 GOOGLE_OAUTH_NOT_CONFIGURED` / `GOOGLE_AUTH_UNAVAILABLE` (không bao giờ giả lập thành công).
   - Dùng `GoogleIdTokenVerifier` + `GooglePublicKeysManager` kiểm tra chữ ký RSA với Google public certs, ghim chặt thuật toán `RS256` (chặn `alg=none`, `HS256`), bắt buộc `iss` thuộc `https://accounts.google.com` hoặc `accounts.google.com`, `aud` khớp `GOOGLE_CLIENT_IDS`, `exp`/`iat` hợp lệ (`exp > iat`, chống NPE khi thiếu timestamp), `sub` hợp lệ (`<= 255` ký tự), email hợp lệ và **`email_verified == true`**.

### 6.2. Quy tắc Account Linking an toàn (`user_auth_identities`) & Concurrency
Xử lý trong giao dịch cô lập `GoogleOAuthAccountServiceImpl` (`Propagation.REQUIRES_NEW` — `ADR-022`) với cơ chế retry duy nhất một lần khi đụng race `DataIntegrityViolationException` (`SQLState 23505`):
1. Tra cứu `user_auth_identities` theo `(provider = 'GOOGLE', provider_user_id = googleSub)`:
   - Nếu đã tồn tại: kiểm tra `User` có `deleted_at IS NULL` (nếu đã xóa mềm → `401 ACCOUNT_UNAVAILABLE`) và `status == ACTIVE` (`LOCKED` → `403 ACCOUNT_LOCKED`, `DISABLED` → `403 ACCOUNT_DISABLED`). Cập nhật `last_used_at`, `provider_email`, `users.last_login_at`, giữ nguyên `password_hash` hiện có và phát hành session Cookly (Access Token chứa `auth_version` + roles tải live từ DB, cùng Refresh Token family `SHA-256`).
2. Nếu chưa tồn tại theo `googleSub`, tra cứu `users` theo `LOWER(email) = LOWER(verifiedGoogleEmail)` (gồm cả bản ghi đã xóa mềm để không lách `uq_users_email_lower`):
   - **Đã có user (LOCAL / hiện hữu):** Kiểm tra `!deleted` (`401`) và `ACTIVE` (`403 LOCKED/DISABLED`). Để chống tấn công **Pre-Account Hijacking** (kẻ xấu đăng ký trước bằng email nạn nhân nhưng chưa xác minh email), Backend **chỉ liên kết tự động** nếu tài khoản hiện hữu cũng đã **`email_verified == true`**. Nếu `email_verified == false`, từ chối với **`409 ACCOUNT_LINK_REQUIRES_VERIFICATION`**. Nếu tài khoản hiện hữu đã liên kết một Google `sub` khác (`uq_user_auth_identities_user_provider`), từ chối với **`409 GOOGLE_ACCOUNT_MISMATCH`**.
   - **Chưa có user:** Tạo `User` mới (`password_hash = NULL`, `username = NULL`, `email_verified = true`, `email_verified_at = NOW()`, `auth_version = 0`, `avatarUrl` chỉ nhận URL `https://` hợp lệ, gán role `USER` từ DB), tạo bản ghi `user_auth_identities` (`GOOGLE`, `googleSub`), sau đó phát hành cặp token (`emailVerificationRequired = false`).
   - **Hai request đồng thời cùng Google `sub`/email:** Thread thua cuộc gặp vi phạm ràng buộc duy nhất sẽ rollback transaction `REQUIRES_NEW` sạch sẽ và retry một lần trên transaction mới để dùng chung cùng một `User` và tạo phiên độc lập — không bao giờ phát sinh trùng `User` hoặc `UserAuthIdentity`.

---

## 7. Email Verification & Password Reset / Change

- **Lưu trữ token xác minh (`auth_verification_tokens`):**
  - Token ngẫu nhiên 256-bit (`SecureRandom`), chỉ lưu `SHA-256` hash (`token_hash`).
  - `EMAIL_VERIFICATION`: TTL mặc định `24 giờ`.
  - `PASSWORD_RESET`: TTL ngắn mặc định `15 phút`.
  - Khi phát hành token mới cùng `(user_id, token_type)`, vô hiệu hóa toàn bộ token cũ chưa dùng (`used_at = NOW()`).
- **Cấu hình SMTP qua biến môi trường:**
  - `APP_MAIL_ENABLED`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `APP_FRONTEND_URL`, `AUTH_EMAIL_VERIFICATION_EXPIRATION_SECONDS`, `AUTH_PASSWORD_RESET_EXPIRATION_SECONDS`, `AUTH_EMAIL_RESEND_COOLDOWN_SECONDS`.
  - **Không bao giờ** đánh dấu `email_verified = true` tại bước gửi email hoặc đăng ký. Chỉ cập nhật `email_verified = true` và `email_verified_at = NOW()` khi `POST /api/v1/auth/email/verify` xác nhận thành công `token_hash` loại `EMAIL_VERIFICATION` còn hạn và chưa dùng (`used_at IS NULL`) với khóa hàng `PESSIMISTIC_WRITE`. Khi `APP_MAIL_ENABLED=false` hoặc gửi SMTP thất bại, hệ thống không để lại token chưa gửi có hiệu lực và giữ `email_verified = false`.
- **Tác động bảo mật khi Reset / Change Password (đã triển khai tại `WP04-C2`):**
  - `POST /api/v1/auth/password/forgot`: trả về thông điệp trung tính `200 OK` (`Cache-Control: no-store`) bất kể email không tồn tại, đã xóa mềm, `LOCKED`, `DISABLED`, chưa xác minh email hay đang trong cooldown `60s` theo từng `token_type`. Với tài khoản `ACTIVE`, tạo token `PASSWORD_RESET` CSPRNG 256-bit, lưu `SHA-256` hex digest (TTL mặc định `900s`), vô hiệu hóa token reset chưa dùng trước đó và gửi link `/reset-password?token=...` qua `EmailService` (tự đánh dấu token đã dùng nếu gửi SMTP thất bại).
  - `POST /api/v1/auth/password/reset`: kiểm tra chính sách mật khẩu (`PasswordPolicyValidator`: `8-100` ký tự, chữ hoa + chữ thường + số -> `400 WEAK_PASSWORD`) và xác nhận `confirmPassword` (nếu client gửi kèm) **trước khi** tiêu thụ token; khóa hàng `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`), xác minh `token_type = PASSWORD_RESET`, chưa dùng và chưa hết hạn; cập nhật `password_hash` bằng BCrypt, tăng `users.auth_version`, tạo/cập nhật `user_auth_identities` (`LOCAL`) cho phép tài khoản OAuth-only thiết lập mật khẩu local (không bỏ qua quy trình xác minh email), và **thu hồi toàn bộ `refresh_tokens` còn hiệu lực** (`revoked_reason = 'PASSWORD_RESET'`) trong cùng transaction.
  - `POST /api/v1/auth/password/change`: yêu cầu Bearer JWT đang `ACTIVE`; tuyệt đối không nhận `userId` từ body (luôn đọc từ `@AuthenticationPrincipal CooklyUserPrincipal`), kiểm tra Web Cookie + Origin + `AUTH_SESSION` CSRF khi có Refresh Cookie, chặn nếu user chưa có mật khẩu local (`400 LOCAL_PASSWORD_NOT_SET`), xác minh `currentPassword` (`400 INVALID_CURRENT_PASSWORD`) và cấm trùng mật khẩu cũ (`400 PASSWORD_SAME_AS_OLD`), cập nhật `password_hash`, tăng `users.auth_version`, **thu hồi toàn bộ `refresh_tokens`** (`revoked_reason = 'PASSWORD_CHANGED'`), vô hiệu hóa mọi `PASSWORD_RESET` token chưa dùng và xóa Web cookies (`Max-Age=0`) nếu request từ Web / mang cookie.
  - **Vô hiệu hóa Access Token cũ tức thì qua `users.auth_version` (`V4` — `ADR-021`):** Triển khai Flyway `V4__add_user_auth_version.sql` bổ sung `auth_version BIGINT NOT NULL DEFAULT 0` trên `users` thay cho `token_valid_after TIMESTAMPTZ` để tránh nhập nhằng làm tròn giây của JWT `NumericDate`. Sau khi đổi/đặt lại mật khẩu, mọi Access Token cũ mang `auth_version` thấp hơn bị từ chối `401 INVALID_ACCESS_TOKEN` ngay ở request tiếp theo, còn đăng nhập mới lập tức nhận token mang `auth_version` mới hợp lệ.
- **Chống dò tìm tài khoản (Anti-User Enumeration):**
  - `/email/resend` và `/password/forgot` luôn trả `200 OK` với thông báo trung tính giống nhau dù email không tồn tại, đã xóa mềm, bị khóa/vô hiệu hóa hoặc đang trong cửa sổ cooldown `60s` theo từng loại token (`EMAIL_VERIFICATION` và `PASSWORD_RESET` tách cooldown riêng để xin reset ngay sau khi đăng ký vẫn gửi được email reset; IP rate limit sẽ bổ sung ở `WP04-E`).

---

## 8. Phân quyền RBAC & Khởi tạo ADMIN đầu tiên

### 8.1. Vai trò & Kiểm tra trạng thái
- **`GUEST`:** Không có JWT hợp lệ; chỉ truy cập endpoint public (`/api/v1/health`, `/api/v1/auth/*` công khai, và sau này là danh mục/công thức `PUBLISHED`).
- **`USER`:** Quyền cơ bản được gán mặc định khi đăng ký / Google OAuth; **tuyệt đối không cho phép** client truyền `role` khi đăng ký.
- **`ADMIN`:** Quyền quản trị (quản lý user, gán/gỡ role qua API Admin, kiểm duyệt nội dung, ZIP import ở Batch 04).
- **Chặn tài khoản bị khóa/xóa mềm:** `JwtAuthenticationFilter` và `AuthService` bắt buộc kiểm tra `deleted_at IS NULL` và `status == ACTIVE`. Tài khoản `LOCKED` hoặc `DISABLED` bị từ chối đăng nhập, bị từ chối refresh token, và bị chặn ngay cả khi Access Token chưa hết hạn; mọi hành động khóa/xóa user của Admin đồng thời thu hồi toàn bộ `refresh_tokens` của user đó.

### 8.2. Phương án khởi tạo ADMIN đầu tiên an toàn (Không mật khẩu mặc định — WP04-E1 `COMPLETED`)
- Không seed tài khoản Admin hay mật khẩu cố định trong Flyway SQL hoặc source code, và **không** mở endpoint HTTP công khai để tự cấp `ADMIN`.
- Áp dụng **Environment-Gated Bootstrap Runner** (tắt mặc định `APP_BOOTSTRAP_ADMIN_ENABLED=false` qua `AdminBootstrapConfig`, `AdminBootstrapService`, `AdminBootstrapRunner`):
  1. Chỉ khi vận hành lần đầu trên môi trường mới, quản trị viên bật tạm `APP_BOOTSTRAP_ADMIN_ENABLED=true` kèm `APP_BOOTSTRAP_ADMIN_EMAIL`, `APP_BOOTSTRAP_ADMIN_PASSWORD` (`>= 12` ký tự mạnh gồm hoa, thường, số và ký tự đặc biệt; chặn placeholder và dấu vết `test-only` ngoài profile `test`), `APP_BOOTSTRAP_ADMIN_FULL_NAME` (tùy chọn `APP_BOOTSTRAP_ADMIN_USERNAME`) qua secret manager / env vars. Tùy chọn cấu hình thêm cổng xác thực hằng thời gian SHA-256 `APP_BOOTSTRAP_ADMIN_EXPECTED_SECRET` / `APP_BOOTSTRAP_ADMIN_SECRET` (`>= 32` ký tự).
  2. Trong giao dịch PostgreSQL, `PostgresBootstrapLockExecutor` giữ khóa **`pg_advisory_xact_lock`** nhằm tuần tự hóa các instance khởi động đồng thời; runner chỉ tạo tài khoản khi `UserRoleRepository.countNonDeletedUsersByRoleName(ADMIN) == 0`, từ chối fail-fast nếu email bootstrap đã thuộc về bất kỳ `USER` có sẵn nào (**không tự động nâng quyền USER thành ADMIN**), lưu mật khẩu băm BCrypt với `status = ACTIVE`, `email_verified = true`, gán `USER` + `ADMIN` và định danh `LOCAL` trong `user_auth_identities` mà không ghi PII/credentials vào log.
  3. Sau khi khởi tạo xong, đặt lại `APP_BOOTSTRAP_ADMIN_ENABLED=false` và xóa biến mật khẩu/secret bootstrap khỏi môi trường.

### 8.3. Trusted Proxy Resolution & Kiến trúc Distributed Brute-Force Guard (`WP04-E2`)
Theo **`ADR-024`**, `WP04-E2` triển khai tuần tự qua 4 sub-WP (`E2.1 -> E2.2 -> E2.3 -> E2.4`):
1. **Trusted Proxy Resolution & Client IP Security (`WP04-E2.1` — `COMPLETED`):**
   - Tắt `server.forward-headers-strategy: none` để `HttpServletRequest.getRemoteAddr()` luôn phản ánh đúng TCP peer thực tế, tránh thư viện servlet ghi đè trước khi kiểm tra trust boundary.
   - `TrustedProxyProperties` (`APP_TRUSTED_PROXY_CIDRS` mặc định rỗng = không tin proxy, `maxHeaderLength=1024`, `maxHops=16`) kèm `TrustedProxyConfig` fail-fast validate IPv4 (`/1..32`) và IPv6 (`/1..128`) nghiêm ngặt, cấm `0.0.0.0/0` và `::/0`.
   - `IpAddressUtils` phân tích IP thuần Java không tra DNS và chuẩn hóa IPv6 theo **RFC 5952** (ngăn tách bucket do viết hoa/viết đủ nhóm số 0).
   - `TrustedProxyClientIpResolver` kiểm tra peer trực tiếp trước: nếu peer không thuộc `APP_TRUSTED_PROXY_CIDRS` thì luôn trả `remoteAddr` và bỏ qua mọi `X-Forwarded-For` / `Forwarded` / `X-Real-IP`; nếu peer thuộc trusted CIDR thì bóc tách từ **phải sang trái (right-to-left)** lấy hop đầu tiên không nằm trong trusted chain (ưu tiên `X-Forwarded-For` -> RFC 7239 `Forwarded` -> `X-Real-IP`), phát hiện duplicate headers, vượt độ dài/số hop, địa chỉ malformed tại trust boundary hoặc chuỗi toàn proxy để log cảnh báo an toàn (không lộ header thô) và fallback về `remoteAddr`.
2. **Nền tảng Token Bucket & Failure Policy (`WP04-E2.2` — `COMPLETED` theo `ADR-025`):**
   - *Schema `V5` (`rate_limit_buckets`):* Lưu khóa giả danh `bucket_key` (`<policy_name>:<scope>:<hmac_sha256_hex>`), `policy_name`, `policy_version`, `capacity` & `refill_rate_per_second` & `tokens` dùng **`NUMERIC(18,6)`**, `last_refilled_at`, `blocked_until`, `expires_at` kèm `idx_rate_limit_buckets_expires_at` phục vụ cleanup ở `E2.4`; không lưu IP/email/mật khẩu/token thô.
   - *Thuật toán & Atomic SQL:* `PostgresRateLimitStore` thực thi một câu `INSERT ... ON CONFLICT (bucket_key) DO UPDATE ... RETURNING OLD.*, NEW.*` bằng `NamedParameterJdbcTemplate` trong giao dịch `REQUIRES_NEW` (không refund token khi auth rollback) và dùng `statement_timestamp()` làm đồng hồ duy nhất. Request bị từ chối không ghi đè `tokens`/`last_refilled_at` (chống stall refill) và không gia hạn `blocked_until` khi đã khóa; đổi policy/hết TTL tự reset an toàn.
   - *HMAC Key (`RATE_LIMIT_HMAC_SECRET`):* Base64 `>= 256-bit`, tách biệt `JWT_SECRET`/`CSRF_SECRET`/`APP_BOOTSTRAP_ADMIN_*`, chặn placeholder và `test-only` ngoài profile `test`. Khi `APP_RATE_LIMIT_ENABLED=false`, startup không fail khi thiếu secret; khi `true`, kiểm tra fail-fast ở `RateLimitConfig`. Rotation tạo digest mới và bucket cũ tự hết hạn theo `expires_at` (chỉ xoay theo kế hoạch vận hành).
   - *Failure Policy Foundation (`RateLimitServiceImpl`):* Fail-Closed (`503 RATE_LIMITER_UNAVAILABLE`) cho `LOGIN`, `REGISTER`, `REFRESH`, `PASSWORD_FORGOT`, `PASSWORD_RESET`, `PASSWORD_CHANGE`, `GOOGLE_OAUTH`, `EMAIL_RESEND`; Fail-Open (kèm log cảnh báo ẩn PII/key/secret) cho `LOGOUT`, `LOGOUT_ALL`, `EMAIL_VERIFY`.
3. **Chính sách từng Endpoint & Multi-Bucket Enforcement (`WP04-E2.3` — `COMPLETED` theo `ADR-026`):**
   - *Cấu hình tập trung & Fail-fast (`RateLimitProperties.Policies` + `application.yml`):* Externalize toàn bộ 22 policy cho 11 endpoint auth (`/register`, `/login`, `/refresh`, `/oauth/google`, `/email/verify`, `/email/resend`, `/password/forgot`, `/password/reset`, `/password/change`, `/logout`, `/logout-all`) dưới `app.security.rate-limit.policies.*`, kiểm tra hợp lệ khi khởi động.
   - *Anti-DoS Victim Lockout (Pairwise `IP_EMAIL` + Non-blocking `EMAIL` Signal):* Các endpoint public nhận email (`/login`, `/register`, `/email/resend`, `/password/forgot`) chặn cứng theo `IP` và **`IP_EMAIL`** (`"ip:" + normalizedIp + "|email:" + normalizedEmail`), giữ cho attacker đa IP chỉ khóa cặp `(ip_attacker | victim_email)` chứ **không khóa được nạn nhân từ IP hợp lệ** và **không bao giờ đổi `users.status` thành `LOCKED`/`DISABLED`**. Với `/login`, `/email/resend`, `/password/forgot`, `EMAIL` (`*_EMAIL_SIGNAL`) chỉ ghi nhận tín hiệu phát hiện botnet.
   - *Atomic Multi-Bucket Deadlock-Free (`PostgresRateLimitStore.consumeAll`):* Loại trùng và sắp xếp `storageBucketKey` tăng dần trước khi khóa dòng trong cùng giao dịch `REQUIRES_NEW`. Nếu **bất kỳ** bucket cứng nào vượt ngưỡng, giao dịch rollback toàn bộ trừ token tạm thời ở các bucket khác và chỉ cập nhật `blocked_until` lên bucket cooldown bị vượt (đã gia cố thêm ở `E2.4` bằng `persistCooldownsOnly` tránh tái tiêu thụ khi vi-giây refill).
   - *Phản hồi `429` & CORS / Anti-Enumeration:* `TooManyRequestsException` qua `GlobalExceptionHandler` trả `429 TOO_MANY_REQUESTS`, header `Retry-After` (`>= 1` giây nguyên), `Cache-Control: no-store`, `Pragma: no-cache`, thân JSON thống nhất `RATE_LIMIT_EXCEEDED` không lộ email/IP/trạng thái tài khoản (`CorsConfig` mở `Access-Control-Expose-Headers: Retry-After`).
4. **Abuse Protection, Cleanup Scheduler & Security Regression (`WP04-E2.4` — `COMPLETED` theo `ADR-027`):**
   - *Scheduled Bounded Batch Cleanup (`RateLimitCleanupScheduler` + `RateLimitCleanupServiceImpl` + `PostgresRateLimitStore.cleanupExpiredBatch`):* Chạy ngoài request thread (`@EnableScheduling` cô lập tại `RateLimitCleanupSchedulingConfig`), điều phối đa instance bằng PostgreSQL `pg_try_advisory_xact_lock(7_462_819_042_200_001L)`, đặt `SET LOCAL lock_timeout`, xóa tối đa `batchSize` (`500`) dòng mỗi batch (`maxBatchesPerRun = 1`, chu kỳ `60_000ms`) qua CTE `ctid + ORDER BY expires_at ASC LIMIT :batchSize FOR UPDATE SKIP LOCKED` khai thác index `idx_rate_limit_buckets_expires_at` trên đồng hồ `statement_timestamp()` và không xóa bucket còn hiệu lực hoặc đang trong `blocked_until > now`. Bỏ qua ở mức `DEBUG` khi instance khác giữ khóa; lỗi DB được cô lập cùng cơ chế anti-log-flood (`failureLogCooldownSeconds = 300s`).
   - *Distributed Alert Suppression & Safe Telemetry:* Cửa sổ triệt tiêu cảnh báo dùng chung trong PostgreSQL (`RateLimitServiceImpl.tryAcquireAbuseAlertWindow`, `ALERT_<policyName>` TTL `abuseSignal.alertSuppressionSeconds = 300s`) bảo đảm botnet đa IP chỉ sinh tối đa `1 WARN / cửa sổ / cụm`, gắn metric Micrometer low-cardinality (`cookly.auth.rate_limit.*`) không chứa PII/IP/secret, và cô lập hoàn toàn lỗi logging/metrics khỏi kết quả xác thực.
   - *Multi-Bucket Security Audit & Rủi ro còn tồn tại:* Xác nhận bằng test trên `cookly_test` cho atomic rollback, bảo toàn quota bucket A, persistence cooldown thuần SQL (`persistCooldownsOnly`) không partial deduction, 0 deadlock/0 lost update, và giữ nguyên lưu ý vận hành rằng App Rate Limiting **không thay thế** bảo vệ volumetric DDoS ở CDN/WAF/Network layer.

---

## 9. Đánh giá tương thích Database (`V1` Schema)

| Bảng hiện có (`V1`) | Đánh giá đáp ứng WP04 | Ghi chú kỹ thuật |
| :--- | :---: | :--- |
| `users` | Đủ dùng *(kèm `V4`)* | Có `uq_users_email_lower`, `username` nullable + `uq_users_username_lower`, `password_hash` nullable (OAuth), `email_verified`, `email_verified_at`, `status`, `deleted_at`, cùng **`auth_version`** (`V4__add_user_auth_version.sql`) để vô hiệu hóa Access Token tức thời. |
| `roles` & `user_roles` | Đủ dùng | Đã seed `USER` và `ADMIN`; hỗ trợ `created_at` và composite PK. |
| `user_auth_identities` | Đủ dùng | Hỗ trợ `LOCAL` + `GOOGLE`, ràng buộc `UNIQUE(provider, provider_user_id)` và `UNIQUE(user_id, provider)`. |
| `refresh_tokens` | Đủ dùng | Có `token_hash`, `token_family_id`, `replaced_by_token_id` (self-FK), `device_platform`, `user_agent`, `ip_address`, `expires_at`, `revoked_at`, `revoked_reason`. |
| `auth_verification_tokens` | Đủ dùng | Hỗ trợ cả `EMAIL_VERIFICATION` và `PASSWORD_RESET` qua `token_hash` & `used_at`. |

**Kết luận:** Schema `V1` đáp ứng đầy đủ đến `WP04-C1`; **`WP04-C2`** bổ sung gọn migration **`V4__add_user_auth_version.sql`** trên bảng `users` theo **`ADR-021`** để vô hiệu hóa Access Token tức thời mà không gây sai số `NumericDate` theo giây.

---

## 10. Đặc tả API Contracts chi tiết (`/api/v1/auth/*`)

Mọi response thành công tuân theo wrapper chuẩn `ApiResponse<T>` (`success`, `message`, `data`, `timestamp`), mọi lỗi tuân theo `ErrorResponse` (`status`, `error`, `code`, `message`, `path`, `timestamp`, `errors?`). Đối tượng `user` sử dụng `UserResponse` của WP03 (`id`, `email`, `username`, `fullName`, `avatarUrl`, `bio`, `status`, `emailVerified`, `emailVerifiedAt`, `lastLoginAt`, `roles`, `createdAt`, `updatedAt`).

> **Trạng thái triển khai thực tế tại WP04-F (`COMPLETED`):** Toàn bộ `WP04` (`WP04-A` đến `WP04-F`) đã hoàn thiện và được nghiệm thu cho **12 Authentication business endpoints** (`11` `POST` + `GET /me`) cùng **`GET /api/v1/auth/csrf`** là CSRF bootstrap endpoint riêng (cộng `/api/v1/health`, `/actuator/health`, `/actuator/info` `ROLE_ADMIN`), đồng bộ `PasswordPolicyValidator` trên `/register`, xác minh OpenAPI `bearerAuth` + `429`, hoàn tất bộ **Postman Collection v1** tại [docs/postman/](postman/README.md) (đã kiểm chứng contract tự động qua `PostmanCollectionContractUnitTest`, **chưa chạy Newman / Postman Runner thực tế**), và kiểm chứng đủ **10 workflows nghiệp vụ Web/Mobile/OAuth/RBAC/Rate Limit**. Lưu ý triển khai thực tế: cần cấu hình biến môi trường Production (`JWT_SECRET`, `CSRF_SECRET`, `RATE_LIMIT_HMAC_SECRET`, `APP_RATE_LIMIT_ENABLED=true`, `APP_TRUSTED_PROXY_CIDRS`, `CORS_ALLOWED_ORIGINS`, HTTPS cookies, SMTP credentials thật, `GOOGLE_CLIENT_IDS` thật, và quy trình `APP_BOOTSTRAP_ADMIN_*` một lần) trước khi phát hành thật.

### 10.1. Bảng Policy Rate Limiting cho 11 Endpoints Auth (`WP04-E2.3`)

| Endpoint | Operation & Failure Mode | Bucket Chính sách (Scope — Capacity / Refill / Cooldown / TTL) |
| :--- | :--- | :--- |
| **`POST /api/v1/auth/register`** | `REGISTER` (`FAIL_CLOSED`) | `REGISTER_IP` (`IP`: 5 / 0.02/s / 0s / 3600s), `REGISTER_IP_EMAIL` (`IP_EMAIL`: 3 / 0.01/s / 60s / 3600s) |
| **`POST /api/v1/auth/login`** | `LOGIN` (`FAIL_CLOSED`) | `LOGIN_IP` (`IP`: 10 / 0.25/s / 0s / 900s), `LOGIN_IP_EMAIL` (`IP_EMAIL`: 5 / 0.05/s / 60s / 900s), `LOGIN_EMAIL_SIGNAL` (`EMAIL` WARN only: 25 / 0.2/s / 0s / 1800s) |
| **`POST /api/v1/auth/refresh`** | `REFRESH` (`FAIL_CLOSED`) | `REFRESH_IP` (`IP`: 30 / 0.5/s / 0s / 900s), `REFRESH_TOKEN_FAMILY` (`TOKEN_FAMILY`: 20 / 0.5/s / 0s / 900s) |
| **`POST /api/v1/auth/oauth/google`** | `GOOGLE_OAUTH` (`FAIL_CLOSED`) | `GOOGLE_OAUTH_IP` (`IP`: 15 / 0.25/s / 0s / 900s) |
| **`POST /api/v1/auth/email/verify`** | `EMAIL_VERIFY` (`FAIL_OPEN`) | `EMAIL_VERIFY_IP` (`IP`: 10 / 0.2/s / 0s / 900s) |
| **`POST /api/v1/auth/email/resend`** | `EMAIL_RESEND` (`FAIL_CLOSED`) | `EMAIL_RESEND_IP` (`IP`: 5 / 0.02/s / 60s / 3600s), `EMAIL_RESEND_IP_EMAIL` (`IP_EMAIL`: 3 / 0.02/s / 60s / 3600s), `EMAIL_RESEND_EMAIL_SIGNAL` (`EMAIL` WARN only: 20 / 0.05/s / 0s / 3600s) |
| **`POST /api/v1/auth/password/forgot`** | `PASSWORD_FORGOT` (`FAIL_CLOSED`) | `PASSWORD_FORGOT_IP` (`IP`: 5 / 0.02/s / 60s / 3600s), `PASSWORD_FORGOT_IP_EMAIL` (`IP_EMAIL`: 3 / 0.02/s / 60s / 3600s), `PASSWORD_FORGOT_EMAIL_SIGNAL` (`EMAIL` WARN only: 20 / 0.05/s / 0s / 3600s) |
| **`POST /api/v1/auth/password/reset`** | `PASSWORD_RESET` (`FAIL_CLOSED`) | `PASSWORD_RESET_IP` (`IP`: 5 / 0.02/s / 60s / 3600s) |
| **`POST /api/v1/auth/password/change`** | `PASSWORD_CHANGE` (`FAIL_CLOSED`) | `PASSWORD_CHANGE_USER` (`USER`: 5 / 0.02/s / 60s / 3600s), `PASSWORD_CHANGE_IP` (`IP`: 15 / 0.25/s / 0s / 900s) |
| **`POST /api/v1/auth/logout`** | `LOGOUT` (`FAIL_OPEN`) | `LOGOUT_USER` (`USER`: 20 / 0.5/s / 0s / 900s), `LOGOUT_IP` (`IP`: 30 / 1.0/s / 0s / 900s) |
| **`POST /api/v1/auth/logout-all`** | `LOGOUT_ALL` (`FAIL_OPEN`) | `LOGOUT_ALL_USER` (`USER`: 10 / 0.2/s / 0s / 900s), `LOGOUT_ALL_IP` (`IP`: 20 / 0.5/s / 0s / 900s) |

*(Tất cả ngưỡng mặc định trên đọc từ `app.security.rate-limit.policies.*` trong `application.yml` / biến môi trường và có thể tinh chỉnh mà không sửa code; bật bảo vệ bằng `APP_RATE_LIMIT_ENABLED=true` kèm `RATE_LIMIT_HMAC_SECRET`).*

### 10.2. Khác biệt vận chuyển Refresh Token giữa Web và Mobile

| Tiêu chí | Web (`X-Client-Platform: WEB` — mặc định) | Mobile (`X-Client-Platform: IOS \| ANDROID`) |
| :--- | :--- | :--- |
| **Gửi `refreshToken` lúc cấp (`register`/`login`/`refresh`/`oauth/google`)** | Server set `Set-Cookie: cookly_refresh_token=<opaque>; HttpOnly; Secure(prod); SameSite=Lax; Path=/api/v1/auth` + cookie định danh phiên `auth_<token_family_id>`. Riêng lúc `register`/`login`, server nâng cấp CSRF cookie sang ngữ cảnh `AUTH_SESSION` và trả `data.csrfToken`; khi `/refresh` giữ nguyên CSRF token đang hiệu lực qua rotation (`data.csrfToken = null`). Trong JSON `data.refreshToken = null`. | Server **không set cookie**; trả thẳng `data.refreshToken` trong JSON body (`data.csrfToken = null`) để app lưu vào `Expo SecureStore`. |
| **Gửi `refreshToken` khi gọi `/refresh`, `/logout`** | Trình duyệt tự gửi cookie `cookly_refresh_token` (`withCredentials: true`) + Client gửi header `X-CSRF-TOKEN` và `Origin` hợp lệ. | App gửi JSON body `{ "refreshToken": "..." }` kèm header `X-Client-Platform: IOS\|ANDROID`. |
| **Thu hồi phía Client khi `logout` / `logout-all`** | Server trả `Set-Cookie` với `Max-Age=0` để xóa `cookly_refresh_token` và `cookly_csrf_token`; Web xóa Access Token trong memory. | App xóa `refreshToken` khỏi `Expo SecureStore` và xóa Access Token khỏi Zustand memory. |

### 10.3. Request / Response của 12 Authentication Business Endpoints (`11 POST + GET /me`)

*(Lưu ý thống kê: 12 endpoints nghiệp vụ dưới đây gồm `11` `POST` + `GET /api/v1/auth/me`; riêng `GET /api/v1/auth/csrf` là **CSRF bootstrap endpoint riêng**, không tính vào 12 business endpoints này).*

| Endpoint | Request (Headers / Cookie / JSON Body) | Response Thành Công (`ApiResponse<T>`) & Lỗi chính |
| :--- | :--- | :--- |
| **`POST /api/v1/auth/register`** | Optional `X-Client-Platform`. Body: `{ "email": "...", "username?": "...", "password": "...", "fullName": "..." }` | `201 Created` (`AuthResponse`: `accessToken`, `tokenType: "Bearer"`, `expiresIn`, `refreshToken` [null với Web / opaque với Mobile], `user: UserResponse`, `emailVerificationRequired: true`). Web nhận thêm `Set-Cookie` refresh & CSRF. Lỗi: `400 VALIDATION_ERROR`, `409 EMAIL_ALREADY_EXISTS / USERNAME_ALREADY_EXISTS`. |
| **`POST /api/v1/auth/login`** | Optional `X-Client-Platform`. Body: `{ "email": "...", "password": "..." }` | `200 OK` (`AuthResponse` kèm `Set-Cookie` cho Web hoặc `refreshToken` body cho Mobile). Lỗi: `401 INVALID_CREDENTIALS`, `403 ACCOUNT_LOCKED / ACCOUNT_DISABLED`. |
| **`POST /api/v1/auth/refresh`** | Web: Cookie `cookly_refresh_token` + header `X-CSRF-TOKEN` + `Origin`. Mobile: `X-Client-Platform: IOS\|ANDROID` + `{ "refreshToken": "..." }` | `200 OK` (`AuthResponse` mới với `RT_new` đã rotate). Lỗi: `401 REFRESH_TOKEN_INVALID / EXPIRED / REUSED`, `403 CSRF_INVALID / ACCOUNT_DISABLED`, `409 REFRESH_CONCURRENT_CONFLICT`. |
| **`POST /api/v1/auth/logout`** | Web: Cookie `cookly_refresh_token` + `X-CSRF-TOKEN` + `Origin`. Mobile: `{ "refreshToken": "..." }` (khuyên kèm Bearer nếu có) | `200 OK` (`data: null`, message `"Logged out successfully"`). Web nhận `Set-Cookie` `Max-Age=0`. |
| **`POST /api/v1/auth/logout-all`** | `Authorization: Bearer <accessToken>` (nếu gọi bằng Web cookie flow, kiểm tra thêm `X-CSRF-TOKEN` + `Origin`) | `200 OK` (`data: { "revokedSessions": <int> }`); Web nhận `Set-Cookie` `Max-Age=0`; mọi phiên DB chuyển `revoked_reason = 'LOGOUT_ALL'`. |
| **`GET /api/v1/auth/me`** | `Authorization: Bearer <accessToken>` | `200 OK` (`data: UserResponse`). Lỗi: `401 UNAUTHORIZED`, `403 ACCOUNT_LOCKED / DISABLED`. |
| **`POST /api/v1/auth/email/verify`** | Body: `{ "token": "<rawVerificationToken>" }` | `200 OK` (`data: { "emailVerified": true, "emailVerifiedAt": "<ISO-8601>" }`). Lỗi: `400 INVALID_OR_EXPIRED_TOKEN`. |
| **`POST /api/v1/auth/email/resend`** | Body: `{ "email": "..." }` (hoặc dùng user đang đăng nhập nếu bổ sung) | `200 OK` (`data: null`, message trung tính `"If the account exists and is unverified, a verification email has been sent."`). Có cooldown/rate limit (`429`). |
| **`POST /api/v1/auth/password/forgot`** | Body: `{ "email": "..." }` | `200 OK` (`Cache-Control: no-store`, `data: null`, message trung tính `"If an account matches this email, a password reset link has been sent."`). Gửi token `PASSWORD_RESET` (TTL `900s`, cooldown `60s`) khi user `ACTIVE` và mail bật. |
| **`POST /api/v1/auth/password/reset`** | Body: `{ "token": "<rawResetToken>", "newPassword": "...", "confirmPassword?": "..." }` | `200 OK` (`Cache-Control: no-store`, `data: null`, message `"Password has been reset successfully"`), khóa `PESSIMISTIC_WRITE` single-use, tăng `auth_version` (vô hiệu hóa mọi Access Token cũ) và revoke toàn bộ `refresh_tokens` (`PASSWORD_RESET`). Lỗi: `400 INVALID_OR_EXPIRED_TOKEN / WEAK_PASSWORD / PASSWORD_CONFIRMATION_MISMATCH`, `403 ACCOUNT_LOCKED / ACCOUNT_DISABLED`. |
| **`POST /api/v1/auth/password/change`** | `Authorization: Bearer <accessToken>` (nếu mang Web cookie phải kèm `Origin` + `X-CSRF-TOKEN`). Body: `{ "currentPassword": "...", "newPassword": "...", "confirmPassword": "..." }` | `200 OK` (`Cache-Control: no-store`, `data: null`, message `"Password changed successfully"`), tăng `auth_version` (vô hiệu hóa mọi Access Token cũ), revoke toàn bộ `refresh_tokens` (`PASSWORD_CHANGED`), vô hiệu hóa token reset chưa dùng và xóa Web cookies (`Max-Age=0`) nếu từ Web/mang cookie. Lỗi: `400 INVALID_CURRENT_PASSWORD / PASSWORD_SAME_AS_OLD / PASSWORD_CONFIRMATION_MISMATCH / WEAK_PASSWORD / LOCAL_PASSWORD_NOT_SET`, `401 UNAUTHORIZED / INVALID_ACCESS_TOKEN`, `403 CSRF_TOKEN_INVALID`. |
| **`POST /api/v1/auth/oauth/google`** | Optional `X-Client-Platform` (Web dùng `PRE_AUTH` `X-CSRF-TOKEN` + `Origin`). Body: `{ "idToken": "<googleIdToken>", "devicePlatform?": "WEB\|IOS\|ANDROID" }` | `200 OK` (`Cache-Control: no-store`, `AuthResponse` với `emailVerificationRequired = false`, `Set-Cookie` + nâng cấp `AUTH_SESSION` CSRF cho Web hoặc `refreshToken` body cho Mobile). Lỗi: `400 VALIDATION_ERROR`, `401 INVALID_GOOGLE_TOKEN / ACCOUNT_UNAVAILABLE`, `403 ACCOUNT_LOCKED / ACCOUNT_DISABLED / CSRF_TOKEN_INVALID / ORIGIN_NOT_ALLOWED`, `409 ACCOUNT_LINK_REQUIRES_VERIFICATION / GOOGLE_ACCOUNT_MISMATCH`, `503 GOOGLE_OAUTH_NOT_CONFIGURED / GOOGLE_AUTH_UNAVAILABLE`. |

---

## 11. Phân tích rủi ro bảo mật & Biện pháp phòng ngừa

| Rủi ro | Biện pháp kiểm soát cụ thể |
| :--- | :--- |
| **JWT Forgery / Alg Confusion** | Ghim chặt thuật toán `HS256`, khóa bí mật >= 256-bit từ `JWT_SECRET`, kiểm tra `iss` & `aud` & `exp`. |
| **Password Cracking** | `BCryptPasswordEncoder` (strength >= 10), yêu cầu độ dài/độ phức tạp mật khẩu tối thiểu, không log/serialize `passwordHash`. |
| **CSRF, Cookie Injection & Login CSRF** | **Signed Double-Submit Cookie (HMAC-SHA256)** với `CSRF_SECRET` riêng biệt `JWT_SECRET` + gắn session binding `HttpOnly` (`__Host-cookly_sid`: `PRE_AUTH` / `AUTH_SESSION`) + prefix **`__Host-`** (`Secure=true`, `Path=/`, Host-only) ở Production + từ chối duplicate cookie (`403`) + xác thực chặt chẽ `Origin`/`Referer` theo `CORS_ALLOWED_ORIGINS` (chặn sibling subdomain). |
| **CORS Misconfiguration** | `allowCredentials=true` chỉ đi kèm danh sách origin tường minh, cấm `*`. |
| **XSS đánh cắp Token** | Access Token chỉ nằm trong memory (không `localStorage`); Refresh Token Web nằm trong `HttpOnly` cookie; Mobile lưu bằng `Expo SecureStore`. |
| **Refresh Token Theft / Reuse** | Băm `SHA-256` trước khi lưu DB; rotation mỗi lần dùng; khóa `PESSIMISTIC_WRITE` + grace window ngắn `5s` cho đồng thời; thu hồi toàn bộ `token_family_id` khi phát hiện reuse thực sự. |
| **Brute Force / Credential Stuffing** | Áp dụng Rate Limiter (theo IP + email chuẩn hóa) cho `/login`, `/register`, `/refresh`, `/password/forgot`, `/email/resend`, `/oauth/google`. |
| **User Enumeration** | Thông báo trung tính `200 OK` cho `/password/forgot` và `/email/resend`; trả chung `401 INVALID_CREDENTIALS` cho sai email hoặc sai mật khẩu khi login (chỉ kiểm tra `LOCKED`/`DISABLED` sau khi khớp thông tin xác thực hoặc qua mã lỗi an toàn). |
| **Password Reset Abuse** | Token TTL ngắn `15 phút`, single-use (`used_at`), vô hiệu hóa token cũ khi xin lại, thu hồi toàn bộ `refresh_tokens` sau reset, cooldown gửi email. |
| **Google Pre-Account Hijacking** | Chỉ tin `GoogleIdTokenVerifier` phía Backend; yêu cầu `email_verified = true` từ Google; chặn liên kết tự động vào tài khoản `LOCAL` chưa xác minh email (`email_verified = false`). |
| **Session Hijack / Locked User** | Kiểm tra trạng thái `ACTIVE` & `deleted_at IS NULL` trong `JwtAuthenticationFilter`; thu hồi toàn bộ `refresh_tokens` khi `logout-all`, đổi/reset mật khẩu hoặc khóa tài khoản. |
| **Auth/Authz Error Leakage** | Custom `AuthenticationEntryPoint` (`401`) và `AccessDeniedHandler` (`403`) trả `ErrorResponse` JSON thống nhất, không lộ stack trace. |

---

## 12. Kế hoạch chia nhỏ triển khai WP04

| Giai đoạn | Phạm vi triển khai |
| :--- | :--- |
| **WP04-A1: JWT Configuration & Token Core (`COMPLETED`)** | JJWT `0.13.0` (`jjwt-api`, `jjwt-impl`, `jjwt-jackson`), `JwtProperties`, `JwtConfig` (UTC `Clock` + startup fail-fast validation), `AccessTokenClaims`, `JwtService` (`HS256` pinning, non-authoritative `roles`), `TokenHashUtils` (CSPRNG Base64URL >= 256-bit + SHA-256 hex), env config `JWT_SECRET` (Base64)/`JWT_ISSUER`/`JWT_AUDIENCE`/`JWT_ACCESS_EXPIRATION_SECONDS`/`JWT_REFRESH_EXPIRATION_SECONDS` (`900s`/`604800s`); đã pass toàn bộ `29/29` tests (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-A2: UserDetailsService & JWT Authentication Filter (`COMPLETED`)** | `CooklyUserPrincipal` (`UserDetails`, mapping `ROLE_USER`/`ROLE_ADMIN`, ẩn `passwordHash` khỏi `toString`/JSON), `CooklyUserDetailsService` (load theo email chuẩn hóa / UUID qua `@EntityGraph` không N+1, chặn `LOCKED`/`DISABLED`/soft-deleted), `JwtAuthenticationFilter` (`OncePerRequestFilter`, không tin claim `roles`, clear `SecurityContext` và gắn `AUTH_FAILURE_*` attributes tương thích `AuthenticationEntryPoint`), tắt servlet auto-registration tại `JwtConfig`; xác minh 11 Surefire reports đạt `40/40` (`.\mvnw.cmd clean verify`). |
| **WP04-A3.1: Security Filter Chain & Auth Error Handling (`COMPLETED`)** | Đăng ký `JwtAuthenticationFilter` 1 lần trước `UsernamePasswordAuthenticationFilter` trong `SecurityFilterChain` (giữ `FilterRegistrationBean` disabled), `SecurityErrorResponseWriter`, `CooklyAuthenticationEntryPoint` (`401`/`403` JSON từ `AUTH_FAILURE_*`), `CooklyAccessDeniedHandler` (`403` JSON), tách explicit public vs authenticated auth routes, cập nhật `CorsConfig` (`X-CSRF-TOKEN`, `X-Client-Platform`, chặn `*`); đã pass `49/49` tests (`.\mvnw.cmd clean verify`). |
| **WP04-A3.2: Signed Double-Submit CSRF, Cookie Injection Hardening & Origin Validation (`COMPLETED`)** | `GET /api/v1/auth/csrf` (`CsrfController`, `Cache-Control: no-store`, `__Host-cookly_sid` + `__Host-cookly_csrf_token` `HttpOnly=true`), `CsrfProperties` (`CSRF_SECRET` >= 256-bit Base64 tách biệt `JWT_SECRET`), `AuthCookieProperties` (chặn `Secure=false` ở `prod`/`SameSite=None`, bắt buộc `__Host-` + `Path=/` ở Production, `application-dev.yml` HTTP profile riêng), `SecurityCookieUtils` (chặn duplicate cookie), `CsrfTokenService` (Signed Double-Submit HMAC-SHA256 + `PRE_AUTH`/`AUTH_SESSION` binding + hằng thời gian `MessageDigest.isEqual`), `OriginAllowlistValidator` (chặt `scheme+host+port`, chặn sibling subdomain, fallback `Referer`), `JsonErrorCorsProcessor`, `CookieCsrfValidationFilter`; kiểm chứng 15 Surefire reports đạt **`61/61` tests** (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-A3.3: OpenAPI Bearer JWT & Security Regression (`COMPLETED`)** | Cấu hình `bearerAuth` (`type=http`, `scheme=bearer`, `bearerFormat=JWT`) tại `OpenApiConfig` kèm `OperationCustomizer` + `OpenApiCustomizer` gắn `bearerAuth` theo từng operation (không gắn toàn cục cho public/cookie endpoints), làm giàu `@Operation`/`@SecurityRequirements` cho `HealthController` và `CsrfController`, mô tả rõ ranh giới Web Cookie + CSRF vs Swagger `Authorize` và `ROLE_ADMIN`; pass **`64/64` tests** across 17 Surefire XML reports (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-B: Entities, Repos & Core Session Flows (`COMPLETED`)** | Entities & Repositories (`UserAuthIdentity`, `RefreshToken`, `AuthVerificationToken`), `RefreshTokenService` (rotation, khóa `PESSIMISTIC_WRITE`, grace window `5s` trả `409 REFRESH_CONCURRENT_CONFLICT`, reuse family revocation không rollback `noRollbackFor = BusinessException.class`), `AuthService` (BCrypt constant-time login guard, đọc role trực tiếp từ DB) & `AuthController` cho `register`, `login`, `refresh`, `logout`, `logout-all`, `me` (Web `HttpOnly` cookie + `PRE_AUTH`/`AUTH_SESSION` CSRF binding vs Mobile JSON body + `SecureStore`); kiểm chứng 21 Surefire XML reports đạt **`77/77` tests PASS** (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-C1: Mail Infrastructure & Email Verification (`COMPLETED`)** | Thêm `spring-boot-starter-mail`, `AuthVerificationProperties`, `CooklyMailProperties`, `MailConfig`, `EmailService`/`SmtpEmailService`, `VerificationTokenService` (`SHA-256`, single-use `PESSIMISTIC_WRITE`, kiểm tra type `EMAIL_VERIFICATION` & hết hạn, `60s` cooldown giữ nguyên `200 OK` chống enumeration, hủy token nếu gửi SMTP lỗi), `POST /api/v1/auth/email/verify` & `/resend`, tích hợp gửi email xác minh khi `register`; kiểm chứng 24 Surefire XML reports đạt **`85/85` tests PASS** (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-C2: Password Management & Access Token Invalidation (`COMPLETED`)** | Flyway `V4__add_user_auth_version.sql` (`ADR-021`), `PasswordPolicyValidator`, `POST /api/v1/auth/password/forgot`, `/reset`, `/change`, claim `auth_version` trong `JwtService` & `JwtAuthenticationFilter` (từ chối tức thời Access Token cũ `401 INVALID_ACCESS_TOKEN`, yêu cầu strict claim `long >= 0`), đồng bộ thu hồi toàn bộ `refresh_tokens` (`PASSWORD_RESET` / `PASSWORD_CHANGED`), xác thực single-use `PESSIMISTIC_WRITE` đồng thời và xóa Web cookies (`Max-Age=0`); đã nghiệm thu **`94/94` tests PASS** across 25 Surefire reports. |
| **WP04-D: Google Login & Safe Account Linking (`COMPLETED`)** | Tích hợp `google-api-client:2.9.3` (`GsonFactory` theo `ADR-022`), `GoogleOAuthProperties` & `GoogleOAuthConfig` (`APP_OAUTH_GOOGLE_ENABLED`, `GOOGLE_CLIENT_IDS` Web/iOS/Android), `GoogleIdTokenVerifierServiceImpl` (`RS256` signature + `iss`/`aud`/`exp`/`iat`/`sub`/`email_verified=true`, fail-closed `503`), `GoogleOAuthAccountServiceImpl` (`REQUIRES_NEW` + retry race `23505`, chống Pre-Account Hijacking `409 ACCOUNT_LINK_REQUIRES_VERIFICATION`, `LOCKED`/`DISABLED`/`soft-deleted`), `POST /api/v1/auth/oauth/google` (Web Cookie + `PRE_AUTH`->`AUTH_SESSION` CSRF vs Mobile body, đồng bộ `auth_version` & DB roles) + OpenAPI specs; đã nghiệm thu **`105/105` tests PASS** across 28 Surefire XML reports (`.\mvnw.cmd clean verify`) trên `cookly_test` *(kiểm thử chữ ký RS256 offline bằng runtime RSA 2048-bit keypair, chưa xác thực end-to-end với Google OAuth credentials thật)*. |
| **WP04-E1: Safe First Admin Bootstrap (`COMPLETED`)** | Tách `WP04-E` theo `ADR-023`: `AdminBootstrapProperties` (`APP_BOOTSTRAP_ADMIN_ENABLED=false` mặc định, mật khẩu `>= 12` ký tự + ký tự đặc biệt qua `PasswordPolicyValidator`, chặn placeholder/`test-only`, cổng secret SHA-256 hằng thời gian), `PostgresBootstrapLockExecutor` (`pg_advisory_xact_lock` tuần tự hóa đa instance không cần migration mới), `UserRoleRepository.countNonDeletedUsersByRoleName`, `AdminBootstrapServiceImpl` (không tự động nâng quyền `USER` có sẵn, gán `USER`+`ADMIN`, `email_verified=true`, `LOCAL` identity, không log dữ liệu nhạy cảm), `AdminBootstrapConfig`, `AdminBootstrapRunner`; đã nghiệm thu **`123/123` tests PASS** across 32 Surefire XML reports (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-E2.1: Trusted Proxy Resolution & Client IP Security (`COMPLETED`)** | Giữ `server.forward-headers-strategy: none`, `TrustedProxyProperties` (`APP_TRUSTED_PROXY_CIDRS` mặc định rỗng = chỉ tin remote peer), `TrustedProxyConfig`, `IpAddressUtils` (parser thuần Java không tra DNS + chuẩn hóa IPv6 RFC 5952), `IpCidrRange` (chặn `/0`), `TrustedProxyClientIpResolver` (bóc tách right-to-left cho `X-Forwarded-For` / `Forwarded` / `X-Real-IP`, chống duplicate/oversized/malformed header, fallback an toàn về `remoteAddr`), tích hợp vào `AuthController.extractMetadata` và giới hạn test Hikari pool ở `application-test.yml`; đã nghiệm thu với 34 Surefire XML reports đạt **`131/131` tests PASS** (`.\mvnw.cmd clean verify`) trên `cookly_test`, chưa cần migration DB mới. |
| **WP04-E2.2: PostgreSQL Distributed Rate Limiting Foundation (`COMPLETED`)** | Flyway `V5__init_rate_limit_schema.sql` (`rate_limit_buckets` `NUMERIC(18,6)` + indexes cleanup `expires_at`), `RateLimitProperties` (`APP_RATE_LIMIT_ENABLED=false`, `RATE_LIMIT_HMAC_SECRET` >= 256-bit tách biệt `JWT_SECRET`/`CSRF_SECRET`/`APP_BOOTSTRAP_ADMIN_*`), `RateLimitConfig`, `HmacRateLimitKeyGenerator`, `RateLimitPolicy`/`RateLimitBucket`/`RateLimitDecision`/`RateLimitOperation`/`RateLimitServiceImpl`, `PostgresRateLimitStore` (PG 18 atomic `ON CONFLICT DO UPDATE RETURNING OLD.*, NEW.*`, đồng hồ `statement_timestamp()`, giao dịch `REQUIRES_NEW`, bảo toàn `last_refilled_at` & `blocked_until` khi denied, fail-closed `503` vs fail-open không lộ PII) theo `ADR-024` & `ADR-025`; đã nghiệm thu **`143/143` tests PASS** across 37 Surefire XML reports (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-E2.3: Authentication Endpoint Policies & Enforcement (`COMPLETED`)** | Externalize 22 policy trong `RateLimitProperties.Policies` + `application.yml`, mở rộng `RateLimitOperation.REFRESH` (`FAIL_CLOSED`) & `RateLimitScope.IP_EMAIL`, `PostgresRateLimitStore.consumeAll` khóa dòng theo thứ tự từ điển (0 deadlock, rollback token tạm trừ khi có bucket bị vượt, chỉ persist cooldown khi denied), `AuthRateLimitGuard` gắn toàn bộ 11 auth endpoints ở `AuthController` (cặp `IP + IP_EMAIL` kèm non-blocking `EMAIL` abuse signal chống DoS khóa nạn nhân & chống enumeration), `TooManyRequestsException` -> HTTP `429` + `Retry-After` + `Cache-Control: no-store` + CORS `exposedHeaders`, OpenAPI `429` docs (`ADR-026`); đã nghiệm thu **`158/158` tests PASS** across 39 Surefire XML reports (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-E2.4: Abuse Protection, Cleanup & Security Regression (`COMPLETED`)** | *Phụ thuộc `WP04-E2.3`.* `RateLimitCleanupSchedulingConfig` (`@EnableScheduling` cô lập), `RateLimitCleanupScheduler` (chống flood log DB outage theo `failureLogCooldownSeconds`), `RateLimitCleanupServiceImpl` (`cleanExpiredBuckets`), `PostgresRateLimitStore.cleanupExpiredBatch` (`pg_try_advisory_xact_lock`, `SET LOCAL lock_timeout`, CTE `ctid + ORDER BY expires_at ASC LIMIT :batchSize FOR UPDATE SKIP LOCKED` dùng `idx_rate_limit_buckets_expires_at` trên `statement_timestamp()`), `RateLimitServiceImpl.tryAcquireAbuseAlertWindow` (PostgreSQL `ALERT_*` TTL gate chống log flood cho `EMAIL_SIGNAL`), low-cardinality Micrometer counters (`cookly.auth.rate_limit.*`) cô lập lỗi telemetry, và khắc phục audit `consumeAll` bằng `persistCooldownsOnly` (`ADR-027`); đã nghiệm thu **`168/168` tests PASS** across 41 Surefire XML reports (`.\mvnw.cmd clean verify`) trên `cookly_test`. |
| **WP04-F: Authentication Finalization & API Verification (`COMPLETED`)** | Kiểm toán toàn bộ **12 Authentication business endpoints** (`11` `POST` + `GET /me`), **`GET /api/v1/auth/csrf`** (CSRF bootstrap endpoint riêng) & Admin RBAC (`/actuator/info`, `/api/v1/admin/**`), khắc phục `PasswordPolicyValidator` cho `/register` (`WEAK_PASSWORD`), chuẩn hóa `CsrfController` OpenAPI tag & kiểm chứng spec `429`, hoàn tất Postman Collection v1 (`docs/postman/Cookly_Auth_API.postman_collection.json`, `Cookly_Local_Dev.postman_environment.json` phi-secret, `README.md` — **đã kiểm chứng contract tự động qua `PostmanCollectionContractUnitTest`, chưa chạy Newman / Postman Runner thực tế**), và kiểm thử E2E cả 10 workflows Web/Mobile/OAuth/RBAC/Rate Limit (`AuthEndToEndWorkflowIntegrationTest`); đã nghiệm thu **`173/173` tests PASS** across 43 Surefire XML reports (`.\mvnw.cmd clean verify`) trên `cookly_test` *(SMTP & Google OAuth mới kiểm thử bằng mock SMTP & offline RSA 2048-bit keypair, chưa test credentials thật)*. |
