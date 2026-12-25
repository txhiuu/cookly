# Cookly Backend (`backend/`)

> **Trạng thái:** `IN_PROGRESS` (**Batch 02 – WP01, WP02, WP03, WP04-A1..A3.3, WP04-B, WP04-C1, WP04-C2, WP04-D, WP04-E1, WP04-E2.1** `COMPLETED`; **WP04-E2.2**, **WP04-E2.3**, **WP04-E2.4** & **WP04-F+** `NOT_STARTED`).

---

## 1. Vai trò trong hệ sinh thái

`backend/` là **Single Source of Truth** về nghiệp vụ, xác thực và dữ liệu cho toàn bộ hệ sinh thái Cookly. Cả **Website (`web/`)** (bao gồm Admin Dashboard) và **Mobile App (`mobile/`)** đều giao tiếp qua cùng một bộ REST API tại đây.

---

## 2. Phiên bản & Công nghệ đã scaffold (Step 2)

- **Java & Build:** Java `21.0.11 LTS`, Maven `3.9.11`
- **Framework:** Spring Boot `4.2.1`
  - `spring-boot-starter-webmvc`
  - `spring-boot-starter-security` (stateless foundation config)
  - `spring-boot-starter-data-jpa` & Hibernate
  - `spring-boot-starter-flyway` & `flyway-database-postgresql` (`V1`–`V4` đã kích hoạt cùng `ddl-auto=validate`)
  - `spring-boot-starter-validation`
  - `spring-boot-starter-mail` (SMTP delivery cho Email Verification ở `WP04-C1` & Password Reset ở `WP04-C2`)
  - `spring-boot-starter-actuator`
  - `postgresql` JDBC driver
  - `jjwt-api`, `jjwt-impl`, `jjwt-jackson` (`0.13.0` — JWT HS256 core)
  - `com.google.api-client:google-api-client` (`2.9.3` — `GoogleIdTokenVerifier` + `GsonFactory`, không xung đột Jackson 3 của Spring Boot `4.2.1`)
  - `springdoc-openapi-starter-webmvc-ui` `3.3.0`

---

## 3. Cấu trúc Source Code hiện tại (`src/main/java/com/cookly`)

