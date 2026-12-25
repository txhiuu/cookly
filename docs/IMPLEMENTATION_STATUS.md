# IMPLEMENTATION STATUS – COOKLY

> **Cập nhật lần cuối:** 2026-12-25  
> **Giai đoạn hiện tại:** `BATCH 02 – Backend Foundation & Recipe Core` (`IN_PROGRESS`)

---

## 1. Quy ước trạng thái

| Trạng thái | Ý nghĩa |
| :--- | :--- |
| `NOT_STARTED` | Chưa bắt đầu hoặc chưa hoàn tất nghiệm thu để chuyển trạng thái triển khai. |
| `IN_PROGRESS` | Đang thực hiện triển khai mã nguồn/tài liệu theo phạm vi Batch/WP. |
| `IN_REVIEW` | Đã hoàn thành phạm vi phát triển, đang kiểm thử và rà soát nghiệm thu. |
| `COMPLETED` | Đã hoàn thành 100% deliverables và vượt qua điều kiện nghiệm thu. |
| `BLOCKED` | Tạm dừng do vướng phụ thuộc hoặc cần quyết định bổ sung. |

> **Nguyên tắc kỷ luật dự án:**  
> - **BATCH 01** đã nghiệm thu (`COMPLETED`).  
> - **BATCH 02** đang ở trạng thái `IN_PROGRESS`, triển khai tuần tự từng Work Package (`WP01` – `WP08`).  
> - **BATCH 03 – BATCH 09** giữ nguyên `NOT_STARTED`.  
> - **Tuyệt đối không đánh dấu hoàn thành** bất kỳ tính năng hay WP nào chưa kiểm chứng thực tế.

---

## 2. Chi tiết trạng thái BATCH 01 (Đã nghiệm thu)

| Step | Tên Step | Trạng thái | Ghi chú |
| :--- | :--- | :---: | :--- |
| **Step 1** | Project Foundation & Documentation | `COMPLETED` | Hoàn tất cấu trúc Monorepo, `.gitignore`, module READMEs và bộ 10 tài liệu nền tảng trong `docs/`. |
| **Step 2** | Project Scaffold & Environment Setup | `COMPLETED` | Đã scaffold `backend/` (Spring Boot 4.2.1), `web/` (Next.js 16.5.3), `compose.yaml` (`postgres:18-alpine`), `.env.example`; toàn bộ build, tests, Docker PostgreSQL health check và kết nối sống đều pass. |

---

## 3. Chi tiết trạng thái BATCH 02 (Work Packages WP01 – WP08)

| WP | Tên Work Package | Trạng thái | Ghi chú |
| :--- | :--- | :---: | :--- |
| **WP01** | Backend Architecture Review | `COMPLETED` | Đã kiểm tra cấu trúc package, dependencies, `application*.yml`, `SecurityConfig`, `CorsConfig`, `GlobalExceptionHandler`, `ApiResponse`/`PageMeta`, PostgreSQL connection, rà soát lệch chuẩn & lập kế hoạch Flyway cho WP02. |
| **WP02** | Database & Flyway Foundation | `COMPLETED` | Đã tinh chỉnh thiết kế (UUID PK, `user_auth_identities`, token rotation self-FK, partial unique index soft-delete, `cooking_step_id` FK), tạo `V1`–`V3`, bật `flyway.enabled=true` & `ddl-auto=validate`, kiểm chứng đầy đủ trên `cookly_wp02_test` và `cookly_db`. |
| **WP03** | Common & User Foundation | `COMPLETED` | Đã nghiệm thu Common Foundation (`BaseEntity`, `AuditableEntity`, `JpaAuditingConfig`, `GlobalExceptionHandler`), `User`/`Role`/`UserRole`, Repositories, DTOs/Mapper, `UserService` và pass `20/20` tests trên `cookly_test`. |
| **WP04** | Authentication & Authorization | `IN_PROGRESS` | **`WP04-A1`–`WP04-A3.3`**, **`WP04-B`**, **`WP04-C1`**, **`WP04-C2`**, **`WP04-D`**, **`WP04-E1`**, **`WP04-E2.1`** (*Trusted Proxy Resolution & Client IP Security*) `COMPLETED`; **`WP04-E2.2`**, **`WP04-E2.3`**, **`WP04-E2.4`** (`E2.1 -> E2.2 -> E2.3 -> E2.4`) và **`WP04-F`** giữ trạng thái `NOT_STARTED`. |
| **WP05** | Category & Ingredient Management | `NOT_STARTED` | Chờ hoàn tất WP04. |
| **WP06** | Recipe Core | `NOT_STARTED` | Chờ hoàn tất WP05. |
| **WP07** | Cloudinary Integration | `NOT_STARTED` | Chờ hoàn tất WP06. |
| **WP08** | Testing & Documentation | `NOT_STARTED` | Chờ hoàn tất WP07. |

