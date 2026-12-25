# Cookly Backend (`backend/`)

> **Trạng thái:** `COMPLETED` cho phạm vi **Batch 02 – Backend Foundation & Recipe Core** (**`WP01`–`WP08`** `COMPLETED` — Đã nghiệm thu với **`373/373`** tests PASS across `90` Surefire XML reports; **Batch 03–09** giữ `NOT_STARTED`).

---

## 1. Vai trò trong hệ sinh thái

`backend/` là **Single Source of Truth** về nghiệp vụ, xác thực và dữ liệu cho toàn bộ hệ sinh thái Cookly. Cả **Website (`web/`)** (bao gồm Admin Dashboard) và **Mobile App (`mobile/`)** đều giao tiếp qua cùng một bộ REST API tại đây.

---

## 2. Phiên bản & Công nghệ đã scaffold (Step 2)

- **Java & Build:** Java `21.0.11 LTS`, Maven `3.9.11`
- **Framework:** Spring Boot `4.2.1`
  - `spring-boot-starter-webmvc` (Multipart limit `6MB` file / `8MB` request / `256KB` threshold; ứng dụng chặn ảnh ở `5MB`)
  - `spring-boot-starter-security` (stateless foundation config)
  - `spring-boot-starter-data-jpa` & Hibernate
  - `spring-boot-starter-flyway` & `flyway-database-postgresql` (`V1`–`V6` đã kích hoạt trên `cookly_test` cùng `ddl-auto=validate`; `cookly_db` giữ `V1`–`V3`)
  - `spring-boot-starter-validation`
  - `spring-boot-starter-mail` (SMTP delivery cho Email Verification ở `WP04-C1` & Password Reset ở `WP04-C2`)
  - `spring-boot-starter-actuator`
  - `postgresql` JDBC driver
  - `jjwt-api`, `jjwt-impl`, `jjwt-jackson` (`0.13.0` — JWT HS256 core)
  - `com.google.api-client:google-api-client` (`2.9.3` — `GoogleIdTokenVerifier` + `GsonFactory`, không xung đột Jackson 3 của Spring Boot `4.2.1`)
  - `com.cloudinary:cloudinary-http5` (`2.8.0` — Cloudinary HTTP5 SDK qua Apache HttpClient 5 với `secure=true`, `CLOUDINARY_FOLDER_MODE=FIXED|DYNAMIC` và timeout kết nối/đọc tách biệt `WP07-B`/`WP07-C`)
  - `com.twelvemonkeys.imageio:imageio-webp` (`3.15.3` — Pure-Java WebP ImageIO decoder phục vụ kiểm chứng bitstream `VP8`/`VP8L`/`VP8X` không dùng native JNI/libwebp ở `WP07-C`)
  - `springdoc-openapi-starter-webmvc-ui` `3.3.0`

---

## 3. Cấu trúc Source Code hiện tại (`src/main/java/com/cookly`)