- `CooklyBackendApplication.java` – Application entry point
- `common/` – `AuditableEntity`, `BaseEntity`, `ApiResponse`, `PageMeta`, `ErrorResponse`, `HealthStatusResponse`, `NormalizationUtils`, `BusinessException` (`BadRequestException`, `UnauthorizedException`, `ForbiddenException`, `DuplicateResourceException`, `ConflictException`, `ResourceNotFoundException`, `ServiceUnavailableException`), `GlobalExceptionHandler`, `HealthController` (`GET /api/v1/health`)
- `config/` – `SecurityConfig` (stateless `SecurityFilterChain` + `CookieCsrfValidationFilter` + `JwtAuthenticationFilter` + JSON `401`/`403` + `BCryptPasswordEncoder`), `CorsConfig` (`JsonErrorCorsProcessor`, chặn `*`, hỗ trợ `X-CSRF-TOKEN`/`X-Client-Platform`), `OpenApiConfig` (`bearerAuth` HTTP Bearer JWT + `OperationCustomizer`/`OpenApiCustomizer` phân tách Public/Cookie/Protected/`ROLE_ADMIN`), `MailConfig` (fail-fast `APP_MAIL_ENABLED` + `APP_FRONTEND_URL` validation), `GoogleOAuthConfig` (`GooglePublicKeysManager`, `GoogleIdTokenVerifier`, startup validation cho `APP_OAUTH_GOOGLE_ENABLED`/`GOOGLE_CLIENT_IDS`), `AdminBootstrapConfig` (fail-fast validation cho `APP_BOOTSTRAP_ADMIN_*`), `TrustedProxyConfig` (fail-fast validation cho `APP_TRUSTED_PROXY_CIDRS` với `server.forward-headers-strategy: none`), `JpaAuditingConfig`, `JwtConfig` (`Clock`, JWT & CSRF & cookie startup validation, tắt servlet auto-registration cho các filter)
- `auth/` – Entities/Enums (`AuthProvider`, `DevicePlatform`, `VerificationTokenType`, `UserAuthIdentity`, `RefreshToken`, `AuthVerificationToken`), Repositories (`UserAuthIdentityRepository`, `RefreshTokenRepository`, `AuthVerificationTokenRepository`), Bootstrap (`AdminBootstrapOutcome`, `AdminBootstrapResult`, `BootstrapLockExecutor`, `PostgresBootstrapLockExecutor`, `AdminBootstrapService`, `AdminBootstrapRunner`), Services (`RefreshTokenService`, `AuthService`, `EmailService`/`SmtpEmailService`, `VerificationTokenService`, `GoogleTokenVerifierService`, `GoogleOAuthAccountService`, `VerifiedGoogleUser`), Controllers (`CsrfController`, `AuthController`), DTOs (`RegisterRequest`, `LoginRequest`, `GoogleLoginRequest`, `RefreshTokenRequest`, `LogoutRequest`, `AuthResponse`, `LogoutAllResponse`, `VerifyEmailRequest`, `ResendVerificationRequest`, `EmailVerificationResponse`, `ForgotPasswordRequest`, `ResetPasswordRequest`, `ChangePasswordRequest`, `CsrfTokenResponse`), Security (`JwtProperties`, `CsrfProperties`, `AuthCookieProperties`, `AuthVerificationProperties`, `CooklyMailProperties`, `GoogleOAuthProperties`, `AdminBootstrapProperties`, `TrustedProxyProperties`, `IpAddressUtils`, `IpCidrRange`, `ClientIpResolutionResult`, `ClientIpResolver`, `TrustedProxyClientIpResolver`, `AccessTokenClaims`, `JwtService`, `TokenHashUtils`, `PasswordPolicyValidator`, `SecurityCookieUtils`, `CooklyUserPrincipal`, `CooklyUserDetailsService`, `JwtAuthenticationFilter`, `CsrfTokenService`, `OriginAllowlistValidator`, `CookieCsrfValidationFilter`, `SecurityErrorResponseWriter`, `CooklyAuthenticationEntryPoint`, `CooklyAccessDeniedHandler`)
- `user/` – `RoleName`, `UserStatus`, `Role`, `User`, `UserRoleId`, `UserRole`, Repositories, DTOs (`CreateUserRequest`, `UpdateUserProfileRequest`, `UserResponse`, `UserSummaryResponse`), `UserMapper`, `UserService`
- Domain module placeholders (`package-info.java`): `category`, `ingredient`, `recipe`, `interaction`, `community`, `planner`, `notification`, `admin`, `recipeimport`, `media`

---

## 4. Lệnh chạy & kiểm thử

Đảm bảo đã cấu hình `.env` ở thư mục gốc (`cookly/.env`) và chạy PostgreSQL qua `docker compose up -d`:

```powershell
# Compile & chạy tests
mvn test

# Đóng gói JAR
mvn clean package

# Khởi chạy server development (profile dev mặc định)
mvn spring-boot:run
```

Endpoints nền tảng & Auth Core (`WP04-B`, `WP04-C`, `WP04-D`):
- `GET http://localhost:8080/api/v1/health` *(Public)*
- `GET http://localhost:8080/api/v1/auth/csrf` *(Public Web CSRF Bootstrap)*
- `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `POST /api/v1/auth/refresh` *(Public / Web Cookie + CSRF hoặc Mobile Body)*
- `POST /api/v1/auth/oauth/google` *(Public Google ID Token Login `WP04-D` — cấu hình qua `APP_OAUTH_GOOGLE_ENABLED` và `GOOGLE_CLIENT_IDS` Web/iOS/Android; Web dùng Cookie + `PRE_AUTH`->`AUTH_SESSION` CSRF, Mobile trả JSON body)*
- `POST /api/v1/auth/email/verify`, `POST /api/v1/auth/email/resend` *(Public Email Verification `WP04-C1`)*
- `POST /api/v1/auth/password/forgot`, `POST /api/v1/auth/password/reset` *(Public Password Reset `WP04-C2`)*
- `POST /api/v1/auth/password/change` *(Bearer JWT Authenticated + Web CSRF nếu mang cookie `WP04-C2`)*
- `POST /api/v1/auth/logout`, `POST /api/v1/auth/logout-all`, `GET /api/v1/auth/me` *(Bearer JWT Authenticated)*
- `GET http://localhost:8080/actuator/health` *(Public)*
- `GET http://localhost:8080/swagger-ui.html` *(Swagger UI hỗ trợ `Authorize` Bearer JWT cho Protected API; không đại diện cho Web Cookie + CSRF)*
- `GET http://localhost:8080/v3/api-docs` *(OpenAPI 3 JSON)*