---

## 4. Trạng thái tổng thể theo 9 Batch

| Batch | Tên Batch | Trạng thái | Ghi chú |
| :--- | :--- | :---: | :--- |
| **BATCH 01** | Project Foundation & System Design | `COMPLETED` | Đã nghiệm thu Step 1 và Step 2. |
| **BATCH 02** | Backend Foundation & Recipe Core | `IN_PROGRESS` | Hoàn thành `WP01`–`WP03` (`COMPLETED`); `WP04` đang `IN_PROGRESS` (**Step 1**, **`WP04-A1`–`WP04-A3.3`**, **`WP04-B`**, **`WP04-C1`**, **`WP04-C2`**, **`WP04-D`**, **`WP04-E1`**, **`WP04-E2.1` `COMPLETED`**; **`WP04-E2.2`**, **`WP04-E2.3`**, **`WP04-E2.4`** và **`WP04-F` `NOT_STARTED`**); `WP05`–`WP08` ở trạng thái `NOT_STARTED`. |
| **BATCH 03** | Web Frontend – Core Platform | `NOT_STARTED` | Chờ hoàn tất Batch 02. |
| **BATCH 04** | Admin Dashboard & Excel Import | `NOT_STARTED` | Chờ hoàn tất Batch 03. |
| **BATCH 05** | Web Advanced Features | `NOT_STARTED` | Chờ hoàn tất Batch 04. |
| **BATCH 06** | Web Release & Mobile Preparation | `NOT_STARTED` | Chờ hoàn tất Batch 05. |
| **BATCH 07** | Mobile App – Core Development | `NOT_STARTED` | Chờ hoàn tất Batch 06. |
| **BATCH 08** | Mobile App – Advanced Features | `NOT_STARTED` | Chờ hoàn tất Batch 07. |
| **BATCH 09** | Final Testing & Production Release | `NOT_STARTED` | Chờ hoàn tất Batch 08. |

---

## 5. Trạng thái các thành phần Workspace

| Thư mục / Thành phần | Công nghệ đích (Đã chốt) | Trạng thái | Ghi chú hiện tại |
| :--- | :--- | :---: | :--- |
| `docs/` | Markdown Architecture & Specs | `IN_PROGRESS` | Đã tạo `AUTHENTICATION_ARCHITECTURE.md`, cập nhật `DATABASE_SCHEMA.md` (`V4`), `API_DOCUMENTATION.md`, `ARCHITECTURE_DECISIONS.md` (`ADR-014`–`ADR-024`), `IMPLEMENTATION_STATUS.md`, `README.md`, `backend/README.md` cho WP04 Step 1 & WP04-A1..E2.1. |
| `backend/` | Java 21 LTS + Spring Boot 4.2.1 + Maven 3.9.11 | `IN_PROGRESS` | Hoàn thành `WP01`–`WP03`, **`WP04-A1`–`WP04-A3.3`**, **`WP04-B`**, **`WP04-C1`**, **`WP04-C2`**, **`WP04-D`**, **`WP04-E1`**, **`WP04-E2.1`** (`COMPLETED` — pass **`131/131` tests** across 34 Surefire XML reports trong `.\mvnw.cmd clean verify`); **`WP04-E2.2`**, **`WP04-E2.3`**, **`WP04-E2.4`** & **`WP04-F`** `NOT_STARTED`. |
| `web/` | Next.js 16.5.3 + React 19.3.1 + TS + Tailwind 4.3.3 | `IN_PROGRESS` | Hoàn thành Batch 01 Step 2 scaffold; chưa mở Batch 03. |
| `compose.yaml` & `database/` | PostgreSQL 18 (`postgres:18-alpine`) + Docker Compose | `COMPLETED` | Container `cookly-postgres` chạy healthy trên cổng `5433`; đã xác thực Flyway `V1`–`V4` trên `cookly_test` (thêm `users.auth_version` ở `V4`). |
| `mobile/` | React Native + Expo + TypeScript | `NOT_STARTED` | Chỉ giữ `README.md` cho đến Batch 07. |