- `CooklyBackendApplication.java` – Application entry point
- `common/` – `AuditableEntity`, `BaseEntity`, `ApiResponse`, `PageMeta`, `ErrorResponse`, `HealthStatusResponse`, `NormalizationUtils` (gồm bỏ dấu tiếng Việt `đ`/`Đ`, sinh slug, chuẩn hóa code/search/URL/SQL LIKE, chặn HTML/script input), `PaginationUtils`, `PostgresConstraintUtils`, `BusinessException` (`BadRequestException`, `UnauthorizedException`, `ForbiddenException`, `DuplicateResourceException`, `ConflictException`, `ResourceNotFoundException`, `UnprocessableEntityException`, `TooManyRequestsException`, `ServiceUnavailableException`), `GlobalExceptionHandler`, `HealthController` (`GET /api/v1/health`)
- `config/` – `SecurityConfig` (stateless `SecurityFilterChain` + `CookieCsrfValidationFilter` + `JwtAuthenticationFilter` + JSON `401`/`403` + khóa chặt `/api/v1/media/**` & `/api/v1/admin/**` + `BCryptPasswordEncoder`), `CorsConfig` (`JsonErrorCorsProcessor`, chặn `*`, hỗ trợ `X-CSRF-TOKEN`/`X-Client-Platform`, expose `Retry-After`), `OpenApiConfig` (`bearerAuth` HTTP Bearer JWT + `OperationCustomizer`/`OpenApiCustomizer` phân tách Public/Cookie/Protected/`ROLE_ADMIN` + tài liệu `429 RATE_LIMIT_EXCEEDED` kể cả `POST /api/v1/media/images`), `MailConfig` (fail-fast `APP_MAIL_ENABLED` + `APP_FRONTEND_URL` validation), `GoogleOAuthConfig` (`GooglePublicKeysManager`, `GoogleIdTokenVerifier`, startup validation cho `APP_OAUTH_GOOGLE_ENABLED`/`GOOGLE_CLIENT_IDS`), `CloudinaryConfig` (fail-fast validation cho `APP_MEDIA_*`/`CLOUDINARY_*` gồm `CLOUDINARY_FOLDER_MODE` & `APP_MEDIA_CLEANUP_*`, `PoolingHttpClientConnectionManager` connect/read timeout tách biệt & `Cloudinary` bean khi `app.media.enabled=true`), `AdminBootstrapConfig` (fail-fast validation cho `APP_BOOTSTRAP_ADMIN_*`), `TrustedProxyConfig` (fail-fast validation cho `APP_TRUSTED_PROXY_CIDRS` với `server.forward-headers-strategy: none`), `RateLimitConfig` (fail-fast validation cho `APP_RATE_LIMIT_ENABLED` / `RATE_LIMIT_HMAC_SECRET` / 27 endpoint policies [22 Auth + 3 Recipe + 2 Media] / cleanup & alert-suppression bounds), `RateLimitCleanupSchedulingConfig` (`@EnableScheduling` cô lập khi rate-limit cleanup bật), `MediaCleanupSchedulingConfig` (`@EnableScheduling` cô lập khi media cleanup bật), `JpaAuditingConfig`, `JwtConfig` (`Clock`, JWT & CSRF & cookie startup validation, tắt servlet auto-registration cho các filter)
- `auth/` – Entities/Enums (`AuthProvider`, `DevicePlatform`, `VerificationTokenType`, `UserAuthIdentity`, `RefreshToken`, `AuthVerificationToken`), Repositories (`UserAuthIdentityRepository`, `RefreshTokenRepository`, `AuthVerificationTokenRepository`), Bootstrap (`AdminBootstrapOutcome`, `AdminBootstrapResult`, `BootstrapLockExecutor`, `PostgresBootstrapLockExecutor`, `AdminBootstrapService`, `AdminBootstrapRunner`), Rate Limiting (`RateLimitScope`, `RateLimitFailureMode`, `RateLimitOperation`, `RateLimitPolicy`, `RateLimitBucket`, `RateLimitBucketRequest`, `RateLimitCheckTarget`, `RateLimitDecision`, `RateLimitStoreException`, `RateLimitKeyGenerator`, `HmacRateLimitKeyGenerator`, `RateLimitStore`, `PostgresRateLimitStore`, `RateLimitService`, `RateLimitServiceImpl`, `AuthRateLimitGuard`, `RateLimitCleanupOutcome`, `RateLimitCleanupResult`, `RateLimitCleanupBatchResult`, `RateLimitCleanupService`, `RateLimitCleanupServiceImpl`, `RateLimitCleanupScheduler`), Services (`RefreshTokenService`, `AuthService`, `EmailService`/`SmtpEmailService`, `VerificationTokenService`, `GoogleTokenVerifierService`, `GoogleOAuthAccountService`, `VerifiedGoogleUser`), Controllers (`CsrfController`, `AuthController`), DTOs (`RegisterRequest`, `LoginRequest`, `GoogleLoginRequest`, `RefreshTokenRequest`, `LogoutRequest`, `AuthResponse`, `LogoutAllResponse`, `VerifyEmailRequest`, `ResendVerificationRequest`, `EmailVerificationResponse`, `ForgotPasswordRequest`, `ResetPasswordRequest`, `ChangePasswordRequest`, `CsrfTokenResponse`), Security (`JwtProperties`, `CsrfProperties`, `AuthCookieProperties`, `AuthVerificationProperties`, `CooklyMailProperties`, `GoogleOAuthProperties`, `AdminBootstrapProperties`, `TrustedProxyProperties`, `RateLimitProperties`, `IpAddressUtils`, `IpCidrRange`, `ClientIpResolutionResult`, `ClientIpResolver`, `TrustedProxyClientIpResolver`, `AccessTokenClaims`, `JwtService`, `TokenHashUtils`, `PasswordPolicyValidator`, `SecurityCookieUtils`, `CooklyUserPrincipal`, `CooklyUserDetailsService`, `JwtAuthenticationFilter`, `CsrfTokenService`, `OriginAllowlistValidator`, `CookieCsrfValidationFilter`, `SecurityErrorResponseWriter`, `CooklyAuthenticationEntryPoint`, `CooklyAccessDeniedHandler`)
- `user/` – `RoleName`, `UserStatus`, `Role`, `User`, `UserRoleId`, `UserRole`, Repositories, DTOs (`CreateUserRequest`, `UpdateUserProfileRequest`, `UserResponse`, `UserSummaryResponse`), `UserMapper`, `UserService`, `UserMediaActorAuthorizationAdapter` *(triển khai `MediaActorAuthorizationPort` theo chiều `user -> media`)*
- `category/` *(WP05-A..C + WP06-C + WP07-D)* – `Category`, `CategoryRepository` (gồm `FOR UPDATE` & `FOR SHARE`), `CategorySpecifications`, `CategoryDeletionGuard` SPI, DTOs, `CategoryMapper`, `CategoryService`/`CategoryServiceImpl` (claim/keep/release `CATEGORY_IMAGE`), `CategoryMediaAssetReferenceChecker`, `CategoryPublicController`, `CategoryAdminController`
- `ingredient/` *(WP05-A..C + WP06-C + WP07-D)* – `IngredientGroup`, `Ingredient` (`JSONB allowed_units`), `IngredientRepository` (native `pg_trgm`, `FOR UPDATE` & ordered `FOR SHARE`), `IngredientSpecifications`, `IngredientDeletionGuard` SPI, DTOs, `IngredientMapper`, `IngredientService`/`IngredientServiceImpl` (khóa batch theo ascending UUID, claim/keep/release `INGREDIENT_IMAGE`), `IngredientMediaAssetReferenceChecker`, `IngredientPublicController`, `IngredientAdminController`
- `recipe/` *(WP06-B..E + WP07-D)* – `RecipeDifficulty`, `RecipeStatus`, `RecipeSourceType`, `RecipeImageType`, Entities (`Recipe`, `RecipeIngredient`, `CookingStep`, `RecipeImage`, unidirectional `RecipeNutrition`, `Tag`, `RecipeTagId`, `RecipeTag`), Repositories (`RecipeRepository`, `RecipeIngredientRepository`, `CookingStepRepository`, `RecipeImageRepository`, `RecipeNutritionRepository`, `TagRepository`, `RecipeTagRepository`, `RecipeSpecifications` kèm `pg_trgm`), DTOs (`CreateRecipeRequest`, `UpdateRecipeRequest`, `RejectRecipeRequest`, `RecipeSummaryResponse`, `RecipeDetailResponse`, `CookingModeResponse`, `RecipeSearchCriteria`, `SmartIngredientSearchRequest`, `SmartIngredientSearchResult`, nested DTOs), `RecipeMapper`, Security (`RecipeRateLimitGuard`), Services/Guards (`TagCreationService` `REQUIRES_NEW`, `TagService`, `RecipeCategoryDeletionGuard`, `RecipeIngredientDeletionGuard`, `RecipeMediaAssetReferenceChecker`, `RecipeService`/`RecipeServiceImpl` tích hợp claim/keep/release `RECIPE_IMAGE`), Controllers (`RecipePublicController`, `RecipeController`, `RecipeAdminController`)
- `media/` *(WP07-B + WP07-C + WP07-D)* – Config (`CloudinaryFolderMode`, `MediaProperties`), Entities/Enums (`MediaAssetScope`, `MediaAssetStatus`, `MediaAsset` mapped tới `V6 media_assets`), Repository (`MediaAssetRepository` kèm `PESSIMISTIC_WRITE` & native `FOR UPDATE`/`FOR UPDATE SKIP LOCKED`), Storage Provider (`MediaStorageProvider`, `CloudinaryMediaStorageProvider` hỗ trợ `FIXED`/`DYNAMIC` + `fl_force_strip`, `DisabledMediaStorageProvider`, `MediaUploadResult`, `MediaDeleteResult`, `MediaStorageErrorKind`, `MediaStorageException`, `MediaPublicIdMismatchException`), Validation (`DetectedImageFormat`, `ValidatedImage`, `ImageValidationException`, `ImageMetadataStripper`, `ImageValidationService`), DTOs (`MediaUploadResponse`), Services (`MediaActorAuthorizationPort`, `MediaAssetReferenceChecker` SPI, `ClaimedMediaAsset`, `ResolvedCatalogImage`, `MediaAssetCleanupRequestedEvent`, `MediaMismatchRecoveryDetails`, `MediaAssetStateService` `REQUIRES_NEW`, `MediaService`/`MediaServiceImpl`, `MediaAssetBindingService`/`MediaAssetBindingServiceImpl` `MANDATORY`, `MediaCleanupCycleResult`, `MediaAssetLifecycleStateService` `REQUIRES_NEW`, `MediaAssetLifecycleService`/`MediaAssetLifecycleServiceImpl` `NOT_SUPPORTED`, `MediaAssetCleanupEventListener` `AFTER_COMMIT`, `MediaCleanupScheduler`), Security (`MediaRateLimitGuard`), Controller (`MediaController`)
- Domain module placeholders (`package-info.java`): `interaction`, `community`, `planner`, `notification`, `admin`, `recipeimport`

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