---

## 6. Bảng theo dõi chi tiết 23 chức năng nghiệp vụ

*(Chưa triển khai API/Entity nghiệp vụ ở WP02 — chỉ mới tạo nền tảng schema DB `V1`–`V4`)*

| STT | Chức năng | Backend API | Web / Admin UI | Mobile App | Trạng thái tổng |
| :-: | :--- | :---: | :---: | :---: | :---: |
| 01 | Authentication | `IN_PROGRESS` *(WP04-B Core + WP04-C1/C2 Email & Password + WP04-D Google OAuth + WP04-E1 Admin Bootstrap + WP04-E2.1 Trusted Proxy)* | `NOT_STARTED` | `NOT_STARTED` | `IN_PROGRESS` |
| 02 | User Management | `NOT_STARTED` | `NOT_STARTED` | N/A (Admin Web) | `NOT_STARTED` |
| 03 | Recipe Management | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 04 | Category Management | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` (Read) | `NOT_STARTED` |
| 05 | Ingredient Management | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` (Read) | `NOT_STARTED` |
| 06 | Cooking Steps | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 07 | Recipe Images | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 08 | Search & Filter | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 09 | Favorites | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 10 | Reviews | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 11 | Comments | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 12 | Community | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 13 | Smart Ingredient Search | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 14 | Meal Planner | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 15 | Shopping List | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 16 | Cooking Mode | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 17 | Cooking Timer | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 18 | Nutrition Information | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 19 | Notification | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 20 | User Profile | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` |
| 21 | Admin Dashboard | `NOT_STARTED` | `NOT_STARTED` | N/A (Admin Web) | `NOT_STARTED` |
| 22 | Excel / ZIP Recipe Import | `NOT_STARTED` | `NOT_STARTED` | N/A (Admin Web) | `NOT_STARTED` |
| 23 | Content Moderation | `NOT_STARTED` | `NOT_STARTED` | `NOT_STARTED` (Report) | `NOT_STARTED` |

---

## 7. Nhật ký mốc thực hiện

| Thời điểm | Sự kiện | Người/Hệ thống thực hiện |
| :--- | :--- | :--- |
| `2026-12-21` | Hoàn thành **Batch 01 – Step 1**: Khởi tạo cấu trúc thư mục Monorepo và bộ 10 tài liệu nền tảng trong `docs/`. | Senior Architect / Tech Lead |
| `2026-12-22` | Hoàn thành **Batch 01 – Step 2** & Nghiệm thu **BATCH 01**: Scaffold `backend/`, `web/`, `compose.yaml`, kiểm chứng Docker PostgreSQL 18 + Backend + Web chạy thông suốt. | Senior Architect / Tech Lead |
| `2026-12-22` | Hoàn thành **Batch 02 – WP01**: Rà soát toàn bộ kiến trúc Backend, cấu hình, bảo mật, exception, schema alignment và thiết kế kế hoạch Flyway migration cho WP02. | Senior Architect / Tech Lead |
| `2026-12-22` | Hoàn thành **Batch 02 – WP02**: Cập nhật `DATABASE_SCHEMA.md` & `ADR-013`, triển khai Flyway migrations `V1`–`V3` (15 bảng + seed roles `USER`, `ADMIN`), bật `ddl-auto=validate` & kiểm chứng toàn bộ constraints/indexes/PostgreSQL 18.7. | Senior Architect / Tech Lead |
| `2026-12-22` | Triển khai **Batch 02 – WP03**: Hoàn thành Common Foundation, `User`/`Role`/`UserRole`, Repositories, DTOs/Mapper, `UserService` và pass `20/20` unit & PostgreSQL integration tests (`cookly_test`); `WP03` giữ `IN_PROGRESS` chờ nghiệm thu. | Senior Architect / Tech Lead |
| `2026-12-22` | Nghiệm thu **Batch 02 – WP03** (`COMPLETED`) và hoàn thành **Batch 02 – WP04 Step 1**: Phân tích & thiết kế kiến trúc Authentication & Authorization (`AUTHENTICATION_ARCHITECTURE.md`, cập nhật 12 endpoints Auth trong `API_DOCUMENTATION.md`, bổ sung `ADR-014`–`ADR-016`); `WP04` ở trạng thái `IN_PROGRESS` chờ nghiệm thu trước khi lập trình. | Senior Architect / Tech Lead |
| `2026-12-22` | Nghiệm thu & hoàn thành **Batch 02 – WP04-A1 (`COMPLETED`)**: Xác nhận Docker PostgreSQL 18.7 (`cookly-postgres`) healthy, DB `cookly_test` sẵn sàng và chạy toàn bộ `.\mvnw.cmd clean verify` đạt **`29/29` tests PASS** (0 failures, 0 errors, 0 skipped), `cookly-backend-0.0.1-SNAPSHOT.jar` build thành công. | Senior Architect / Tech Lead |
| `2026-12-22` | Triển khai & nghiệm thu **Batch 02 – WP04-A2 (`COMPLETED`)**: Hoàn thành `CooklyUserPrincipal`, `CooklyUserDetailsService` (`@EntityGraph` không N+1), `JwtAuthenticationFilter` (đọc authorities từ PostgreSQL, clear `SecurityContext` & gắn `AUTH_FAILURE_*` attributes), tắt servlet auto-registration ở `JwtConfig`; đối chiếu 11 Surefire XML reports xác nhận **`40/40` tests PASS** (31 unit + 9 PostgreSQL integration trên `cookly_test`, 0 failures, 0 errors, 0 skipped). | Senior Architect / Tech Lead |
| `2026-12-22` | Triển khai **Batch 02 – WP04-A3.1 (`IN_PROGRESS` chờ nghiệm thu)**: Tích hợp `JwtAuthenticationFilter` vào `SecurityFilterChain`, tạo `SecurityErrorResponseWriter`, `CooklyAuthenticationEntryPoint` (`401`/`403` JSON), `CooklyAccessDeniedHandler` (`403` JSON), phân quyền chi tiết endpoint công khai/`authenticated`/`ADMIN`, cập nhật `CorsConfig` (`X-CSRF-TOKEN`, `X-Client-Platform`, chặn `*` với `allowCredentials=true`) và giữ ranh giới tạm chưa bật CSRF tới `WP04-A3.2`; pass **`49/49` tests** trong `.\mvnw.cmd clean verify` trên `cookly_test`. | Senior Architect / Tech Lead |
| `2026-12-22` | Nghiệm thu **WP04-A3.1 (`COMPLETED`)** và triển khai **Batch 02 – WP04-A3.2 (`IN_PROGRESS` chờ nghiệm thu)**: Tạo `GET /api/v1/auth/csrf` (`CsrfController`, `Cache-Control: no-store`, cookie `HttpOnly=true` Host-only), `AuthCookieProperties`, `CsrfTokenService`, `OriginAllowlistValidator`, `CookieCsrfValidationFilter`, `JsonErrorCorsProcessor` trong `CorsConfig`, bổ sung `ADR-018`; pass **`57/57` tests** across 15 Surefire reports trong `.\mvnw.cmd clean verify` trên `cookly_test`. | Senior Architect / Tech Lead |
| `2026-12-22` | Hoàn thành **WP04-A3.2 Security Review & Hardening (`COMPLETED`)**: Nâng cấp từ Double-Submit thường lên **Signed Double-Submit (HMAC-SHA256)** (`CsrfProperties` + `CSRF_SECRET` tách biệt `JWT_SECRET`), gắn session binding `PRE_AUTH`/`AUTH_SESSION` (`__Host-cookly_sid`), bắt buộc cookie prefix **`__Host-`** + `Path=/` + `Secure=true` cho Production (giữ `application-dev.yml` HTTP tách biệt), bổ sung `SecurityCookieUtils` từ chối duplicate cookie và chống parent-domain cookie injection, bổ sung `ADR-019`; toàn bộ 15 Surefire reports đạt **`61/61` tests PASS** trong `.\mvnw.cmd clean verify` trên `cookly_test`. | Senior Architect / Tech Lead |
| `2026-12-22` | Triển khai **Batch 02 – WP04-A3.3 (`IN_PROGRESS` chờ nghiệm thu)**: Cấu hình `bearerAuth` (`HTTP bearer JWT`) tại `OpenApiConfig` kèm `OperationCustomizer`/`OpenApiCustomizer` gắn Security Requirement theo từng operation (không gắn toàn cục lên public/cookie endpoints), bổ sung tài liệu OpenAPI cho `HealthController` & `CsrfController`, bổ sung `ADR-020`, rà soát kiến trúc bảo mật toàn WP04-A và pass toàn bộ **`64/64` tests** across 17 Surefire reports trong `.\mvnw.cmd clean verify` trên `cookly_test`. | Senior Architect / Tech Lead |
| `2026-12-22` | Nghiệm thu **WP04-A3.3 (`COMPLETED`)** và triển khai **Batch 02 – WP04-B (`IN_PROGRESS` chờ nghiệm thu)**: Triển khai `UserAuthIdentity`, `RefreshToken`, `AuthVerificationToken`, repositories (`PESSIMISTIC_WRITE`), `RefreshTokenService` (rotation, grace window `5s` trả `409 REFRESH_CONCURRENT_CONFLICT`, reuse family revocation với `noRollbackFor = BusinessException.class`), `AuthService` (BCrypt constant-time login guard, tải role từ DB) và `AuthController` (`register`, `login`, `refresh`, `logout`, `logout-all`, `me`) tích hợp `PRE_AUTH` -> `AUTH_SESSION` CSRF binding & Web/Mobile dual transport; toàn bộ 21 Surefire XML reports đạt **`77/77` tests PASS** trong `.\mvnw.cmd clean verify` trên `cookly_test`. | Senior Architect / Tech Lead |
| `2026-12-22` | Nghiệm thu **WP04-B (`COMPLETED`)** và triển khai **Batch 02 – WP04-C1 (`IN_PROGRESS` chờ nghiệm thu)**: Bổ sung `spring-boot-starter-mail`, `AuthVerificationProperties`, `CooklyMailProperties`, `MailConfig`, `EmailService`/`SmtpEmailService`, `VerificationTokenService` (`SHA-256`, single-use `PESSIMISTIC_WRITE`, cooldown `60s` giữ nguyên `200 OK` chống user enumeration, hủy token nếu SMTP lỗi), tích hợp `POST /api/v1/auth/email/verify` & `/email/resend` cùng kích hoạt gửi xác minh khi `register`; toàn bộ 24 Surefire XML reports đạt **`85/85` tests PASS** trong `.\mvnw.cmd clean verify` trên `cookly_test`; giữ `WP04-C2` (`NOT_STARTED`). | Senior Architect / Tech Lead |
| `2026-12-22` | Nghiệm thu **WP04-C1 (`COMPLETED`)** và triển khai **Batch 02 – WP04-C2 (`COMPLETED` – đã nghiệm thu)**: Thêm Flyway `V4__add_user_auth_version.sql` (`ADR-021`), nhúng/xác minh strict claim `auth_version` trong `JwtService` & `JwtAuthenticationFilter` (từ chối tức thời Access Token cũ `401 INVALID_ACCESS_TOKEN`), `PasswordPolicyValidator`, `ForgotPasswordRequest`/`ResetPasswordRequest`/`ChangePasswordRequest`, `EmailService.sendPasswordReset`, `POST /api/v1/auth/password/forgot`, `/password/reset` (single-use `PESSIMISTIC_WRITE`), `/password/change` (thu hồi toàn bộ `refresh_tokens`, chống giả mạo `userId`, xóa Web cookies `Max-Age=0`); toàn bộ 25 Surefire XML reports đạt **`94/94` tests PASS** trong `.\mvnw.cmd clean verify` trên `cookly_test`. | Senior Architect / Tech Lead |
| `2026-12-25` | Nghiệm thu **WP04-C2 (`COMPLETED`)** và triển khai **Batch 02 – WP04-D (`COMPLETED`)**: Tích hợp `google-api-client:2.9.3` (`GsonFactory` theo `ADR-022`), cấu hình `APP_OAUTH_GOOGLE_ENABLED`/`GOOGLE_CLIENT_IDS`/`GOOGLE_OAUTH_CLOCK_SKEW_SECONDS`, triển khai `GoogleTokenVerifierService` (`RS256` signature + `iss`/`aud`/`exp`/`iat`/`sub`/`email_verified=true`, fail-closed `503`), `GoogleOAuthAccountService` (`REQUIRES_NEW` + retry race `23505`, chống Pre-Account Hijacking `409 ACCOUNT_LINK_REQUIRES_VERIFICATION`), `POST /api/v1/auth/oauth/google` (Web Cookie + `PRE_AUTH`->`AUTH_SESSION` CSRF vs Mobile body, đồng bộ `auth_version` & DB roles); toàn bộ 28 Surefire XML reports đạt **`105/105` tests PASS** trong `.\mvnw.cmd clean verify` trên `cookly_test` (kiểm thử offline bằng RSA 2048-bit keypair, chưa kiểm thử với live Google OAuth credentials thật). | Senior Architect / Tech Lead |
| `2026-12-25` | Nghiệm thu **WP04-D (`COMPLETED`)** và triển khai **Batch 02 – WP04-E1 (`COMPLETED`)**: Tách rõ `WP04-E` thành **`WP04-E1` (First Admin Bootstrap)** và **`WP04-E2` (PostgreSQL Distributed Brute-Force Guard)** (`ADR-023`); triển khai `AdminBootstrapProperties` (`APP_BOOTSTRAP_ADMIN_*` mặc định tắt `false`, mật khẩu `>= 12` ký tự kèm ký tự đặc biệt qua `PasswordPolicyValidator`, chặn placeholder/`test-only`, hỗ trợ xác thực hằng thời gian `APP_BOOTSTRAP_ADMIN_SECRET` vs `APP_BOOTSTRAP_ADMIN_EXPECTED_SECRET`), `PostgresBootstrapLockExecutor` (`pg_advisory_xact_lock` tuần tự hóa đa instance), `AdminBootstrapServiceImpl` (`email_verified=true`, `USER`+`ADMIN`, `LOCAL` `UserAuthIdentity`, cấm tự động nâng quyền `USER` có sẵn, zero credential logs), `AdminBootstrapConfig`, `AdminBootstrapRunner`; toàn bộ 32 Surefire XML reports đạt **`123/123` tests PASS** trong `.\mvnw.cmd clean verify` trên `cookly_test`. | Senior Architect / Tech Lead |
| `2026-12-25` | Nghiệm thu **WP04-E1 (`COMPLETED`)**, thiết kế 4 sub-WP **`WP04-E2.1` → `WP04-E2.4`** (`ADR-024`) và triển khai & nghiệm thu **Batch 02 – WP04-E2.1 (`COMPLETED`)**: Giữ `server.forward-headers-strategy: none`, triển khai `TrustedProxyProperties` (`APP_TRUSTED_PROXY_CIDRS` rỗng mặc định = chỉ tin direct peer), `TrustedProxyConfig` fail-fast validate CIDR (chặn `/0`), `IpAddressUtils` parser thuần Java không tra DNS kèm chuẩn hóa IPv6 RFC 5952, `IpCidrRange`, `TrustedProxyClientIpResolver` (bóc tách right-to-left cho `X-Forwarded-For` / `Forwarded` / `X-Real-IP`, chống duplicate/oversized/malformed header & spoofing, fallback an toàn về `remoteAddr`), tích hợp vào `AuthController.extractMetadata` và cấu hình `application-test.yml` Hikari pool (`max=4`, `min-idle=1`) tránh cạn kết nối giữa các test context; toàn bộ 34 Surefire XML reports đạt **`131/131` tests PASS** trong `.\mvnw.cmd clean verify` trên `cookly_test`; giữ `WP04-E2.2`, `WP04-E2.3`, `WP04-E2.4` = `NOT_STARTED`. | Senior Architect / Tech Lead |