Endpoints nền tảng (`WP01`, `WP04-A3.2`) & **12 Authentication Business Endpoints (`11` `POST` + `GET /me`)**:
- `GET http://localhost:8080/api/v1/health` *(Public System Health)*
- `GET http://localhost:8080/api/v1/auth/csrf` *(CSRF Bootstrap Endpoint riêng — Public Web Signed Double-Submit CSRF)*
- `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `POST /api/v1/auth/refresh` *(Public / Web Cookie + CSRF hoặc Mobile Body)*
- `POST /api/v1/auth/oauth/google` *(Public Google ID Token Login `WP04-D` — cấu hình qua `APP_OAUTH_GOOGLE_ENABLED` và `GOOGLE_CLIENT_IDS` Web/iOS/Android; Web dùng Cookie + `PRE_AUTH`->`AUTH_SESSION` CSRF, Mobile trả JSON body)*
- `POST /api/v1/auth/email/verify`, `POST /api/v1/auth/email/resend` *(Public Email Verification `WP04-C1`)*
- `POST /api/v1/auth/password/forgot`, `POST /api/v1/auth/password/reset` *(Public Password Reset `WP04-C2`)*
- `POST /api/v1/auth/password/change` *(Bearer JWT Authenticated + Web CSRF nếu mang cookie `WP04-C2`)*
- `POST /api/v1/auth/logout`, `POST /api/v1/auth/logout-all`, `GET /api/v1/auth/me` *(Bearer JWT Authenticated)*
- `GET /api/v1/categories`, `GET /api/v1/categories/{slug}`, `GET /api/v1/ingredients` *(Public Discovery & Vietnamese `pg_trgm` Autocomplete `WP05-B` — `GUEST`)*
- `/api/v1/admin/categories/**`, `/api/v1/admin/ingredients/**` *(Admin Category & Ingredient CRUD `WP05-C` — `ROLE_ADMIN`: `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `PATCH /{id}/status`, `DELETE /{id}`)*
- `GET /api/v1/recipes`, `GET /api/v1/recipes/{slugOrId}`, `GET /api/v1/recipes/{id}/cooking-mode`, `POST /api/v1/recipes/search/smart-ingredients` *(Public Recipe Discovery, Cooking Mode & Smart Search `WP06-E` — `GUEST`)*
- `POST /api/v1/recipes`, `PUT /api/v1/recipes/{id}`, `POST /api/v1/recipes/{id}/submit-review`, `DELETE /api/v1/recipes/{id}` *(Authenticated USER Recipe Authoring & Owner Lifecycle `WP06-E`)*
- `/api/v1/admin/recipes/**` *(Admin Recipe Management & Moderation `WP06-E` — `ROLE_ADMIN`: `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `PATCH /{id}/publish`, `PATCH /{id}/reject`, `DELETE /{id}`)*
- `POST /api/v1/media/images`, `DELETE /api/v1/media/images/staged/{assetId}` *(Authenticated Media Validation, Durable Staging & Staged Discard `WP07-C` — `USER` chỉ `RECIPE_IMAGE`, `ADMIN` cả 3 scope; rate limit `USER` + `IP`)*
- `GET http://localhost:8080/actuator/health` *(Public)*, `GET http://localhost:8080/actuator/info` *(Admin `ROLE_ADMIN`)*
- `GET http://localhost:8080/swagger-ui.html` *(Swagger UI hỗ trợ `Authorize` Bearer JWT cho Protected API; không đại diện cho Web Cookie + CSRF)*
- `GET http://localhost:8080/v3/api-docs` *(OpenAPI 3 JSON)*

Cấu hình Distributed Rate Limiting & Scheduled Cleanup (`WP04-E2.2`, `WP04-E2.3`, `WP04-E2.4`):
- Khi bật `APP_RATE_LIMIT_ENABLED=true`, bắt buộc cấp `RATE_LIMIT_HMAC_SECRET` dạng Base64 tối thiểu 32 bytes (256-bit), tách biệt hoàn toàn với `JWT_SECRET`, `CSRF_SECRET`, `APP_BOOTSTRAP_ADMIN_SECRET` và `APP_BOOTSTRAP_ADMIN_EXPECTED_SECRET`.
- Toàn bộ 22 cấu hình policy cho 11 POST auth endpoints cộng với 3 policy cho Recipe (`recipe-smart-search-ip`, `recipe-write-user`, `recipe-write-ip` — `WP06-E`, `ADR-029`) và 2 policy cho Media (`media-upload-user`, `media-upload-ip` — `WP07-C`, `ADR-030`, cấu hình tham chiếu qua `APP_MEDIA_RATE_LIMIT_*`, không phải SLA production) nằm tập trung dưới `app.security.rate-limit.policies.*` trong `application.yml`; vượt ngưỡng trả HTTP `429 RATE_LIMIT_EXCEEDED` kèm header `Retry-After`.
- Cleanup định kỳ (`APP_RATE_LIMIT_CLEANUP_ENABLED=true`, chu kỳ `APP_RATE_LIMIT_CLEANUP_INTERVAL_MS=60000`, `APP_RATE_LIMIT_CLEANUP_BATCH_SIZE=500`, `APP_RATE_LIMIT_CLEANUP_MAX_BATCHES_PER_RUN=1`, `APP_RATE_LIMIT_CLEANUP_LOCK_TIMEOUT_MS=1000`, `APP_RATE_LIMIT_CLEANUP_FAILURE_LOG_COOLDOWN_SECONDS=300`) dùng PostgreSQL `pg_try_advisory_xact_lock` + `ctid` + `FOR UPDATE SKIP LOCKED`; cửa sổ triệt tiêu log cảnh báo phân tán dùng `APP_RATE_LIMIT_ABUSE_ALERT_SUPPRESSION_SECONDS=300`.
- **Postman Backend Collection (13 folders, 67 requests):** Import [Cookly_Auth_API.postman_collection.json](../docs/postman/Cookly_Auth_API.postman_collection.json) và [Cookly_Local_Dev.postman_environment.json](../docs/postman/Cookly_Local_Dev.postman_environment.json) theo hướng dẫn tại [docs/postman/README.md](../docs/postman/README.md) *(bao phủ Auth `01`–`08`, Catalog `09`, 15 Recipe APIs `10`–`12` và Media Upload & Staged Cleanup `13`; đã kiểm chứng contract tự động qua `PostmanCollectionContractUnitTest`, chưa chạy Newman CLI thực tế)*.
- **Production Profile Overlay (`on-profile: prod | production`, `ADR-032`):** Profile mặc định vẫn là `dev` (chạy offline `localhost:5433/cookly_db`); khi kích hoạt `prod` hoặc `production` trong `application.yml`, hệ thống loại bỏ fallback `DB_HOST=localhost`/`DB_NAME=cookly_db`/`DB_USERNAME=cookly`/mật khẩu rỗng, đặt CORS allowlist mặc định rỗng (`CORS_ALLOWED_ORIGINS:`) và tắt `/v3/api-docs` + `/swagger-ui.html` mặc định (`SPRINGDOC_*_ENABLED=false`).
- **Media Storage & Cleanup (`WP07-B`–`WP07-D`):** Mặc định `APP_MEDIA_ENABLED=false` giúp backend khởi động sạch không cần Cloudinary credentials; khi bật `APP_MEDIA_ENABLED=true`, bắt buộc cấp `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` (không chứa marker placeholder; `test-only` chỉ hợp lệ ở profile `test`) và chỉ định tường minh `CLOUDINARY_FOLDER_MODE=FIXED|DYNAMIC`, đồng thời giữ `APP_MEDIA_UPLOAD_LEASE_SECONDS >= CLOUDINARY_CONNECT_TIMEOUT_SECONDS + CLOUDINARY_READ_TIMEOUT_SECONDS + 30` và `APP_MEDIA_CLEANUP_SCHEDULER_LEASE_SECONDS >= CLOUDINARY_CONNECT_TIMEOUT_SECONDS + CLOUDINARY_READ_TIMEOUT_SECONDS + 30`. Upload qua `POST /api/v1/media/images` dùng pure-Java `imageio-webp:3.15.3` kiểm chứng đầy đủ JPEG/PNG/static WebP, gỡ bỏ EXIF/GPS/IPTC/XMP ở cả `ImageMetadataStripper` và Cloudinary `"transformation": "fl_force_strip"` (`ADR-030`). Gắn/nhả ảnh qua `MediaAssetBindingService` (`Propagation.MANDATORY`), đánh thức `AFTER_COMMIT` (`APP_MEDIA_CLEANUP_TRIGGER_AFTER_COMMIT=true`) và worker `MediaCleanupScheduler` (`APP_MEDIA_CLEANUP_*`, `pg_try_advisory_xact_lock` + `FOR UPDATE SKIP LOCKED`) bảo vệ tham chiếu chéo `MediaAssetReferenceChecker`.

---

## 5. Operational / Production Readiness Checklist (`WP08` — Chưa deploy)

Trước khi phát hành lên môi trường Production, cần xác nhận đầy đủ 15 mục sau:

1. **PostgreSQL Backup & Restore:** Thiết lập backup tự động trước migration/deploy và diễn tập quy trình restore (*chưa diễn tập thực tế trong Batch 02*).
2. **Flyway Migration Pre-Check:** Xác nhận database Production đã kiểm chứng migration `V1`–`V6` theo thứ tự (`validate-on-migrate: true`, `ddl-auto: validate`, `baseline-on-migrate: false`); không dùng `clean`/`repair` tùy tiện.
3. **JWT / CSRF / Rate-Limit Secrets:** Cấp `JWT_SECRET`, `CSRF_SECRET` và `RATE_LIMIT_HMAC_SECRET` Base64 >= 32 bytes (256-bit), **độc lập nhau hoàn toàn**, không chứa marker placeholder hoặc `test-only`.
4. **First Admin Bootstrap:** Cấp thông số mạnh (`>= 12` ký tự kèm ký tự đặc biệt + `APP_BOOTSTRAP_ADMIN_SECRET`/`EXPECTED_SECRET`) cho lần khởi tạo ADMIN đầu tiên, sau đó bắt buộc đặt lại `APP_BOOTSTRAP_ADMIN_ENABLED=false`.
5. **Cloudinary Credentials & Folder Mode:** Cấp `CLOUDINARY_CLOUD_NAME`, `CLOUDINARY_API_KEY`, `CLOUDINARY_API_SECRET` thật, `CLOUDINARY_ROOT_FOLDER` riêng (không dùng `cookly/dev` hay `cookly/test`) và cấu hình đúng `CLOUDINARY_FOLDER_MODE=FIXED|DYNAMIC`.
6. **`APP_MEDIA_ENABLED`:** Đặt `true` nếu bật tính năng upload ảnh qua Backend; nếu tắt (`false`), mọi endpoint upload trả `503 MEDIA_STORAGE_DISABLED`.
7. **`APP_MEDIA_STRICT_ASSET_VERIFICATION`:** Bắt buộc `true` trong `prod`/`production` để ghi đè hoàn toàn URL từ client bằng `MediaAsset.secure_url` đã xác thực (fail-fast `IllegalStateException` nếu `false`).
8. **`APP_MEDIA_CLEANUP_ENABLED`:** Bắt buộc `true` trong `prod`/`production` khi `APP_MEDIA_ENABLED=true` để bảo đảm thu gom `UPLOAD_PENDING`, `STAGED` hết hạn và `DELETE_PENDING` (fail-fast `IllegalStateException` nếu `false`).
9. **Cleanup Scheduler Lease Timeout:** Đảm bảo `APP_MEDIA_UPLOAD_LEASE_SECONDS` và `APP_MEDIA_CLEANUP_SCHEDULER_LEASE_SECONDS >= CLOUDINARY_CONNECT_TIMEOUT_SECONDS + CLOUDINARY_READ_TIMEOUT_SECONDS + 30` (tối thiểu `70s` với default `10+30+30`).
10. **Trusted Proxy CIDRs:** Cấu hình `APP_TRUSTED_PROXY_CIDRS` đúng dải IP ingress/load-balancer thực tế (`server.forward-headers-strategy: none`, chặn `/0`).
11. **CORS Origins:** Cấu hình tường minh `CORS_ALLOWED_ORIGINS` sang domain HTTPS thật (overlay Production đặt rỗng mặc định, không fallback `http://localhost:3000`, cấm `*`).
12. **HTTPS & Secure Cookies:** Giữ `AUTH_COOKIE_SECURE=true`, `CLOUDINARY_SECURE=true`, `APP_FRONTEND_URL` trỏ HTTPS thật, và cookie prefix `__Host-cookly_sid` / `__Host-cookly_csrf_token` (`Path=/`).
13. **Rate Limiting & External Edge Protection:** Giữ `APP_RATE_LIMIT_ENABLED=true`, rà soát lại 27 policy dưới `app.security.rate-limit.policies.*` theo SLA traffic thực tế (ngưỡng hiện tại chỉ là tham chiếu), kết hợp CDN/WAF ở tầng mạng.
14. **Health Check, Swagger & Logging:** Chỉ mở public `/api/v1/health` và `/actuator/health`, khóa `/actuator/info` bằng `ROLE_ADMIN`, giữ tắt `/v3/api-docs` & `/swagger-ui.html` (mặc định tắt trong `prod`/`production`), kiểm tra log aggregation không ghi token/secret.
15. **Rollback & Recovery Procedure:** Lưu quy trình rollback ứng dụng (rollback image JAR trước, không `DROP`/`TRUNCATE` DB), cách kiểm tra và xử lý thủ công các bản ghi `media_assets` ở trạng thái `DELETE_FAILED`, và chạy smoke test trước khi mở traffic.

> **Các hạng mục chưa xác thực trên môi trường live (Known Limitations):** Kết nối **live Cloudinary upload/destroy**, chạy **Newman CLI E2E**, **triển khai Production thực tế**, và **diễn tập backup/restore PostgreSQL** chưa được thực thi trong phạm vi môi trường local/test Batch 02 (dữ liệu Cloudinary được kiểm thử qua Mockito `MediaStorageProvider`).
