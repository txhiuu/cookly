# ARCHITECTURE DECISIONS (ADR) – COOKLY

Tài liệu này lưu trữ các **Architecture Decision Records (ADRs)** đã được thống nhất ngay từ giai đoạn khởi tạo **BATCH 01** làm kim chỉ nam cho toàn bộ quá trình triển khai từ Batch 02 đến Batch 09.

---

## ADR-001: Cấu trúc Monorepo cho toàn hệ sinh thái Cookly

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Cookly gồm Website (Next.js), Mobile App (Expo), Backend (Spring Boot), Database scripts/configs và bộ tài liệu kiến trúc liên kết chặt chẽ.
- **Quyết định:** Tổ chức toàn bộ dự án trong một Monorepo duy nhất `cookly/` gồm `docs/`, `backend/`, `web/`, `mobile/`, `database/`.
- **Lý do:**
  - Dễ đồng bộ API Contract, Schema và Design System giữa Web, Mobile và Backend.
  - Quản lý lộ trình 9 Batch và trạng thái triển khai tập trung tại một chỗ.
- **Hệ quả:** Cần cấu hình `.gitignore` chuẩn xác cho đa hệ sinh thái (Java/Maven + Node/Next.js + Expo + Docker/PostgreSQL) và tách rõ phạm vi build/deploy cho từng thư mục.

---

## ADR-002: Một Backend duy nhất theo kiến trúc Modular Monolith (Spring Boot)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Hệ thống phục vụ cả Website (kèm Admin Dashboard) và Mobile App (Android/iOS), đòi hỏi thống nhất quy tắc nghiệp vụ, dữ liệu công thức, xác thực và tài khoản người dùng.
- **Quyết định:** Xây dựng **duy nhất một Backend** sử dụng **Java + Spring Boot** theo kiến trúc **Modular Monolith** (chia module theo domain nghiệp vụ), không xây dựng hai Backend riêng và không tách Microservices ở giai đoạn này.
- **Lý do:**
  - Loại bỏ trùng lặp logic nghiệp vụ giữa Web và Mobile.
  - Đảm bảo tính toàn vẹn giao dịch ACID (đặc biệt với quy trình ZIP Import nhiều bảng và Meal Planner → Shopping List).
  - Ranh giới module rõ ràng (`auth`, `recipe`, `planner`, `recipeimport`, `admin`, `media`...) giúp code sạch, dễ kiểm thử JUnit/Mockito và sẵn sàng tách service về sau nếu quy mô tăng vọt.
- **Hệ quả:** Bắt buộc giữ kỷ luật không tạo phụ thuộc vòng giữa các module và giao tiếp qua Service interface.

---

## ADR-003: PostgreSQL làm Database duy nhất & Flyway quản lý Schema Migration

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Dữ liệu của Cookly có cấu trúc quan hệ chặt chẽ (công thức – nguyên liệu – bước nấu – dinh dưỡng – đánh giá – kế hoạch bữa ăn – lịch sử import) và cần truy vấn lọc/tìm kiếm thông minh.
- **Quyết định:** Dùng **PostgreSQL** làm cơ sở dữ liệu duy nhất kết hợp **Spring Data JPA / Hibernate** và **Flyway** cho versioned SQL migrations.
- **Lý do:**
  - PostgreSQL mạnh về tính toàn vẹn khóa ngoại, `JSONB` (lưu chi tiết preview/error của Import Batch), indexing tìm kiếm và giao dịch đáng tin cậy.
  - Flyway đảm bảo schema đồng nhất hoàn toàn giữa môi trường local Docker Compose, staging và production.
- **Hệ quả:** Không dùng auto-DDL (`ddl-auto=update`) trên môi trường chính; mọi thay đổi bảng phải có migration script kèm rollback/kiểm tra cẩn thận.

---

## ADR-004: Next.js App Router cho Website & Tích hợp Admin Dashboard

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Website vừa cần trải nghiệm tạp chí ẩm thực chuẩn SEO cho khách vãng lai (`GUEST`), vừa cần vùng tương tác cá nhân (`USER`) và hệ thống quản trị (`ADMIN`).
- **Quyết định:** Sử dụng **Next.js (App Router), React, TypeScript, Tailwind CSS, TanStack Query, Axios, React Hook Form, Zod**; tích hợp **Admin Dashboard** ngay trong ứng dụng Web (phân tách route `/admin/*` và bảo vệ bằng phân quyền `ADMIN`).
- **Lý do:**
  - Next.js App Router hỗ trợ tốt cả SSR/SEO cho trang công thức công khai lẫn CSR giàu tương tác cho trang quản trị và Meal Planner.
  - Tích hợp Admin Dashboard vào cùng ứng dụng Next.js giúp tái sử dụng design tokens, Axios client, Zod schemas và giảm chi phí bảo trì một frontend thứ ba.
- **Hệ quả:** Cần tách rõ layout, middleware/route guard và code-splitting giữa phần Public Editorial và phần Admin Dashboard.

---

## ADR-005: React Native + Expo cho Mobile App (Personal Cooking Assistant)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Cookly cần ứng dụng di động trên Android và iOS tối ưu cho trải nghiệm trong gian bếp (Cooking Mode, Timer, Shopping List, Push Notification).
- **Quyết định:** Sử dụng **React Native, Expo, TypeScript, Expo Router, Zustand, TanStack Query, Axios, React Hook Form, Zod, Expo Notifications, Expo SecureStore**.
- **Lý do:**
  - Chia sẻ tư duy TypeScript, TanStack Query, Axios, React Hook Form và Zod với đội Web.
  - Expo Router giúp cấu trúc màn hình nhất quán; SecureStore bảo mật JWT cấp hệ điều hành; Expo Notifications hỗ trợ đẩy thông báo mượt mà; Zustand gọn nhẹ cho state tức thời như Cooking Timer và bước nấu đang mở.
- **Hệ quả:** Chỉ khởi tạo Mobile App ở Batch 07 sau khi Backend và Website đã ổn định hợp đồng API.

---

## ADR-006: Chiến lược Xác thực Stateless JWT + Refresh Token & RBAC 3 vai trò

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Một tài khoản người dùng phải đăng nhập liền mạch trên cả Website và Mobile App với 3 vai trò `GUEST`, `USER`, `ADMIN`.
- **Quyết định:** Sử dụng **Spring Security + JWT Access Token** (ngắn hạn) kết hợp **Refresh Token** quản lý vòng đời trong PostgreSQL (`refresh_tokens`).
- **Lý do:**
  - Tương thích tự nhiên với cả Web Browser và Native Mobile Client (Bearer Token + Refresh flow).
  - Cho phép thu hồi phiên khi logout, đổi mật khẩu hoặc khóa tài khoản bởi Admin.
- **Hệ quả:** Client Web và Mobile đều phải cấu hình Axios interceptor xử lý `401` refresh token an toàn, tránh race condition khi nhiều request hết hạn cùng lúc.

---

## ADR-007: Quản lý hình ảnh tập trung qua Cloudinary

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Công thức nấu ăn đòi hỏi lượng ảnh lớn (ảnh bìa, thư viện ảnh, ảnh từng bước nấu) phục vụ cả Desktop màn hình lớn lẫn Mobile băng thông di động.
- **Quyết định:** Lưu trữ toàn bộ file ảnh trên **Cloudinary**, thực hiện upload qua tầng dịch vụ Backend (`media` module) và lưu `image_url` + `cloudinary_public_id` trong PostgreSQL.
- **Lý do:**
  - Giảm tải hoàn toàn việc lưu/serve file nhị phân khỏi Backend Server.
  - Tận dụng Cloudinary CDN và biến đổi kích thước/định dạng tự động cho Web Desktop vs Mobile.
  - Giữ `API Secret` an toàn ở phía Backend, đặc biệt trong luồng Import hàng loạt từ ZIP.
- **Hệ quả:** Cần xử lý đồng bộ sạch sẽ giữa Cloudinary và DB transaction khi thay thế/xóa ảnh trong quy trình cập nhật công thức.

---

## ADR-008: Cơ chế Import hàng loạt qua gói ZIP + Excel 4 Sheet & Cổng kiểm duyệt

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Đội ngũ nội dung cần nhập và cập nhật số lượng lớn công thức kèm nhiều ảnh minh họa một cách có kiểm soát và ít sai sót.
- **Quyết định:** Thiết kế gói `cookly_recipes_import.zip` chứa `cookly_recipes.xlsx` (4 sheet: `Recipes`, `Ingredients`, `CookingSteps`, `RecipeImages` liên kết bằng `recipe_code`) và thư mục `images/`. Áp dụng quy trình **2 pha (Preview → Confirm)** và luôn đưa dữ liệu import vào **`DRAFT` hoặc `PENDING_REVIEW`**.
- **Lý do:**
  - Pha Preview giúp Admin phát hiện toàn bộ lỗi thiếu ảnh, sai tham chiếu `recipe_code` hoặc công thức sắp bị ghi đè trước khi đẩy ảnh lên Cloudinary hay sửa DB.
  - Cấm tự động Publish bảo vệ chất lượng nội dung hiển thị trên nền tảng.
- **Hệ quả:** Backend cần thư viện đọc Excel (Apache POI ở Batch 04) và cơ chế lưu trữ tạm an toàn cho file Preview trước khi Admin Confirm.

---

## ADR-009: Lộ trình triển khai 9 Batch tuần tự theo chiến lược Web-First

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Dự án đa nền tảng có nhiều nghiệp vụ liên kết nhau; nếu làm dàn trải cùng lúc cả Web và Mobile sẽ dễ phát sinh sửa API liên tục và vỡ kiến trúc.
- **Quyết định:** Chia dự án thành **9 Batch tuần tự**, không nhảy Batch: hoàn thiện Backend → Web Core → Admin & Import → Web Advanced → Web Release & Mobile Prep → Mobile Core → Mobile Advanced → Final Release.
- **Lý do:**
  - Website và Admin Dashboard đóng vai trò kiểm chứng thực tế toàn bộ dữ liệu và quy trình vận hành trước khi Mobile tiêu thụ API.
  - Giảm rủi ro làm lại UI/API trên Mobile.
- **Hệ quả:** Tuân thủ nghiêm ngặt thứ tự Batch và điều kiện nghiệm thu trong `MASTER_ROADMAP.md` và `IMPLEMENTATION_STATUS.md`.

---

## ADR-010: Thiết kế trải nghiệm riêng theo thiết bị trên cùng một Brand System

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Bối cảnh dùng Cookly trên Desktop (lướt tạp chí, lên thực đơn, quản trị) khác hoàn toàn bối cảnh dùng điện thoại trong gian bếp (đứng nấu, tay ướt, đi chợ).
- **Quyết định:** Thống nhất tuyệt đối Brand **COOKLY**, tagline *"Mỗi ngày một món ngon"* và bảng 7 màu Warm Modern, nhưng tách biệt chiến lược UI/UX: **Editorial Food Experience** cho Web và **One-Handed Personal Cooking Assistant** cho Mobile.
- **Lý do:** Tối đa hóa tính hữu dụng thực tế trên từng nền tảng thay vì biến Mobile thành bản thu nhỏ gượng ép của Website.
- **Hệ quả:** Team frontend và mobile cần thiết kế component và luồng màn hình đặc thù dựa trên `DESIGN_SYSTEM.md`.

---

## ADR-011: Chốt phiên bản công nghệ LTS/Stable tại Batch 01 – Step 2

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Bước scaffold nền tảng yêu cầu chọn các phiên bản ổn định, tương thích lẫn nhau dựa trên môi trường máy phát triển thực tế và tài liệu phát hành chính thức.
- **Quyết định:**
  - **Java & Backend:** Java `21.0.11 LTS` + Spring Boot `4.2.1` + Springdoc OpenAPI `3.3.0` + Maven `3.9.11` (dùng starter chuẩn Spring Boot 4.x: `spring-boot-starter-webmvc`, `spring-boot-starter-flyway`, `flyway-database-postgresql`).
  - **Web Frontend:** Node.js `v24.14.0` (LTS) + npm `11.21.0` + Next.js `16.5.3` + React `19.3.1` + TypeScript `^5` + Tailwind CSS `4.3.3` + `@tanstack/react-query ^5.108.9` + `axios ^1.22.0`.
  - **Database Container:** `postgres:18-alpine`.
- **Lý do:**
  - Java 21 LTS và Node.js 24 LTS trùng khớp trực tiếp với toolchain sẵn có trên máy phát triển, đảm bảo hỗ trợ dài hạn.
  - Spring Boot `4.2.1` là bản ổn định mặc định trên Spring Initializr tương thích đầy đủ Java 21, Hibernate 7, Flyway modular và Springdoc `3.3.0`.
  - Next.js `16.5.3` kết hợp React `19.3.1` và Tailwind CSS `4.3.3` là bản phát hành ổn định hiện hành với App Router và Turbopack mặc định.
  - `postgres:18-alpine` đồng nhất thế hệ PostgreSQL 18 với môi trường host và nằm trong chu kỳ hỗ trợ 5 năm của PostgreSQL.
- **Hệ quả:** Các tính năng cài đặt ở Batch 02–06 sẽ giữ ổn định trên bộ phiên bản nền tảng này; `mobile/` vẫn giữ nguyên chưa chốt version Expo SDK cho đến Batch 07.

---

## ADR-012: Đặt Docker Compose ở Root Monorepo & Cấu hình PostgreSQL 18 an toàn

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Môi trường phát triển cục bộ có sẵn dịch vụ PostgreSQL chạy trên cổng `5432`, đồng thời PostgreSQL 18 Docker image đã thay đổi đường dẫn volume chuẩn từ `/var/lib/postgresql/data` sang `/var/lib/postgresql`.
- **Quyết định:**
  - Đặt file `compose.yaml` tại thư mục gốc `cookly/` cùng `.env.example`.
  - Sử dụng `postgres:18-alpine`, mount named volume `cookly_postgres_data:/var/lib/postgresql`, bắt buộc truyền `POSTGRES_PASSWORD` qua biến môi trường (không hardcode), cấu hình `pg_isready` healthcheck và `restart: unless-stopped`.
  - Hỗ trợ tùy biến cổng qua `${POSTGRES_PORT:-5433}:5432` (mặc định `5433`).
- **Lý do:**
  - Tránh xung đột trực tiếp với dịch vụ PostgreSQL cục bộ đang chiếm cổng `5432` nhưng vẫn cho phép lập trình viên đổi sang `5432` qua `.env`.
  - Tuân thủ đúng breaking change về `PGDATA` của `postgres:18` Docker image.
- **Hệ quả:** Cấu hình datasource mặc định của Spring Boot (`application.yml`) đọc `DB_PORT` (mặc định `5433`) từ môi trường hoặc file `.env` tại thư mục gốc thông qua `spring.config.import`.

---

## ADR-013: Tinh chỉnh kiến trúc Schema PostgreSQL (Batch 02 – WP02)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Khi chuẩn hóa thiết kế cơ sở dữ liệu sang Flyway SQL migrations thực tế ở Batch 02, cần đảm bảo tính toàn vẹn dữ liệu đa phương thức xác thực, vòng đời Refresh Token rotation, xóa mềm không gây kẹt unique constraint, và liên kết an toàn giữa ảnh bước nấu với bước nấu.
- **Quyết định:**
  1. Chuẩn hóa **UUID Primary Keys** (`UUID DEFAULT gen_random_uuid()`) trên toàn bộ bảng thực thể.
  2. Tách bảng **`roles`**, **`user_roles`**, **`user_auth_identities`**, và **`auth_verification_tokens`** thay vì gộp role và provider đơn lẻ vào `users`; cho phép `users.username` và `users.password_hash` nullable để sẵn sàng cho OAuth.
  3. Thiết kế `refresh_tokens` với `token_hash`, `token_family_id` và self-reference FK `replaced_by_token_id` (`ON DELETE SET NULL`) để hỗ trợ token rotation và phát hiện reuse.
  4. Dùng **Case-insensitive Unique Index** cho `users(LOWER(email))` và **Partial Unique Index** (`WHERE deleted_at IS NULL` / `WHERE username IS NOT NULL`) cho `users.username`, `categories` (`slug`, `name`, `code`), `ingredients` (`code`, `normalized_name`), và `recipes.slug`.
  5. Liên kết `recipe_images` tới `cooking_steps` qua `cooking_step_id` và composite FK `(cooking_step_id, recipe_id)` `ON DELETE CASCADE` kèm `CHECK` constraint bảo đảm chỉ ảnh loại `STEP` mới gắn bước nấu và bước đó phải thuộc đúng công thức.
  6. Dùng `NUMERIC(10,3)` cho định lượng nguyên liệu, `TIMESTAMPTZ` cho mọi mốc thời gian, `VARCHAR` + `CHECK` constraints cho status/enum, và chỉ định rõ `ON DELETE` trên toàn bộ khóa ngoại.
  7. Kích hoạt extension **`pg_trgm`** (`1.6`) sau khi kiểm chứng trực tiếp khả năng cài đặt và tương thích trên PostgreSQL `18.7` + Flyway `12.11.0`.
- **Lý do:** Đảm bảo schema an toàn tuyệt đối ở tầng cơ sở dữ liệu, sẵn sàng cho các tính năng Auth (OAuth/Rotation/Email verification), Category soft-delete và Recipe Core trước khi viết Entity/Repository.
- **Hệ quả:** Các bảng của Batch 04–08 khi bổ sung sau này phải sử dụng khóa ngoại `UUID` đồng bộ và tuân thủ các quy ước `TIMESTAMPTZ` / `CHECK` / `ON DELETE` trên; môi trường production dùng managed PostgreSQL cần bảo đảm quyền hoặc cài sẵn extension `pg_trgm`.

---

## ADR-014: Vận chuyển Refresh Token tách kênh (HttpOnly Cookie cho Web vs SecureStore Body cho Mobile) & Concurrent Rotation

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Web Browser đối mặt nguy cơ XSS với `localStorage` và CSRF với Cookie; trong khi React Native + Expo không sử dụng Cookie Jar trình duyệt mà dùng `Expo SecureStore`. Ngoài ra, các client hiện đại (TanStack Query) có thể bắn nhiều request `401` đồng thời.
- **Quyết định:**
  - Dùng chung một `AuthService` và một bảng `refresh_tokens` (chỉ lưu `SHA-256` hash của opaque 256-bit token, kèm `token_family_id` và `replaced_by_token_id`).
  - **Web:** Access Token giữ trong memory; Refresh Token đặt trong `HttpOnly` cookie (`Path=/api/v1/auth`, `Secure` trên HTTPS) bảo vệ bằng **Double-Submit Cookie (`X-CSRF-TOKEN`) + kiểm tra `Origin`**.
  - **Mobile:** Access Token giữ trong memory (Zustand); Refresh Token lưu trong `Expo SecureStore` và truyền qua JSON request/response body.
  - **Concurrency:** Backend khóa dòng `PESSIMISTIC_WRITE` khi xoay token; cho phép cửa sổ đồng thời ngắn (5 giây) trả `409 REFRESH_CONCURRENT_CONFLICT` không thu hồi family nếu token vừa mới được xoay hợp lệ, và thu hồi toàn bộ `token_family_id` nếu phát hiện tái sử dụng bất thường.
- **Lý do:** Đạt mức bảo mật cao nhất phù hợp từng nền tảng mà vẫn giữ duy nhất một cơ chế quản lý phiên ở Backend.
- **Hệ quả:** Client Web phải bật `withCredentials: true` và đính kèm `X-CSRF-TOKEN` khi gọi `/auth/refresh` hoặc `/auth/logout`; cả Web và Mobile đều dùng single-flight mutex ở Axios interceptor.

---

## ADR-015: Xác thực Google thống nhất bằng Google ID Token Verification & Chống Pre-Account Hijacking

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Cả Web và Mobile cần hỗ trợ đăng nhập Google trên cùng Backend mà không tin tưởng dữ liệu do client tự khai báo và tránh lỗi bảo mật chiếm quyền tài khoản chưa xác minh email.
- **Quyết định:**
  - Dùng chung một endpoint `POST /api/v1/auth/oauth/google` nhận `idToken` từ Google.
  - Backend dùng `GoogleIdTokenVerifier` xác minh chữ ký (JWKS), `iss`, `aud` (allowlist Web/iOS/Android Client IDs), `exp`, và bắt buộc `email_verified = true`.
  - Liên kết thông qua bảng `user_auth_identities(provider='GOOGLE', provider_user_id=sub)`. Nếu email đã tồn tại ở tài khoản `LOCAL`, chỉ tự động liên kết khi tài khoản `LOCAL` đó đã `email_verified = true`; nếu chưa xác minh email, từ chối với `409`.
- **Lý do:** Bảo vệ toàn vẹn danh tính người dùng trên cả hai nền tảng và ngăn chặn tấn công Pre-Account Hijacking.
- **Hệ quả:** Yêu cầu cấu hình `GOOGLE_CLIENT_IDS` qua biến môi trường; không giả lập thành công khi thiếu credentials.

---

## ADR-016: Khởi tạo tài khoản ADMIN đầu tiên bằng Environment-Gated Bootstrap (Không mật khẩu mặc định)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Flyway `V1` chỉ seed bảng `roles` (`USER`, `ADMIN`) và cấm tạo sẵn tài khoản Admin với mật khẩu mặc định trong SQL/code.
- **Quyết định:** Triển khai cơ chế bootstrap có điều kiện (`APP_BOOTSTRAP_ADMIN_ENABLED=false` mặc định). Khi vận hành lần đầu, quản trị viên truyền thông tin qua biến môi trường/secret manager và bật cờ một lần; hệ thống chỉ tạo Admin khi chưa có user nào giữ role `ADMIN`.
- **Lý do:** Loại bỏ hoàn toàn rủi ro lộ mật khẩu Admin mặc định trong repository.
- **Hệ quả:** Tài liệu vận hành phải hướng dẫn rõ quy trình bật/tắt cờ bootstrap khi khởi tạo môi trường mới.

---

## ADR-017: Mã hóa JWT Secret bằng Base64, Ghim Thuật Toán `HS256` và Chuẩn SHA-256 Hex cho Opaque Token (WP04-A1)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Khi triển khai JWT Token Core với JJWT `0.13.0` trên Spring Boot `4.2.1` (Java `21`), cần tránh sai lệch encoding của chuỗi secret giữa các môi trường, tránh lỗ hổng hạ cấp/hoán đổi thuật toán (`alg=none` hoặc dùng key >= 512 bit để ký `HS512`), và đồng bộ định dạng digest `refresh_tokens.token_hash`.
- **Quyết định:**
  1. `JWT_SECRET` bắt buộc là chuỗi **Base64** đại diện cho ít nhất `32 bytes` (`256 bits`) và được kiểm tra fail-fast khi khởi động ứng dụng (`JwtConfig` + `JwtProperties`), từ chối giá trị rỗng, Base64 sai định dạng, key yếu/entropy thấp, chuỗi placeholder (`change_me`, `default`...) và chặn key `test-only` ở mọi profile ngoài `test`.
  2. `JwtService` sử dụng JJWT `0.13.0` (`SecretKeySpec` với `HmacSHA256`), ghim chặt `HS256` cả khi ký (`.signWith(..., Jwts.SIG.HS256)`) lẫn khi kiểm tra header của JWS đã giải mã; mọi claim `roles` trong Access Token chỉ mang tính tham chiếu, quyền thực thi cuối cùng do `WP04-A2` tải trực tiếp từ PostgreSQL.
  3. `TokenHashUtils` sinh opaque token tối thiểu `32 bytes` bằng `SecureRandom`, encode `Base64URL` không padding, băm `SHA-256` thành chuỗi hex chữ thường `64` ký tự và đối chiếu an toàn hằng thời gian bằng `MessageDigest.isEqual`.
- **Lý do:** Loại bỏ rủi ro cấu hình yếu ở production, ngăn nhầm lẫn UTF-8 encoding, bảo toàn nguyên tắc zero raw token trong PostgreSQL và tương thích sạch với `VARCHAR(255)` ở schema `V1`.
- **Hệ quả:** Môi trường `dev` và `production` bắt buộc cấp biến `JWT_SECRET` hợp lệ (ví dụ sinh bằng `openssl rand -base64 32`); `application.yml` không giữ bất kỳ giá trị secret mặc định nào.

---

## ADR-018: CSRF Bootstrap qua JSON + `HttpOnly` Host-only Cookie & Strict Origin Validation (WP04-A3.2)

- **Trạng thái:** Đã chốt (Accepted) — *Bổ sung & tinh chỉnh `ADR-014`*
- **Bối cảnh:** Khi Website Next.js triển khai khác origin với Backend API (ví dụ `https://cookly.vn` gọi `https://api.cookly.vn`), JavaScript phía trình duyệt không thể dùng `document.cookie` để đọc cookie gắn trên domain API nếu cookie đặt `HttpOnly=false` hoặc khác domain, đồng thời việc tắt `HttpOnly` làm tăng rủi ro tiếp cận cookie từ script.
- **Quyết định:**
  1. Triển khai endpoint **`GET /api/v1/auth/csrf`** (`Cache-Control: no-store`, stateless không session/DB) trả token `256-bit` (`SecureRandom` + `Base64URL`) trong JSON response cho client từ CORS allowlist đọc được, đồng thời set cookie `cookly_csrf_token` với **`HttpOnly=true`**, **`Secure=true` mặc định trên Production**, **Host-only** (không set `Domain`), `Path=/api/v1/auth`.
  2. Triển khai `CookieCsrfValidationFilter` + `OriginAllowlistValidator` (so khớp chặt chẽ `scheme + host + effectivePort`, fallback `Referer` khi thiếu `Origin`, từ chối `null`/wildcard/prefix spoofing) trước `JwtAuthenticationFilter`, và chuẩn hóa phản hồi `403 ORIGIN_NOT_ALLOWED` ngay cả ở tầng `CorsFilter` thông qua `JsonErrorCorsProcessor`.
  3. Bảo vệ toàn bộ các request mang `cookly_refresh_token` hoặc phát hành/thu hồi Auth Cookie (`/login`, `/register`, `/refresh`, `/logout`, `/oauth/google`), miễn CSRF cho Native Mobile không cookie/không Origin (`X-Client-Platform: IOS|ANDROID`) và Bearer-only requests không mang Auth Cookie; từ chối bypass nếu request có Auth Cookie.
- **Lý do:** Đảm bảo cross-origin Next.js hoạt động mượt mà với cookie CSRF hoàn toàn `HttpOnly`, ngăn Login CSRF/Session CSRF và ngăn giả mạo `X-Client-Platform` trên trình duyệt.
- **Hệ quả:** Client Web phải gọi `GET /api/v1/auth/csrf` với `credentials: include` / `withCredentials: true` và gửi header `X-CSRF-TOKEN` cho mọi luồng auth cookie; không làm suy giảm mặc định `Secure=true` trong cấu hình nguồn.

---

## ADR-019: Signed Double-Submit CSRF (HMAC-SHA256), Session Binding & `__Host-` Cookie Prefix Hardening

- **Trạng thái:** Đã chốt (Accepted) — *Nâng cấp bảo mật cho `ADR-018`*
- **Bối cảnh:** Double-Submit CSRF không chữ ký (`cookie == header`) vẫn tồn tại rủi ro khi kẻ tấn công chèn được cookie qua sibling subdomain (Cookie Tossing / Parent-Domain Cookie Injection), chèn cookie trùng tên, hoặc ép phiên đăng nhập bằng token từ phiên khác (Login CSRF).
- **Quyết định:**
  1. **Signed Double-Submit (HMAC-SHA256):** Token CSRF sử dụng định dạng `v1.<ctx>.<iat>.<exp>.<nonce256>.<hmacSha256>`, ký qua `CSRF_SECRET` (`>= 256-bit` Base64, kiểm tra startup fail-fast tách biệt hoàn toàn với `JWT_SECRET` bằng `CsrfProperties` + `JwtConfig`), đối chiếu toàn bộ token và chữ ký hằng thời gian qua `MessageDigest.isEqual`.
  2. **Context & Session Binding không cần DB query:** Cookie `HttpOnly` `__Host-cookly_sid` mang định danh ổn định gắn vào HMAC: `PRE_AUTH` (`pre_<256-bit>`) cho `/login`, `/register`, `/oauth/google`; và `AUTH_SESSION` (`auth_<token_family_id>`) cho `/refresh`, `/logout`, cookie-based `/logout-all` và request mang `cookly_refresh_token` — bảo toàn tính hợp lệ qua Refresh Token Rotation (`RT_1 -> RT_2`) trong cùng session family nhưng chặn chéo phiên và chéo ngữ cảnh.
  3. **`__Host-` Prefix & Duplicate Rejection:** Production HTTPS (`application.yml`, xác thực bởi `AuthCookieProperties.validate(true)`) bắt buộc `__Host-cookly_csrf_token` và `__Host-cookly_sid` dùng `Secure=true`, `Path=/`, không `Domain`; profile Local HTTP `dev` (`application-dev.yml`) dùng cấu hình tách biệt `cookly_csrf_token`/`cookly_sid` (`Path=/api/v1/auth`, `Secure=false`). `SecurityCookieUtils` kiểm tra cả raw `Cookie` headers lẫn `HttpServletRequest.getCookies()` để từ chối `403` mọi request có cookie trùng tên và bỏ qua cookie không mang `__Host-`.
- **Lý do:** Đạt chuẩn phòng vệ OWASP Signed Double-Submit chống Cookie Tossing, Login CSRF và Session CSRF mà vẫn giữ nguyên kiến trúc stateless, không phát sinh truy vấn DB trong CSRF filter và không suy giảm Production HTTPS.
- **Hệ quả:** Cả `JWT_SECRET` và `CSRF_SECRET` (hai khóa 256-bit Base64 riêng biệt) đều bắt buộc trong biến môi trường khi chạy/triển khai ứng dụng.

---

## ADR-020: Per-Operation OpenAPI `bearerAuth` Security & Tách Ranh Giới Swagger UI với Web Cookie/CSRF (WP04-A3.3)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Khi kích hoạt Swagger Authorize để thử nghiệm Bearer JWT trong OpenAPI, việc gắn `SecurityRequirement` toàn cục lên toàn bộ đối tượng `OpenAPI` sẽ làm Swagger UI đánh dấu sai các endpoint công khai (`/api/v1/health`, `/api/v1/auth/csrf`, public Auth) là bắt buộc Bearer JWT, đồng thời gây hiểu nhầm rằng Bearer Authorize đại diện cho luồng bảo mật Cookie + CSRF phía Web.
- **Quyết định:**
  1. Định nghĩa `bearerAuth` (`type: http`, `scheme: bearer`, `bearerFormat: JWT`) trong `components.securitySchemes` tại `OpenApiConfig`, tuyệt đối **không** thêm `security` toàn cục lên root `OpenAPI` và không đưa `JWT_SECRET`/`CSRF_SECRET` hay controller giả vào đặc tả live.
  2. Triển khai `OperationCustomizer` và `OpenApiCustomizer` đồng bộ theo `SecurityConfig`: gắn `bearerAuth` và mô tả `401` (`403` cho `@PreAuthorize`/`/api/v1/admin/**` yêu cầu `ROLE_ADMIN`) cho đúng các endpoint cần Bearer JWT, giữ public endpoints (`@SecurityRequirements` rỗng hoặc thuộc public policy) không mang yêu cầu Bearer, và bổ sung ghi chú Web Cookie + Signed Double-Submit CSRF cho các auth endpoints sử dụng cookie.
- **Lý do:** Đặc tả OpenAPI (`/v3/api-docs`) và Swagger UI phản ánh trung thực kiến trúc Dual-Transport (Web HttpOnly Cookie + CSRF vs Bearer JWT) ngay cả khi mở rộng `AuthController` và Domain Controllers ở các WP/Batch tiếp theo.
- **Hệ quả:** Mọi controller mới từ `WP04-B` và `WP05+` tự động kế thừa chính sách phân loại security; các GET công khai mới dùng `@SecurityRequirements` rỗng (hoặc bổ sung vào allowlist công khai) để giữ sạch đặc tả.

---

## ADR-021: Vô Hiệu Hóa Access Token Tức Thời Qua `users.auth_version` Thay Cho `token_valid_after` (WP04-C2)

- **Trạng thái:** Đã chốt (Accepted) — *Bổ sung Migration `V4__add_user_auth_version.sql`*
- **Bối cảnh:** Khi người dùng thực hiện `POST /api/v1/auth/password/reset` hoặc `password/change`, việc thu hồi toàn bộ `refresh_tokens` chưa đủ vì JWT Access Token cũ còn hạn (tối đa 15 phút) của tài khoản vẫn đang `ACTIVE` vẫn qua được kiểm tra chữ ký và trạng thái user. Hai phương án đã được đánh giá: (1) thêm `users.token_valid_after TIMESTAMPTZ` so với claim `iat`, hoặc (2) thêm bộ đếm nguyên đơn điệu `users.auth_version BIGINT NOT NULL DEFAULT 0` kèm claim `auth_version` trong JWT.
- **Quyết định:**
  1. **Chọn Phương án 2 (`users.auth_version`):** Tạo Flyway migration **`V4__add_user_auth_version.sql`** thêm cột `auth_version BIGINT NOT NULL DEFAULT 0` (`CHECK (auth_version >= 0)`) trên bảng `users` (tuyệt đối không sửa `V1`–`V3`).
  2. `JwtService` gắn claim `auth_version` (`0L` mặc định cho user mới) vào mỗi Access Token `HS256`; chính sách tương thích nghiêm ngặt **từ chối** mọi JWT thiếu claim `auth_version`, âm, hoặc sai kiểu số nguyên (`401 INVALID_ACCESS_TOKEN`).
  3. `AuthServiceImpl` tăng `auth_version` (`+1`) trong cùng transaction cập nhật `password_hash` và thu hồi toàn bộ `refresh_tokens` ở cả `resetPassword` lẫn `changePassword`. Mọi lần `register`/`login`/`refresh` tiếp theo đều đọc `auth_version` trực tiếp từ `User` hiện tại trong PostgreSQL để cấp Access Token mới.
  4. `JwtAuthenticationFilter` vẫn truy vấn trạng thái sống & authorities từ PostgreSQL (`CooklyUserDetailsService.loadActiveUserById`, không bỏ qua `LOCKED`/`DISABLED` `403`) rồi đối chiếu `claims.authVersion() == principal.getAuthVersion()`, từ chối `401 INVALID_ACCESS_TOKEN` ngay ở request tiếp theo nếu lệch version.
- **Lý do từ chối Phương án 1 (`token_valid_after`):** Claim `iat` trong chuẩn JWT (`NumericDate`) có độ chính xác theo **giây** (`truncatedTo(ChronoUnit.SECONDS)`), trong khi `TIMESTAMPTZ` của PostgreSQL có độ chính xác micro giây (`sub-second`). Nếu người dùng đổi mật khẩu tại `12:00:00.750Z` rồi đăng nhập lại ngay tại `12:00:00.850Z` trong cùng một giây đồng hồ, Access Token mới có `iat = 12:00:00.000Z < token_valid_after` sẽ bị từ chối nhầm (hoặc buộc phải nới lỏng so sánh gây kẽ hở 1 giây). Bộ đếm `auth_version` hoàn toàn xác định (deterministic), không phụ thuộc sai số đồng hồ hay làm tròn giây.
- **Hệ quả:** Không cần thêm bảng blacklist token trong DB; mọi Access Token cũ phát hành trước khi đổi/đặt lại mật khẩu bị vô hiệu hóa tức thì ngay ở request kế tiếp mà Access Token mới sau khi đăng nhập lại có hiệu lực ngay lập tức.

---

## ADR-022: Tích Hợp `google-api-client` + `GsonFactory` (Tách Khỏi Jackson 3) & Giao Dịch `REQUIRES_NEW` Cho Google OAuth Concurrency (WP04-D)

- **Trạng thái:** Đã chốt (Accepted) — *Bổ sung triển khai thực tế cho `ADR-015`*
- **Bối cảnh:** Spring Boot `4.2.1` sử dụng Jackson 3 (`tools.jackson.*`), trong khi module `google-http-client-jackson2` của hệ sinh thái Google client gắn với Jackson 2 (`com.fasterxml.jackson.*`). Đồng thời, hai request Google OAuth đồng thời từ cùng một người dùng mới (`INSERT users` và `INSERT user_auth_identities`) trên PostgreSQL sẽ làm một thread đụng ràng buộc duy nhất `uq_users_email_lower` hoặc `uq_user_auth_identities_provider_uid` (`SQLState 23505`), khiến giao dịch PostgreSQL hiện tại chuyển sang trạng thái aborted (`25P02`) nếu không được cô lập giao dịch đúng cách.
- **Quyết định:**
  1. Sử dụng `com.google.api-client:google-api-client:2.9.3` kèm **`GsonFactory`** (`google-http-client-gson`) và `NetHttpTransport`, hoàn toàn độc lập với Jackson 3 của Spring Boot và không kéo thêm conflict Jackson 2.
  2. Tách bước xác minh chữ ký/JWKS (`GoogleIdTokenVerifierServiceImpl.verify`) chạy **ngoài** mọi database transaction (fail-closed `503 GOOGLE_OAUTH_NOT_CONFIGURED` / `GOOGLE_AUTH_UNAVAILABLE` khi tắt cấu hình hoặc lỗi I/O tải certs).
  3. Tách logic tìm/tạo/liên kết tài khoản sang bean `GoogleOAuthAccountServiceImpl` với `@Transactional(propagation = Propagation.REQUIRES_NEW)`. Nếu `AuthServiceImpl.loginWithGoogle` bắt được `DataIntegrityViolationException` do tranh chấp đồng thời, giao dịch `REQUIRES_NEW` thua cuộc đã rollback sạch; hệ thống retry **đúng 1 lần** để đọc lại `User` / `UserAuthIdentity` vừa được thread thắng cuộc commit, rồi mới mở transaction riêng phát hành Refresh Token + JWT Access Token mang `auth_version` live.
- **Lý do:** Giữ tương thích tuyệt đối với Spring Boot `4.2.1` + Java `21`, không giữ kết nối PostgreSQL khi xác minh mạng với Google, và bảo đảm đăng nhập Google đồng thời không tạo trùng `User` / `UserAuthIdentity` và không gây lỗi `500` do `25P02`.
- **Hệ quả:** Cấu hình Google Client IDs qua `APP_OAUTH_GOOGLE_ENABLED` và `GOOGLE_CLIENT_IDS`; schema `V1`–`V4` giữ nguyên không cần migration mới.

---

## ADR-023: Chia Nhỏ WP04-E (`E1`/`E2`), PostgreSQL Advisory Lock & Hardening First Admin Bootstrap (WP04-E1)

- **Trạng thái:** Đã chốt (Accepted) — *Cụ thể hóa `ADR-016` theo phạm vi `WP04-E1`*
- **Bối cảnh:** Trong `AUTHENTICATION_ARCHITECTURE.md`, `WP04-E` bao gồm hai phần khác biệt hoàn toàn về rủi ro và cơ chế: khởi tạo `ADMIN` đầu tiên (`First Admin Bootstrap`) và chống brute-force/rate limiting phân tán (`Brute-Force Guard`). Để giữ tách biệt rõ ràng và tránh thay đổi schema/bảo mật chồng chéo trong một lượt, `WP04-E` được tách thành **`WP04-E1` (First Admin Bootstrap)** và **`WP04-E2` (PostgreSQL Distributed Brute-Force Guard & Rate Limiting)**. Đồng thời, khi nhiều instance ứng dụng khởi động đồng thời với `APP_BOOTSTRAP_ADMIN_ENABLED=true`, việc kiểm tra `ADMIN` tồn tại chỉ bằng biến in-memory hoặc `COUNT(*)` không có khóa liên tiến trình có thể tạo điều kiện tranh chấp (race condition).
- **Quyết định:**
  1. **Không tạo HTTP endpoint bootstrap & không có tài khoản/mật khẩu mặc định:** `AdminBootstrapRunner` chỉ kích hoạt nội bộ khi `APP_BOOTSTRAP_ADMIN_ENABLED=true` (mặc định luôn `false`). Nếu đã tồn tại bất kỳ người dùng `ADMIN` chưa bị soft-delete nào (`deleted_at IS NULL`), bootstrap bỏ qua an toàn (`SKIPPED_ADMIN_ALREADY_EXISTS`).
  2. **Tuần tự hóa đa instance bằng PostgreSQL Transaction Advisory Lock:** `PostgresBootstrapLockExecutor` thực thi `SELECT pg_advisory_xact_lock(?)` trong giao dịch của `AdminBootstrapServiceImpl`, khiến các instance khởi động đồng thời xếp hàng ở tầng PostgreSQL và đọc snapshot `READ COMMITTED` mới nhất sau khi instance thắng cuộc đã commit; nhờ vậy chỉ tối đa một tài khoản `ADMIN` đầu tiên được tạo mà không cần sửa `V1`–`V4`.
  3. **Từ chối tự động nâng quyền `USER` có sẵn & siết chuẩn mật khẩu/secret:** `AdminBootstrapProperties` bắt buộc mật khẩu `ADMIN` tối thiểu 12 ký tự (hoa, thường, số, ký tự đặc biệt, chặn placeholder/dấu vết `test-only` ngoài profile `test`), hỗ trợ cổng xác thực hằng thời gian SHA-256 `APP_BOOTSTRAP_ADMIN_SECRET` / `APP_BOOTSTRAP_ADMIN_EXPECTED_SECRET` (`>= 32` ký tự), không bao giờ ghi raw secret/password/PII vào log hay exception, và nếu email bootstrap đã thuộc về một `USER` có sẵn thì từ chối fail-fast thay vì tự động nâng quyền.
- **Lý do:** Đảm bảo bootstrap an toàn đa instance trên kiến trúc Spring Boot Modular Monolith + PostgreSQL 18 hiện tại, phòng chống nâng quyền ngoài ý muốn và rò rỉ thông tin nhạy cảm khi khởi động.
- **Hệ quả:** Tài khoản `ADMIN` đầu tiên được cấp đầy đủ `USER` + `ADMIN` roles, `email_verified=true` và định danh `LOCAL`; `WP04-E2` sẽ bổ sung migration và lớp Rate Limiting/Brute-Force Guard độc lập ở bước tiếp theo.

---

## ADR-024: Cấu trúc 4 Sub-WP của WP04-E2, Trusted Proxy Resolution, PostgreSQL Token Bucket (`V5`) & Chính Sách Fail-Closed / Fail-Open

- **Trạng thái:** Đã chốt (Accepted) — *Khung kiến trúc cho toàn bộ `WP04-E2`; đã nghiệm thu `WP04-E2.1` (`COMPLETED`), `WP04-E2.2`–`E2.4` giữ `NOT_STARTED`*
- **Bối cảnh:** Để triển khai cơ chế chống brute-force và rate limiting phân tán dùng chung trên nhiều backend instance bằng PostgreSQL 18 hiện hữu (không thêm Redis ở giai đoạn này), hệ thống cần tách bạch ranh giới tin cậy IP proxy trước khi lưu bất kỳ bộ đếm IP/tài khoản nào, chọn đúng thuật toán rate limit ít tranh chấp, bảo vệ PII bằng HMAC và phân định hành vi fail-open/fail-closed theo rủi ro endpoint.
- **Quyết định:**
  1. **Chia `WP04-E2` thành 4 sub-WP tuần tự có phụ thuộc rõ ràng:**
     - **`WP04-E2.1` (Trusted Proxy Resolution & Client IP Security — `COMPLETED`):** Phân giải IP client thực xác thực qua `APP_TRUSTED_PROXY_CIDRS` và gắn vào metadata phiên (`ClientRequestMetadata`); không cần migration DB.
     - **`WP04-E2.2` (PostgreSQL Distributed Rate Limiting Foundation — phụ thuộc `E2.1`):** Tạo Flyway `V5__init_rate_limit_schema.sql`, cấu hình `RATE_LIMIT_HMAC_SECRET` (`>= 256-bit` tách biệt hoàn toàn khỏi `JWT_SECRET`/`CSRF_SECRET`), atomic upsert PostgreSQL Token Bucket và Failure Policy engine.
     - **`WP04-E2.3` (Authentication Endpoint Policies & Enforcement — phụ thuộc `E2.1`, `E2.2`):** Áp dụng chính sách đa bucket (IP, HMAC normalized email, user ID, token family) cho toàn bộ auth endpoints (`register`, `login`, `refresh`, `email/verify`, `email/resend`, `password/*`, `oauth/google`, `logout*`), phản hồi `429` + `Retry-After` chuẩn `ErrorResponse`, chống DoS khóa nạn nhân và không lộ User Enumeration / `LOCKED` / `DISABLED`.
     - **`WP04-E2.4` (Abuse Protection, Cleanup & Security Regression — phụ thuộc `E2.3`):** Job dọn dẹp phân tán theo lô có giới hạn (tránh `DELETE` lớn trong request path, khóa điều phối liên instance), rà soát index/execution plan và chạy full abuse/concurrency regression trên `cookly_test`.
  2. **Trusted Proxy & `server.forward-headers-strategy=none` (`WP04-E2.1`):**
     - Không bật `server.forward-headers-strategy=framework` vì `ForwardedHeaderFilter` ghi đè `HttpServletRequest.getRemoteAddr()` trước khi tầng bảo mật kiểm tra peer kết nối TCP thực tế và dễ tạo lỗ hổng giả mạo `X-Forwarded-For`/`X-Real-IP`.
     - Mặc định `APP_TRUSTED_PROXY_CIDRS` rỗng (= chế độ không tin proxy: luôn dùng `remoteAddr` và bỏ qua mọi forwarded header). Hỗ trợ IPv4/IPv6 CIDR chặt chẽ không tra DNS (`InetAddress.getByAddress`), chặn dải wildcard internet (`0.0.0.0/0`, `::/0`), chuẩn hóa IPv6 theo RFC 5952 để một địa chỉ IPv6 không bị tách nhiều bucket khác nhau.
     - Khi remote peer nằm trong `APP_TRUSTED_PROXY_CIDRS`, thực hiện bóc tách hop từ **phải sang trái (right-to-left)** lấy hop đầu tiên không thuộc chuỗi trusted proxy; phát hiện và fallback an toàn về `remoteAddr` (cảnh báo không lộ raw header) khi phát hiện duplicate header lines, vượt độ dài/số hop tối đa, địa chỉ malformed hoặc chuỗi toàn proxy tin cậy.
  3. **Lựa chọn Thuật toán Distributed Rate Limiting (`WP04-E2.2`): PostgreSQL Token Bucket (`1` hàng/bucket, atomic `ON CONFLICT DO UPDATE`):**
     - So sánh ba phương án: *Fixed Window Counter* dễ bị spike gấp đôi (`2x`) ở biên cửa sổ; *Sliding Window Counter* giảm spike nhưng khó mô hình hóa burst ban đầu + hồi phục đều và làm tăng số cột/cửa sổ cần đồng bộ; **Token Bucket** cho phép burst có kiểm soát (`capacity`), hồi token tuyến tính theo thời gian (`refill_rate`), chống `2x` boundary spike, đồng bộ chính xác trên một dòng duy nhất bằng `INSERT ... ON CONFLICT (bucket_key) DO UPDATE` với khóa hàng PostgreSQL (0 lost update, 1 round-trip DB).
  4. **Bảo vệ định danh & Failure Policy (`WP04-E2.2`–`E2.3`):**
     - Bucket key cho IP / email dùng `HMAC-SHA256(RATE_LIMIT_HMAC_SECRET, scope + ":" + normalizedKey)` (tuyệt đối không lưu password/JWT/Refresh Token/ID Token/email thô vào bảng rate-limit). Rotation `RATE_LIMIT_HMAC_SECRET` làm hash mới tách khỏi bucket cũ và bucket cũ tự hết hạn theo `expires_at`.
     - **Fail-Closed (`503 SERVICE_UNAVAILABLE`):** cho các endpoint rủi ro cao / chống credential stuffing / gửi mail / OAuth (`/login`, `/register`, `/password/forgot`, `/password/reset`, `/password/change`, `/oauth/google`, `/email/resend`). **Fail-Open (kèm log cảnh báo ẩn PII):** chỉ cân nhắc cho luồng dọn phiên rủi ro thấp (`/logout`, `/logout-all`, `/email/verify` có token CSPRNG 256-bit) khi DB rate-limit lỗi cục bộ.
     - Không bao giờ thay đổi `users.status` thành `LOCKED`/`DISABLED` vì rate limit; mọi throttle tài khoản phải có cooldown hữu hạn tự hồi phục để tránh attacker DoS khóa nạn nhân từ nhiều IP.
- **Lý do:** Xây dựng lớp phòng vệ brute-force phân tán đồng nhất giữa các instance Backend mà không cần hạ tầng Redis bổ sung, đảm bảo IP nguồn đáng tin cậy trước khi áp dụng mọi ngưỡng giới hạn.
- **Hệ quả:** `WP04-E2.1` khóa chặt ranh giới trusted proxy và cung cấp `ClientIpResolver` cho `AuthController` (`ClientRequestMetadata`); các sub-WP `E2.2`–`E2.4` sẽ kế thừa tuần tự trên nền tảng này.

---

## ADR-025: Thiết kế Token Bucket Nguyên tử (`V5`), Đồng hồ PostgreSQL 18 `statement_timestamp()` & Khóa HMAC `RATE_LIMIT_HMAC_SECRET` (WP04-E2.2)

- **Trạng thái:** Đã chốt (Accepted) — *Cụ thể hóa nền tảng Token Bucket cho `WP04-E2.2`*
- **Bối cảnh:** Khi triển khai bảng `rate_limit_buckets` (`V5__init_rate_limit_schema.sql`), cần bảo đảm ba vấn đề cốt lõi trên nhiều backend instance: (1) sai số dấu phẩy động hoặc attacker spam liên tục làm chậm quá trình hồi token (refill stall); (2) lệch đồng hồ giữa nhiều server Java hoặc mất token deducted khi transaction nghiệp vụ rollback; (3) thay đổi cấu hình policy (`capacity` / `refill_rate` / `policy_version`) khiến số dư cũ bị hiểu sai.
- **Quyết định:**
  1. **PostgreSQL 18 Single-Statement Atomic Upsert (`REQUIRES_NEW` + `JdbcTemplate`):** `PostgresRateLimitStore` thực thi một câu `INSERT INTO rate_limit_buckets ... ON CONFLICT (bucket_key) DO UPDATE ... RETURNING OLD.*, NEW.*` thông qua `NamedParameterJdbcTemplate` trong giao dịch cô lập **`PROPAGATION_REQUIRES_NEW`** (không dùng JPA entity đọc-rồi-ghi, tránh mất token khi outer auth transaction rollback). Sử dụng **`statement_timestamp()`** làm đồng hồ duy nhất thay cho `Clock` của từng Java instance.
  2. **Độ chính xác `NUMERIC(18,6)` & Không làm chậm Refill / Không kéo dài Cooldown:**
     - Khi request **bị từ chối** đối với bucket còn hiệu lực, câu `DO UPDATE` **không** ghi đè `tokens` và **không** tịnh tiến `last_refilled_at` — loại bỏ hoàn toàn khả năng làm tròn về 0 hoặc chặn refill khi bị spam tần suất cao.
     - Nếu policy có `cooldown > 0` và `blocked_until` đang hiệu lực, các request bị từ chối tiếp theo **không** kéo dài thêm `blocked_until`.
     - Khi `expires_at <= now_ts` hoặc `policy_name`/`policy_version`/`capacity`/`refill_rate_per_second` thay đổi, bucket được reset nguyên tử về trạng thái policy mới trong cùng statement.
  3. **Khóa giả danh `RATE_LIMIT_HMAC_SECRET` & Bật/tắt an toàn:** Tách hoàn toàn khỏi `JWT_SECRET`, `CSRF_SECRET`, `APP_BOOTSTRAP_ADMIN_SECRET`, `APP_BOOTSTRAP_ADMIN_EXPECTED_SECRET`; định dạng Base64 `>= 32` bytes (`256-bit`), từ chối placeholder và key `test-only` ngoài profile `test`. Khi `APP_RATE_LIMIT_ENABLED=false` (mặc định ở `E2.2`), ứng dụng vẫn khởi động bình thường khi chưa cấp secret mới; khi `enabled=true`, `RateLimitConfig` kiểm tra fail-fast toàn bộ điều kiện trước khi nhận traffic.
- **Lý do:** Đạt `O(1)` 1 DB round-trip, 0 lost updates dưới tranh chấp đồng thời cao, đồng bộ thời gian tuyệt đối giữa các instance và an toàn PII tối đa.
- **Hệ quả:** `V1`–`V4` giữ nguyên không đổi; ở **`WP04-E2.2`** nền tảng `PostgresRateLimitStore` đã sẵn sàng; việc gắn chính sách từng endpoint thuộc **`ADR-026` (`WP04-E2.3`)** và cleanup scheduler giữ nguyên cho `WP04-E2.4`.

---

## ADR-026: Chính sách Multi-Bucket Chống DoS Tài khoản, Khóa Dòng Có Thứ tự & Phản hồi `429 Retry-After` Thống nhất (WP04-E2.3)

- **Trạng thái:** Đã chốt (Accepted) — *Bổ sung triển khai thực thi tại `WP04-E2.3`*
- **Bối cảnh:** Khi gắn Distributed Rate Limiting từ `WP04-E2.2` vào toàn bộ 11 endpoint xác thực (`/register`, `/login`, `/refresh`, `/oauth/google`, `/email/verify`, `/email/resend`, `/password/forgot`, `/password/reset`, `/password/change`, `/logout`, `/logout-all`), có bốn rủi ro thiết kế cần giải quyết dứt điểm: (1) nếu rate-limit cứng theo `email` đơn lẻ, một attacker đa IP có thể cố tình gửi request vào email của nạn nhân để khóa tài khoản đó (Account Lockout DoS); (2) nếu một endpoint kiểm tra nhiều bucket (`IP` + `IP_EMAIL`, `IP` + `TOKEN_FAMILY`, `USER` + `IP`) bằng hai lần khóa hàng theo thứ tự bất kỳ, request đồng thời hoặc partial denial sẽ làm deadlock hoặc đốt oan token của bucket khác; (3) nhiều request `/refresh` bị spam vượt ngưỡng không được kích hoạt nhầm `REUSE_DETECTED`; (4) phản hồi `429` và failure mode cho `/refresh` phải nhất quán không lộ email tồn tại hoặc trạng thái `LOCKED`/`DISABLED`.
- **Quyết định:**
  1. **Externalized Endpoint Policies (`RateLimitProperties.Policies` + `application.yml`):** Tập trung 22 cấu hình policy (`policyVersion`, `capacity`, `refillRatePerSecond`, `cost`, `ttlSeconds`, `cooldownSeconds`) dưới `app.security.rate-limit.policies.*`, xác thực fail-fast trong `RateLimitConfig`. Bổ sung `RateLimitOperation.REFRESH` (`FAIL_CLOSED`) và `RateLimitScope.IP_EMAIL`.
  2. **Chống DoS khóa tài khoản bằng Pairwise `IP_EMAIL` + Non-blocking `EMAIL` Signal:**
     - Các endpoint public nhận email (`/login`, `/register`, `/email/resend`, `/password/forgot`) chặn cứng đồng thời theo **`IP`** và cặp **`IP_EMAIL`** (`"ip:" + normalizedIp + "|email:" + normalizedEmail`). Attacker từ nhiều IP chỉ làm cạn bucket `(ip_bot | victim_email)` chứ **không thể làm cạn** `(ip_victim | victim_email)` của người dùng hợp lệ; không bao giờ đổi `users.status` thành `LOCKED`/`DISABLED`.
     - `/login`, `/email/resend`, `/password/forgot` ghi nhận thêm bucket `EMAIL` (`*_EMAIL_SIGNAL`) sau khi vượt qua kiểm tra cứng chỉ để phát log cảnh báo `WARN` (ẩn PII/secret/key) phát hiện tấn công phân tán vào một email mà không trả `429`.
  3. **Atomic Multi-Bucket Deadlock-Free (`PostgresRateLimitStore.consumeAll`):**
     - Loại trùng và sắp xếp `storageBucketKey` **tăng dần theo thứ tự từ điển** trước khi thực hiện các `INSERT ... ON CONFLICT DO UPDATE` trong cùng một giao dịch `PROPAGATION_REQUIRES_NEW`, triệt tiêu nguy cơ deadlock giữa các bucket.
     - Nếu **bất kỳ** bucket nào bị từ chối (`worstDenial`), giao dịch đặt `status.setRollbackOnly()` để hoàn tác toàn bộ token tạm trừ trên các bucket còn lại (bảo toàn 100% hạn mức `IP` hoặc `USER` khi một cặp `IP_EMAIL` bị cooldown) rồi chỉ cập nhật `blocked_until` trên bucket cooldown bị vượt ngoài giao dịch rollback.
  4. **Thứ tự thực thi ở `AuthController` & Phản hồi `429 Retry-After`:**
     - Gọi `AuthRateLimitGuard` sau Bean Validation (`@Valid`) và CSRF/Platform check, **trước** `AuthService` (BCrypt/DB/Google RSA/SMTP) để flood `/refresh` bị chặn `429` trước khi `RefreshTokenService` xử lý replay (`REUSE_DETECTED`), giữ nguyên hỗ trợ grace window `5s` cho request hợp lệ dưới ngưỡng.
     - `TooManyRequestsException` qua `GlobalExceptionHandler` trả `429 TOO_MANY_REQUESTS`, header `Retry-After` nguyên `>= 1`, `Cache-Control: no-store`, `Pragma: no-cache`, thân JSON thống nhất `RATE_LIMIT_EXCEEDED` giống hệt giữa email tồn tại / không tồn tại / `LOCKED` / `DISABLED`; `CorsConfig` expose `Retry-After` và `OpenApiConfig` tài liệu hóa phản hồi `429` trên 11 endpoint auth.
- **Lý do:** Bảo vệ tài nguyên nhạy cảm (BCrypt, SMTP, Refresh Rotation, Password Reset) trước tấn công phân tán mà vẫn không tạo công cụ DoS nạn nhân hay lộ thông tin tài khoản.
- **Hệ quả:** `V1`–`V5` giữ nguyên không đổi; `WP04-E2.3` bảo vệ toàn diện các API auth khi bật `APP_RATE_LIMIT_ENABLED=true`, tạo tiền đề trực tiếp cho cleanup scheduler & regression ở **`WP04-E2.4`**.

---

## ADR-027: Distributed Rate-Limit Batch Cleanup (`ctid` + `SKIP LOCKED`), PostgreSQL Alert Suppression & Audit Rollback Cooldown Persistence (WP04-E2.4)

- **Trạng thái:** Đã chốt (Accepted) — *Khép lại chuỗi `WP04-E2` không cần migration DB mới (`V5` giữ nguyên)*
- **Bối cảnh:** Khi vận hành `WP04-E2.3` trên nhiều backend instance cùng chia sẻ PostgreSQL 18, cần giải quyết đồng thời bốn vấn đề vận hành & bảo mật: (1) các bản ghi `rate_limit_buckets` hết hạn phải được dọn tự động mà không khóa toàn bảng, không tranh chấp hoặc xóa nhầm bucket đang xử lý và không phụ thuộc đồng hồ JVM; (2) khi attacker phân tán vượt ngưỡng `EMAIL_SIGNAL`, cảnh báo `WARN` liên tiếp ở từng request hoặc lỗi DB kéo dài ở scheduler sẽ làm flood log; (3) lỗi tại hệ thống cảnh báo hoặc `MeterRegistry` không được phép làm hỏng luồng đăng nhập/xác thực; (4) qua kiểm toán `PostgresRateLimitStore.consumeAll`, cần loại bỏ xác suất vi-giây giữa rollback và re-`consume()` khiến bucket cooldown có thể bị trừ nhầm 1 token nếu refill chạm ngưỡng ngay lúc chuyển giao dịch.
- **Quyết định:**
  1. **Bounded Multi-Instance Batch Cleanup trên `V5` (`RateLimitCleanupScheduler` + `RateLimitCleanupServiceImpl` + `PostgresRateLimitStore.cleanupExpiredBatch`):**
     - Cô lập `@EnableScheduling` trong `RateLimitCleanupSchedulingConfig` với `@ConditionalOnProperty(prefix="app.security.rate-limit.cleanup", name="enabled", havingValue="true", matchIfMissing=true)` (tắt riêng trong `application-test.yml` để tránh nhiễu nền ở các integration test khác).
     - Mỗi lượt dọn mở tối đa `maxBatchesPerRun` (mặc định `1`) giao dịch `PROPAGATION_REQUIRES_NEW` cực ngắn: thử lấy khóa điều phối PostgreSQL `pg_try_advisory_xact_lock(:lockKey)` (`7_462_819_042_200_001L`, tách biệt hoàn toàn bootstrap admin lock); nếu instance khác đang giữ khóa thì bỏ qua ngay ở mức `DEBUG`.
     - Áp dụng `SET LOCAL lock_timeout` theo `cleanup.lockTimeoutMs` (`1000ms`), rồi thực thi `WITH expired_batch AS (SELECT ctid FROM rate_limit_buckets WHERE expires_at <= statement_timestamp() AND (blocked_until IS NULL OR blocked_until <= statement_timestamp()) ORDER BY expires_at ASC LIMIT :batchSize FOR UPDATE SKIP LOCKED) DELETE FROM rate_limit_buckets target USING expired_batch batch WHERE target.ctid = batch.ctid` — tận dụng `Index Scan` trên `idx_rate_limit_buckets_expires_at` (`V5`), bỏ qua các hàng đang bận và không xóa bucket đang cooldown.
     - Chống flood log ở `RateLimitCleanupScheduler` bằng cửa sổ hồi chiêu `failureLogCooldownSeconds` (mặc định `300s`): lỗi outage đầu tiên log `WARN`, các tick lỗi kế tiếp trong cửa sổ bị triệt tiêu và tổng hợp số lượt ẩn sau khi hết cửa sổ, rồi log `INFO` khi hồi phục.
  2. **Distributed Email Signal Alert Suppression (`RateLimitServiceImpl.tryAcquireAbuseAlertWindow`) & Low-Cardinality Telemetry:**
     - Khi `LOGIN_EMAIL_SIGNAL` / `EMAIL_RESEND_EMAIL_SIGNAL` / `PASSWORD_FORGOT_EMAIL_SIGNAL` vượt ngưỡng, `AuthRateLimitGuard` xin cửa sổ cảnh báo dùng chung trong PostgreSQL (`ALERT_<policyName>`, capacity=`1`, cost=`1`, refill=`0.000001/s`, `TTL = abuseSignal.alertSuppressionSeconds = 300s`), sử dụng khóa giả danh HMAC-SHA256 trong chính bảng `rate_limit_buckets` để bảo đảm tối đa `1 WARN / cửa sổ / cụm`.
     - Phát metric Micrometer low-cardinality (`cookly.auth.rate_limit.decisions`, `cookly.auth.rate_limit.abuse_signal`, `cookly.auth.rate_limit.cleanup.*`) chỉ gắn nhãn `operation`, `policy`, `outcome`, `state` (tuyệt đối không gắn email/IP/bucketKey/userId). Mọi ngoại lệ ở telemetry/cảnh báo đều bị cô lập, không bao giờ làm sai kết quả xác thực hay đổi `users.status`.
  3. **Sửa triệt để Audit `consumeAll` bằng `persistCooldownsOnly`:**
     - Sau khi rollback giao dịch đa bucket do có bucket từ chối, thay vì gọi lại `consume()` (có thể kích hoạt nhánh `allowed=true` nếu token vừa refill kịp sau rollback), `PostgresRateLimitStore` chạy `UPDATE rate_limit_buckets SET blocked_until = statement_timestamp() + ..., expires_at = GREATEST(...) WHERE bucket_key = :bucketKey AND (blocked_until IS NULL OR blocked_until <= statement_timestamp())` theo thứ tự khóa tăng dần, bảo đảm 0 partial token deduction và không kéo dài cooldown đang hiệu lực.
- **Rủi ro còn tồn tại & Phạm vi phòng vệ:** Application-level Rate Limiting trong PostgreSQL chống hiệu quả credential stuffing, brute-force, mail/OAuth abuse và giữ chi phí DB `O(1)` mỗi request, nhưng **không thay thế** lớp bảo vệ volumetric Network/L7 DDoS ở CDN/WAF/Ingress trước khi traffic chạm JVM/PostgreSQL. Khi bật production cần cấu hình đúng `APP_TRUSTED_PROXY_CIDRS` và cân chỉnh `batchSize`/`intervalMs` theo tải thực tế.
- **Hệ quả:** Giữ nguyên hoàn toàn `V1`–`V5` (không cần `V6`), không thay đổi hợp đồng JSON/HTTP `429` của `WP04-E2.3`, toàn bộ 41 Surefire XML reports đạt `168/168 tests PASS` trên `cookly_test`.

---

## ADR-028: Kiến trúc phân tách WP05 (`WP05-A` → `WP05-C`), Chuẩn hóa Tiếng Việt / `pg_trgm`, `JSONB allowed_units` & Ranh giới `Category` / `Ingredient` / `Tag` (WP05-A)

- **Trạng thái:** Đã chốt (Accepted) — *Làm rõ thiết kế chính thức trước khi triển khai mã nguồn `WP05`*
- **Bối cảnh:** Khi bắt đầu **WP05 – Category & Ingredient Management**, cần đối chiếu chặt chẽ nghiệp vụ với schema đã triển khai ở **`V2__init_category_ingredient_tag_schema.sql`** & **`V3__init_recipe_core_schema.sql`** (`ADR-013`), đồng thời thiết kế dependency sạch cho **`WP06` (Recipe Core)** và **`Batch 04` (Excel / ZIP Import)** mà không tạo migration dư thừa và không phá vỡ kiến trúc Modular Monolith (`category` / `ingredient` chỉ phụ thuộc `common`).
- **Quyết định:**
  1. **Chia nhỏ `WP05` thành 3 sub-WP tuần tự có dependency rõ ràng:**
     - **`WP05-A` (Domain, Vietnamese Normalization, Persistence & Core Service Foundation):** Entities (`Category`, `Ingredient`), `IngredientGroup` taxonomy, mở rộng `NormalizationUtils` (bỏ dấu tiếng Việt xử lý chuẩn `đ`/`Đ`, sinh slug `kebab-case`, chuẩn hóa `normalized_name` & `code`), Repositories (`Specification` + native `pg_trgm` autocomplete + truy vấn `deleted_at IS NULL`), DTOs + Bean Validation + Mappers, `CategoryService` & `IngredientService` (kèm lookup liên-module cho `WP06`), và Unit Tests + PostgreSQL 18 `cookly_test` Integration Tests (`ddl-auto=validate`). Không sửa `SecurityConfig` hay tạo REST Controller ở bước này.
     - **`WP05-B` (Public Discovery & Autocomplete REST APIs – `GUEST`):** Mở `GET /api/v1/categories`, `GET /api/v1/categories/{slug}`, `GET /api/v1/ingredients` kèm whitelist `permitAll()` trong `SecurityConfig`, tài liệu hóa OpenAPI `@SecurityRequirements({})`, phân trang/sắp xếp và kiểm thử tìm kiếm `pg_trgm`.
     - **`WP05-C` (Admin CRUD REST APIs, RBAC & WP05 Regression – `ADMIN`):** Triển khai `/api/v1/admin/categories/**` và `/api/v1/admin/ingredients/**` dưới `ROLE_ADMIN`, kiểm thử RBAC (`GUEST` `401` / `USER` `403` / `ADMIN` `200`/`201`) và kiểm toán hồi quy toàn `WP05`.
  2. **Đối chiếu Schema `V2` & Không tạo `V6` dư thừa:**
     - **`categories` (Flat Taxonomy):** Schema `V2` không có `parent_id`; giữ mô hình phẳng (`code`, `name`, `slug`, `description`, `image_url`, `image_public_id`, `sort_order`, `is_active`, `deleted_at`) với Partial Unique Index `WHERE deleted_at IS NULL` trên `LOWER(code)`, `LOWER(name)`, `LOWER(slug)`. Không tự thêm phân cấp. Nếu `slug` bỏ trống khi tạo mới, tự động sinh `kebab-case` từ `name`; nếu truyền vào thì chuẩn hóa/kiểm tra `^[a-z0-9]+(-[a-z0-9]+)*$`.
     - **`ingredients` (Master Dictionary, tách biệt `recipe_ingredients`):** Schema `V2` dùng `code`, `name`, `normalized_name` (GIN `pg_trgm` `idx_ingredients_normalized_name_trgm`), `ingredient_group` (chuẩn hóa chữ hoa `SNAKE_CASE`, mặc định `OTHER`, cùng enum tham chiếu `IngredientGroup` để mở rộng không bị kẹt schema), `default_unit`, `allowed_units` (`JSONB` array), `image_url`, `image_public_id`, `is_active`, `deleted_at`. Không có cột `slug`, `description` hay FK sang `categories`; dùng thẳng `V2` đã có, tuyệt đối không tạo migration `V6` dư thừa.
     - **Bất biến đơn vị (`default_unit` & `allowed_units`):** Khi tạo/cập nhật `Ingredient`, danh sách `allowedUnits` được trim, loại rỗng, khử trùng theo thứ tự và **luôn bảo đảm chứa `defaultUnit`** (tự động đưa `defaultUnit` vào đầu danh sách nếu bị thiếu hoặc `allowedUnits` rỗng), bảo toàn `CHECK (jsonb_typeof(allowed_units) = 'array')` và sẵn sàng cho `WP06` / `Shopping List` (`Batch 05`).
     - **Phân biệt `Tag`:** Bảng `tags` (`V2`) & `recipe_tags` (`V3`) là nhãn linh hoạt gắn với công thức (`Recipes.tags` trong `IMPORT_TEMPLATE_GUIDE.md` và `GET /api/v1/recipes?tag=...`), **thuộc phạm vi `WP06` (Recipe Core)**, không triển khai trong `WP05`.
  3. **Chuẩn hóa Tiếng Việt & Chống trùng lặp/Race Condition:**
     - `NormalizationUtils` xử lý tường minh `đ`/`Đ` → `d`/`D` trước khi tách dấu Unicode NFD (`\p{M}+`), vì `đ`/`Đ` không phân rã qua NFD thuần.
     - Trùng `normalized_name` (ví dụ `"Thịt bò"` và `"thit bo"`, hoặc khác khoảng trắng/dấu ngoặc) trên bản ghi chưa soft-delete bị từ chối bằng `409 Conflict` (`INGREDIENT_NAME_ALREADY_EXISTS`); các thao tác ghi gọi `saveAndFlush` và ánh xạ PostgreSQL `SQLState 23505` qua `PostgresConstraintUtils` sang đúng mã lỗi `DuplicateResourceException` khi có cạnh tranh đồng thời. Bản ghi đã `deleted_at IS NOT NULL` cho phép tái sử dụng `code`, `name`, `slug`, `normalized_name` theo đúng Partial Unique Index của `V2`.
  4. **Ranh giới Module cho `WP06` (`recipe`) & `Batch 04` (`recipeimport`):**
     - `category` và `ingredient` chỉ phụ thuộc `common` (không phụ thuộc `recipe`, tránh phụ thuộc vòng). `CategoryService` và `IngredientService` cung cấp cả DTO responses lẫn hàm tra cứu thực thể đang hoạt động (`isActive = true`, `deletedAt IS NULL`) theo `id`/`code` để `RecipeService` (`WP06`) và `RecipeImportService` (`Batch 04`) gắn kết FK `@ManyToOne` mà không inject chéo `Repository`. Nếu `WP06` cần chặn soft-delete khi có công thức đang tham chiếu, sẽ bổ sung kiểm tra qua Spring `ApplicationEvent`/SPI trong `WP06`.
- **Hệ quả:** `V1`–`V5` giữ nguyên không đổi, `SecurityConfig` và toàn bộ luồng Auth (`WP04`) giữ nguyên ở `WP05-A`, tạo nền tảng sạch cho `WP05-B`, `WP05-C` và `WP06`.


---

## ADR-029: Recipe Core REST API Boundary, Server-Side Identity, Moderation Metadata Masking & Rate Limiting (WP06-E)

- **Bối cảnh:** Khi triển khai **WP06-E** mở REST API cho Recipe Core trên nền tảng **WP06-A..D**, hệ thống cần tách bạch rõ quyền `GUEST` / `USER` / `ADMIN` theo `API_DOCUMENTATION.md`, hỗ trợ đường dẫn đa hình `/api/v1/recipes/{slugOrId}`, cho phép `POST /api/v1/recipes/search/smart-ingredients` dùng công khai không cần CSRF cookie trong khi vẫn giữ Web Cookie CSRF bảo vệ phiên, tích hợp Distributed Rate Limiting WP04 cho Smart Search & Recipe Writes, và giữ nhất quán với schema PostgreSQL `V3`.
- **Quyết định:**
  1. **Tách 3 Controller theo Security Boundary:**
     - `RecipePublicController` (`/api/v1/recipes` `GET` list, `GET /{slugOrId}`, `GET /{id}/cooking-mode`, `POST /search/smart-ingredients`), `@SecurityRequirements` công khai.
     - `RecipeController` (`/api/v1/recipes` `POST`, `PUT /{id}`, `POST /{id}/submit-review`, `DELETE /{id}`), `@PreAuthorize("isAuthenticated()")`, lấy `authorId` / `currentUserId` duy nhất từ `@AuthenticationPrincipal CooklyUserPrincipal`.
     - `RecipeAdminController` (`/api/v1/admin/recipes` `GET`, `GET /{id}`, `POST`, `PUT /{id}`, `PATCH /{id}/publish`, `PATCH /{id}/reject`, `DELETE /{id}`), `@PreAuthorize("hasRole('ADMIN')")` cộng với `SecurityConfig` `/api/v1/admin/** hasRole("ADMIN")` (authority tải trực tiếp từ PostgreSQL, bỏ qua JWT role claims).
  2. **Định tuyến `GET /api/v1/recipes/{slugOrId}` & `includeModerationMetadata` Server-Side:**
     - `GUEST` hoặc tra cứu theo `slug` luôn gọi `getPublishedRecipeDetail` (`PUBLISHED` + `deletedAt IS NULL`, ẩn `reviewedBy`/`reviewedAt`/`rejectionReason`, trả `404` nếu `DRAFT`/`PENDING_REVIEW`/`REJECTED`/soft-deleted).
     - Caller đã xác thực truyền UUID gọi `getUserRecipeDetail(uuid, principal.getId())`: tác giả xem được `DRAFT`/`REJECTED`/`PENDING_REVIEW` của chính mình (gồm `rejectionReason`), người khác nhận `403 FORBIDDEN` (hoặc `200` ẩn moderation metadata nếu đã `PUBLISHED`), UUID/slug không tồn tại hoặc soft-deleted trả `404`.
  3. **Public `POST /api/v1/recipes/search/smart-ingredients` & Web CSRF Boundary:**
     - `SecurityConfig` chỉ `permitAll()` đúng 3 `GET` công khai + `POST /api/v1/recipes/search/smart-ingredients` (tuyệt đối không mở wildcard `/api/v1/recipes/**`).
     - `CookieCsrfValidationFilter` miễn trừ Web CSRF cho request không mang `cookly_refresh_token` ngoài các route Auth cookie (`GUEST` hoặc Bearer-only gọi Smart Search thành công `200`), trong khi vẫn từ chối `403` nếu trình duyệt đính kèm Web Auth Cookie mà thiếu `X-CSRF-TOKEN`/`Origin` hợp lệ.
  4. **Distributed Rate Limiting cho Recipe (`FAIL_OPEN` + Externalized Config):**
     - Tái sử dụng trực tiếp hạ tầng PostgreSQL Token Bucket (`V5` `rate_limit_buckets`, `RateLimitService`, `ClientIpResolver` Trusted Proxy, HMAC-SHA256 bucket keys, HTTP `429` + `Retry-After`) qua `RecipeRateLimitGuard`.
     - Bổ sung 2 operation `RECIPE_SMART_SEARCH` (`RECIPE_SMART_SEARCH_IP`) và `RECIPE_WRITE` (`RECIPE_WRITE_USER` + `RECIPE_WRITE_IP`) với `RateLimitFailureMode.FAIL_OPEN` và thông số mặc định cấu hình ngoài trong `application.yml` (`capacity=30` cho Smart Search IP; `20` user / `40` IP cho Recipe Write) mà **không thay đổi 22 Auth policies** hay tạo schema mới. *Khoảng trống ghi nhận:* ngưỡng quota Production chính thức chưa chốt SLA trong tài liệu kiến trúc và cần tinh chỉnh qua config theo lưu lượng thực tế khi vận hành.
  5. **Trì hoãn `ARCHIVED` & `/api/v1/admin/recipes/{id}/archive`:**
     - Theo `WP06-A`, bảng `recipes` (`V3`) chỉ cho phép `CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED'))`. Không thêm trạng thái `ARCHIVED` hoặc endpoint `/archive` trong `WP06-E`; giữ nguyên cho Batch 04 khi bổ sung migration tương ứng.
- **Hệ quả:** Hệ thống Recipe REST API tuân thủ phòng thủ chiều sâu (`SecurityConfig` + `@PreAuthorize` + `RecipeService` ownership/locking), giữ sạch backward compatibility cho `WP04`/`WP05`, tách biệt rõ Public vs `bearerAuth` vs `ROLE_ADMIN` trên `/v3/api-docs`, và không phát sinh migration `V6`.

---

## ADR-030: Cloudinary Folder Modes (`FIXED`/`DYNAMIC`), Pure-Java WebP Decoding (Option A), Metadata Stripping Defense-in-Depth, Module Boundary & Mismatch Recovery (WP07-C)

- **Bối cảnh:** Tại **WP07-C**, Cookly mở dịch vụ kiểm định ảnh, điều phối trạng thái `media_assets` (`V6`) và Media REST API (`/api/v1/media/images`, `/api/v1/media/images/staged/{assetId}`). Sau rà soát bảo mật/kiến trúc bổ sung cho **WP07-C**, cần chốt rõ: (1) Cloudinary Dynamic vs Fixed Folders, (2) loại bỏ metadata nhạy cảm EXIF/GPS/IPTC/XMP chứ không chỉ dựa vào `ignoreMetadata=true` khi đọc `ImageReader`, (3) chiều phụ thuộc giữa `media` và `user` theo Modular Monolith, và (4) cơ chế phục hồi có cấu trúc khi Cloudinary trả về `public_id` không khớp với ID đã reserve.
- **Quyết định:**
  1. **Explicit `CLOUDINARY_FOLDER_MODE=FIXED|DYNAMIC`:** Không tự đoán chế độ tài khoản Cloudinary. Khi `app.media.enabled=true`, cấu hình bắt buộc chỉ định rõ `FIXED` hoặc `DYNAMIC`. Public ID do server sinh hoàn toàn (`<rootFolder>/<scope>/<yyyy>/<MM>/<uuid>`): chế độ `FIXED` gửi `folder` + leaf `public_id` (không gửi `asset_folder`); chế độ `DYNAMIC` gửi `asset_folder` + full `public_id` (không gửi tham số `folder` cũ hay `use_asset_folder_as_public_id_prefix`), và provider luôn đối chiếu chặt `public_id` (cũng như `asset_folder` nếu có trong response `DYNAMIC`).
  2. **WebP Decoder Option A (`com.twelvemonkeys.imageio:imageio-webp:3.15.3`) + Bounded ImageIO Validation:** Chọn thư viện thuần Java không phụ thuộc native `libwebp`/JNI (miễn nhiễm lỗ hổng heap buffer overflow kiểu `CVE-2023-4863` trên C library), hỗ trợ `JPEG`, `PNG` và static `WebP` (`VP8`/`VP8L`/`VP8X`; từ chối `VP8X` animated WebP, `SVG`, `HTML`, `XML`, `GIF`). `ImageValidationService` đọc multipart theo stream có trần `5 MB` trước khi buffer RAM (không gọi `MultipartFile.getBytes()` trước kiểm size; Servlet multipart cap ở `6MB`/`8MB`/`256KB`), kiểm magic bytes + khớp MIME + dùng `ImageReader` đọc width/height (`<= 4096x4096`, tổng `<= 16,777,216` px) với `ignoreMetadata=true` **trước** `reader.read(0)` để ngăn decompression bomb.
  3. **Loại Bỏ Metadata Nhạy Cảm Hai Lớp (Backend `ImageMetadataStripper` + Cloudinary `fl_force_strip`):** Vì `ignoreMetadata=true` trên `ImageReader` chỉ bỏ qua metadata khi giải mã raster chứ không làm sạch byte mảng gửi lên Cloudinary:
     - **Lớp 1 (Backend trước khi gọi provider):** `ImageMetadataStripper` (chạy bên trong `ImageValidationService` trước khi trả `ValidatedImage`) loại bỏ các đoạn `APP1` (EXIF/GPS/XMP/ExtendedXMP), `APP13` (IPTC/Photoshop), `APP12`, `APP3..APP11`/`APP15`, `APP2` không phải `ICC_PROFILE` và `COM` trên JPEG; nếu JPEG có thẻ `EXIF Orientation` `2..8`, backend xoay/lật pixel `BufferedImage` về chiều chuẩn đứng (`AffineTransform`) rồi ghi JPEG sạch không metadata (`IIOMetadata = null`) thay vì vứt `Orientation` khiến ảnh chân dung bị xoay ngang. Với PNG sạch giữ nguyên hoặc loại bỏ `eXIf`/`tEXt`/`zTXt`/`iTXt`/`tIME`/`pCAL`/`sCAL` lossless (giữ `IHDR`, `PLTE`, `IDAT`, `IEND` và các rendering chunk an toàn); với WebP loại bỏ chunk RIFF `EXIF`/`XMP ` và tắt cờ `EXIF`/`XMP` trong `VP8X` không re-encode pixel; mọi output bị chỉnh sửa đều kiểm chứng decode lại.
     - **Lớp 2 (Cloudinary Incoming Transformation):** `CloudinaryMediaStorageProvider` gửi kèm `"transformation": "fl_force_strip"` (qua `new Transformation<>().flags("force_strip").generate()`, kiểm chứng tương thích `cloudinary-http5:2.8.0` `Util.buildUploadParams`) trong cả hai mode `FIXED` và `DYNAMIC` để Cloudinary xóa EXIF/GPS/IPTC/XMP phía CDN (theo tài liệu Cloudinary chỉ giữ tag `DigitalSourceType` XMP nếu có).
  4. **Tuân Thủ Module Dependency Boundary (`user / recipe / category / ingredient / recipeimport -> media -> common`):** `MediaController` nhận identity và kiểm quyền `ROLE_ADMIN` thuần từ `CooklyUserPrincipal.getAuthorities()` (không import `com.cookly.user.*`); luồng gọi nội bộ `MediaService.uploadStagedBytes` kiểm tra trạng thái active & quyền quản trị qua port `MediaActorAuthorizationPort` định nghĩa trong `com.cookly.media.service` và triển khai ở `user` (`UserMediaActorAuthorizationAdapter` đọc `UserRepository`), đảm bảo `media` không bao giờ phụ thuộc ngược vào `user`.
  5. **Cô Lập Transaction (`MediaAssetStateService` `REQUIRES_NEW`), Distributed Rate Limit & Phục Hồi `public_id` Mismatch:** `MediaServiceImpl` giữ `@Transactional(propagation = Propagation.NOT_SUPPORTED)` và kiểm `isActualTransactionActive() == false` trước mọi call `uploadImage` / `destroyImage`. Khi Cloudinary trả `actualPublicId != expectedPublicId` (kể cả qua `MediaPublicIdMismatchException` mang cấu trúc `operation`/`expectedPublicId`/`providerReportedPublicId` không chứa secret hoặc qua kiểm tra đối xứng ở `MediaServiceImpl`): tuyệt đối không chuyển `STAGED`/`ATTACHED` hay trả URL. Nếu `providerReportedPublicId` hợp lệ, không traversal, thuộc đúng namespace `<rootFolder>/<recipes|categories|ingredients>/` và chưa thuộc một `MediaAsset` khác chưa xóa trong DB, backend gọi bù `destroyImage(providerReportedPublicId)` (`invalidate=true`) ngoài transaction: chỉ khi `"ok"` (`deleted=true`) mới chuyển `DELETED` kèm audit có cấu trúc; nếu `"not found"`, lỗi destroy hoặc `providerReportedPublicId` nằm ngoài namespace / đụng asset khác, không đánh dấu `DELETED` giả và giữ `UPLOAD_PENDING` với payload JSON có cấu trúc `MediaMismatchRecoveryDetails` trong `last_error` trên schema `V6` hiện hữu (cột `provider_reported_public_id` + partial index `V7` được đề xuất riêng chờ phê duyệt trước khi tạo migration). Áp dụng `RateLimitOperation.MEDIA_UPLOAD` (`FAIL_OPEN`) theo hai bucket `USER` + `IP` tái sử dụng hạ tầng `V5`.
- **Hệ quả:** Không giữ connection PostgreSQL hay row lock trong lúc đợi Cloudinary HTTP, ngăn rò rỉ orphan asset hoặc lộ tọa độ GPS/EXIF công khai, bảo đảm kiến trúc Modular Monolith một chiều (`media` không import `com.cookly.user.*`), bảo vệ backend trước SVG/MIME spoofing/pixel bomb trên Java 21 mà không thêm JNI, và giữ nguyên vẹn `V1`–`V6` cũng như các module đã nghiệm thu (`WP01`–`WP07-B`).

---

## ADR-031: Cross-Module Media Asset Lifecycle, Transactional Binding, `AFTER_COMMIT` Outbox & Deferring Flyway `V7` (WP07-D)

- **Bối cảnh:** Tại **WP07-D**, Cookly tích hợp vòng đời tài nguyên Cloudinary vào **Recipe Core**, **Category** và **Ingredient**, đồng thời xây dựng worker thu gom rác bền vững cho `UPLOAD_PENDING`, `STAGED` và `DELETE_PENDING` mà vẫn phải giữ sạch ranh giới Modular Monolith (không phụ thuộc vòng `media <-> recipe/category/ingredient`), tránh giữ kết nối PostgreSQL khi gọi Cloudinary HTTP, và tránh phát sinh migration `V7` không cần thiết.
- **Quyết định:**
  1. **`MediaAssetReferenceChecker` SPI Một Chiều:** Định nghĩa interface `MediaAssetReferenceChecker` (`isPublicIdInUse`, `findPublicIdsInUse`) tại `com.cookly.media.service`, được triển khai độc lập bởi `RecipeMediaAssetReferenceChecker`, `CategoryMediaAssetReferenceChecker` và `IngredientMediaAssetReferenceChecker`. Các module nghiệp vụ phụ thuộc một chiều vào `media`, còn `media` chỉ tiêm `List<MediaAssetReferenceChecker>`. Mọi checker kiểm tra cả bản ghi đã `soft-delete` (`deleted_at IS NOT NULL`) hoặc `inactive` để không bao giờ xóa nhầm ảnh còn lưu lịch sử.
  2. **Ràng Buộc Giao Dịch `MediaAssetBindingService` (`Propagation.MANDATORY`) & Trusted URLs:**
     - Mọi thao tác gắn/nhả ảnh đều chạy bên trong giao dịch DB của domain với khóa dòng `FOR UPDATE` sắp xếp theo thứ tự `public_id` tăng dần (`findAllByPublicIdInOrderByPublicIdAscForUpdate`) nhằm triệt tiêu deadlock AB-BA.
     - Kiểm tra chủ sở hữu (`uploadedBy == actorId` cho `USER`, hoặc `ROLE_ADMIN`), đúng `MediaAssetScope` (`RECIPE_IMAGE`, `CATEGORY_IMAGE`, `INGREDIENT_IMAGE`), trạng thái `STAGED` và `staged_expires_at > now` trước khi chuyển `STAGED -> ATTACHED`.
     - Khi `app.media.strict-asset-verification=true`, backend bỏ qua URL do client gửi và luôn ghi `MediaAsset.secure_url` đáng tin cậy; các ảnh đã `ATTACHED` được giữ lại khi update không bị re-claim (chỉ kiểm tra lại scope và trạng thái `ATTACHED`); khi `strict=false` (tương thích backward/seed test cũ), vẫn hỗ trợ tài sản chưa theo dõi mà không tạo bản ghi `MediaAsset` giả.
  3. **Post-Flush Release, Soft-Delete Retention & `AFTER_COMMIT` Best-Effort Wakeup:**
     - Trước khi gọi `releaseRemovedAssets(...)`, `RecipeServiceImpl`, `CategoryServiceImpl` và `IngredientServiceImpl` bắt buộc flush thay đổi DB (`saveAndFlush`/`flush`) để `MediaAssetReferenceChecker` nhìn thấy trạng thái tham chiếu mới nhất trong cùng transaction. Chỉ những `public_id` không còn tham chiếu ở bất kỳ module nào mới chuyển `ATTACHED -> DELETE_PENDING` và phát `MediaAssetCleanupRequestedEvent`.
     - `MediaAssetCleanupEventListener` (`@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)`) kích hoạt `MediaAssetLifecycleService.processSpecificDeletePendingAssets(...)` ở chế độ `Propagation.NOT_SUPPORTED`: giao dịch nghiệp vụ đã commit hoàn toàn, mọi lỗi Cloudinary tạm thời chỉ tăng retry trên outbox `DELETE_PENDING` mà không làm hỏng request tạo/cập nhật đã thành công. Soft-delete Category/Ingredient/Recipe tuyệt đối giữ nguyên ảnh.
  4. **Worker Thu Gom Bền Vững Đa Instance (`MediaAssetLifecycleStateService` + `MediaAssetLifecycleServiceImpl` + `MediaCleanupScheduler`):**
     - Tách hoàn toàn các transaction `REQUIRES_NEW` ngắn (dùng 3 `pg_try_advisory_xact_lock` offset riêng `+0` `UPLOAD_PENDING`, `+1` `STAGED`, `+2` `DELETE_PENDING`, `SET LOCAL lock_timeout`, `FOR UPDATE SKIP LOCKED` có chặn `batchSize`, và gia hạn lease `scheduler_lease_seconds >= connectTimeout + readTimeout + 30` trước khi commit) khỏi lệnh `destroyImage` chạy dưới `Propagation.NOT_SUPPORTED`.
     - Mismatch recovery `UPLOAD_PENDING` đọc `MediaMismatchRecoveryDetails` versioned/bounded (`schemaVersion=1`, `<= 4096` ký tự, `FAIL_ON_UNKNOWN_PROPERTIES`): payload JSON hỏng không bao giờ được tin hay log thô, còn `providerReportedPublicId` ngoài namespace hoặc trùng asset khác sẽ leo thẳng sang `DELETE_FAILED` và không bao giờ gọi `destroyImage`; với kết quả `"not found"` lần đầu trên `UPLOAD_PENDING` mơ hồ, chờ qua `uploadRecoveryGraceSeconds` (`delete_attempts == 0 -> 1`) rồi mới kết luận `DELETED` ở chu kỳ sau.
     - Retry `DELETE_PENDING` dùng exponential backoff (`min(3600s, base * 2^(attempt-1))`), lọc sạch bí mật/URI trước khi ghi `last_error` hoặc log, tăng metric `cookly.media.cleanup.delete_failed` khi chạm `maxDeleteAttempts -> DELETE_FAILED`, và triệt tiêu spam log qua `failureLogCooldownSeconds`.
     - **Production Fail-Closed Lifecycle Guard (`MediaProperties.validateConfiguration` + `CloudinaryConfig`):** Trong profile `prod` / `production`, `APP_MEDIA_STRICT_ASSET_VERIFICATION` phải bằng `true` (bảo toàn từ `WP07-B`), và khi `APP_MEDIA_ENABLED=true` bắt buộc **`APP_MEDIA_CLEANUP_ENABLED=true`** (fail-fast ném `IllegalStateException` lúc khởi động thay vì chỉ log cảnh báo); khi tắt `APP_MEDIA_ENABLED=false` hoặc chạy ở `dev`/`test` vẫn giữ linh hoạt cho seed/legacy fixtures (`strict=false`) và không bắt buộc bật cleanup scheduler trong `test`.
  5. **Hoãn Migration `V7` (Giữ Nguyên `V1`–`V6`):** Vì các cột `upload_lease_expires_at`, `next_delete_attempt_at`, `delete_attempts`, partial indexes trên `V6` và `MediaMismatchRecoveryDetails` JSON trong `last_error` đáp ứng đủ yêu cầu an toàn/truy vấn của `WP07-D`, giữ nguyên `V1`–`V6` và chưa mở `V7` cho tới khi phát sinh nhu cầu nghiệp vụ mới được phê duyệt.
- **Hệ quả:** Loại bỏ hoàn toàn nguy cơ xóa nhầm ảnh dùng chung, orphan upload hay giữ connection DB qua mạng; an toàn khi chạy nhiều backend instance song song; giữ sạch kiến trúc một chiều (`recipe / category / ingredient / user -> media -> common`) và schema `V1`–`V6`.

---

## ADR-032: Production Profile Overlay (`prod`/`production`) Loại Bỏ `localhost` DB/CORS Fallback & Tắt Swagger Mặc Định (WP08)

- **Bối cảnh:** Trong rà soát cấu hình **WP08**, file cấu hình gốc `application.yml` mặc định profile `SPRING_PROFILES_ACTIVE=dev` và cung cấp giá trị fallback cục bộ (`DB_HOST:localhost`, `DB_PORT:5433`, `DB_NAME:cookly_db`, `DB_USERNAME:cookly`, `CORS_ALLOWED_ORIGINS:http://localhost:3000`, đồng thời SpringDoc `/v3/api-docs` & `/swagger-ui.html` mở mặc định nếu không tắt). Khi khởi chạy với profile `prod` hoặc `production`, các fallback cục bộ này không nên âm thầm có hiệu lực nếu biến môi trường Production bị thiếu.
- **Quyết định:**
  1. Bổ sung multi-document overlay `spring.config.activate.on-profile: prod | production` ngay trong `application.yml` (không đổi profile mặc định `dev` và không làm gián đoạn chạy offline `dev`/`test`):
     - `spring.datasource.url: jdbc:postgresql://${DB_HOST}:${DB_PORT:5432}/${DB_NAME}`, `username: ${DB_USERNAME}`, `password: ${DB_PASSWORD}` — **không còn fallback `localhost`/`cookly_db`/`cookly`/mật khẩu rỗng** (`SPRING_DATASOURCE_URL` vẫn ghi đè chuẩn nếu được cấp trực tiếp).
     - `springdoc.api-docs.enabled: ${SPRINGDOC_API_DOCS_ENABLED:false}` và `springdoc.swagger-ui.enabled: ${SPRINGDOC_SWAGGER_UI_ENABLED:false}` — tắt Swagger UI & OpenAPI JSON mặc định trên Production.
     - `app.cors.allowed-origins: ${CORS_ALLOWED_ORIGINS:}` — từ chối mọi CORS cross-origin mặc định (`List.of()`) thay vì cho phép `http://localhost:3000`.
- **Hệ quả:** Khởi chạy `prod`/`production` mà thiếu cấu hình PostgreSQL sẽ thất bại ngay khi nạp cấu hình (`PlaceholderResolutionException`) thay vì nối nhầm DB local; Swagger UI/OpenAPI và CORS localhost mặc định được đóng chặt trên Production; `dev` và `test` vẫn giữ nguyên hành vi offline trước đó.

---

## ADR-033: Web Authentication Client Memory-Only Token Storage, Dual CSRF & Cross-Tab Single-Flight Sync (Batch 03 / WP03-B2)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Khi triển khai Next.js 16 Frontend (`web/`) kết nối chung Backend Spring Boot JWT + Cookie + CSRF, cần ngăn XSS đánh cắp token từ Web Storage và đồng bộ hóa phiên đăng nhập/đăng xuất/refresh giữa nhiều tab trình duyệt mà không tạo refresh-reuse race condition (`401 REFRESH_REUSE_DETECTED`).
- **Quyết định:**
  1. Lưu `accessToken` và `csrfToken` **hoàn toàn trong bộ nhớ JS** (`web/src/features/auth/token-store.ts`), tuyệt đối không ghi vào `localStorage`, `sessionStorage` hay non-HttpOnly `document.cookie`.
  2. Tách rõ `PRE_AUTH` vs `AUTH_SESSION` CSRF bootstrap & header `X-CSRF-TOKEN` trên Axios client (`api-client.ts`) với `withCredentials: true`.
  3. Dùng Single-Flight Refresh Queue + điều phối liên-tab (`navigator.locks` Web Locks API với fallback BroadcastChannel lease an toàn) kèm sự kiện `SESSION_CHANGED`, `SESSION_REFRESHED` (kiểm tra `userId` khớp hay lệch để dọn sạch `queryClient.clear()`) và `SESSION_CLEARED`.
- **Hệ quả:** Giữ nguyên kiến trúc Backend `WP04`, loại bỏ rò rỉ cache TanStack Query khi chuyển tài khoản giữa các tab và chống race rotation khi nhiều request `401` hoặc nhiều tab cùng refresh.

---

## ADR-034: Recipe Archive Lifecycle (`V7`), Database-Level `moderation_logs` Immutability (`V8`) & Conditional Strong ETag Moderation (`WP04-B` / `WP04-E1A`)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Batch 04 cần bổ sung trạng thái `ARCHIVED`, khôi phục recipe xóa mềm, nhật ký kiểm duyệt không thể sửa/xóa, và bảo vệ chống kiểm duyệt ghi đè song song (stale publish/reject) giữa hai tab Admin tách biệt với lỗi `409 RECIPE_VERSION_CONFLICT` của Recipe Editor `PUT`.
- **Quyết định:**
  1. **`V7` & `V8` Moderation Immutability:** Mở rộng `recipes.status` thêm `'ARCHIVED'`, thêm `recipes.archived_at` và `@Version recipes.version`; tạo bảng append-only `moderation_logs` (`CREATE`, `SUBMIT_REVIEW`, `EDIT`, `PUBLISH`, `REJECT`, `ARCHIVE`, `UNARCHIVE`, `RESTORE`, `SOFT_DELETE`, `IMPORT_CREATE`, `IMPORT_UPDATE`) và gia cố ở `V8` bằng `fk_moderation_logs_recipe ON DELETE RESTRICT` cùng trigger `trg_moderation_logs_immutable` (`BEFORE UPDATE OR DELETE`, ném `ERRCODE '55000'`).
  2. **Strong `ETag` + `If-Match` cho Publish/Reject (`WP04-E1A`):** `GET /api/v1/admin/recipes/{id}`, `POST /api/v1/admin/recipes`, `PUT /api/v1/admin/recipes/{id}`, `PATCH /publish`, `PATCH /reject` trả header strong `ETag` (`"rcp-<32hex>"` dẫn xuất SHA-256 trên `id:version:status` qua `RecipeEtagSupport`); CORS expose `ETag` và cho phép request header `If-Match`.
  3. **Strict Precondition Enforcement (`428` / `400` / `412`):** `PATCH /{id}/publish` & `/{id}/reject` từ chối thiếu/rỗng `If-Match` (`428 PRECONDITION_REQUIRED`), từ chối header yếu `W/`, wildcard `*`, đa header hoặc sai cú pháp (`400 INVALID_IF_MATCH` — tuân thủ ngữ pháp RFC 9110 cho opaque-tag rỗng `""` trả `412`), và trả `412 PRECONDITION_FAILED` khi `ETag` cũ không khớp trạng thái DB dưới khóa giao dịch. Frontend `Moderation` giữ nguyên bối cảnh/lý do từ chối và buộc Moderator tải lại state + `ETag` mới trước khi xác nhận lại.
- **Hệ quả:** Lịch sử kiểm duyệt được bảo vệ ở tầng PostgreSQL bất chấp lỗi tầng ứng dụng; thao tác duyệt/từ chối song song an toàn tuyệt đối mà không làm hỏng hợp đồng `409 RECIPE_VERSION_CONFLICT` của `PUT`.

---

## ADR-035: Bulk ZIP/Excel 4-Sheet Import Engine (`V9`–`V10`), Staged Isolation, Confirm Lease Fencing & Production Storage Guards (`WP04-C` / `WP04-C-R1`)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Cho phép Admin import hàng loạt công thức từ `cookly_recipes_import.zip` (4 sheets `Recipes`, `Ingredients`, `CookingSteps`, `RecipeImages` + thư mục `images/`) mà không khóa kết nối DB khi upload ảnh, không để lọt ZIP bomb/XXE/formula/CSV injection, và chống chạy đè Confirm trên cụm nhiều instance.
- **Quyết định:**
  1. **Tách Pha Preview vs Confirm:** Pha 1 (`POST /preview`) giải nén an toàn qua `SecureZipImportExtractor` (chặn traversal, symlink, path depth, compressed/expanded/entry ratio bounds), parse OOXML `poi-ooxml:6.0.1` (`StrictWorkbookParser` khóa XXE & công thức), kiểm tra raster local qua `ImageValidationService` **không upload Cloudinary**, phân loại `CREATE`/`UPDATE`/`ERROR` và lưu vào `import_batches` (`PREVIEWED` hoặc `PREVIEW_FAILED` tại `V10`) + `import_batch_items` (`action` tách biệt `status` kèm partial unique index `WHERE action <> 'ERROR' AND recipe_code IS NOT NULL`).
  2. **Confirm Lease Fencing & Non-Transactional Upload (`WP04-C-R1`):** Pha 2 (`POST /{batchId}/confirm`) dùng `confirm_attempt_id` (`UUID`) kèm lease TTL (`confirm_lease_expires_at`) bảo vệ Confirm đa luồng/đa instance; upload ảnh qua `MediaService` ngoài DB transaction (fail-closed `503 MEDIA_STORAGE_DISABLED` nếu có ảnh khi `APP_MEDIA_ENABLED=false`), rồi mới commit transaction PostgreSQL tạo/cập nhật công thức ở `DRAFT` hoặc `PENDING_REVIEW` (tuyệt đối không tự `PUBLISHED`) kèm `IMPORT_CREATE`/`IMPORT_UPDATE` logs; nếu commit thất bại tự bù thu hồi media đã stage.
  3. **Production Fail-Closed Staging Check (`RecipeImportProperties`):** Trên profile `prod`/`production`, ứng dụng fail-fast lúc khởi động nếu `app.import.staging-dir` không là đường dẫn tuyệt đối ngoài `/tmp`/`/var/tmp`/`/dev/shm`/web-root, nếu `APP_IMPORT_DURABLE_STORAGE_CONFIRMED != true`, hoặc nếu `APP_IMPORT_CLEANUP_ENABLED != true`.
- **Hệ quả:** Đảm bảo ACID công thức & ảnh import, phục hồi an toàn khi lỗi mạng/sập instance giữa Confirm, và buộc hạ tầng Production xác nhận gắn persistent volume cho import staging.

---

## ADR-036: Admin User Concurrency Guard (`users.admin_version` `V11`) Tách Biệt `users.auth_version` (`WP04-E2A` / `WP04-E2B`)

- **Trạng thái:** Đã chốt (Accepted)
- **Bối cảnh:** Khi hai Admin cùng chỉnh sửa trạng thái hoặc vai trò của một người dùng trên `/admin/users` và `/admin/users/[id]`, bản cập nhật sau có thể âm thầm ghi đè quyết định trước (mất trạng thái khóa hoặc sai vai trò), đồng thời cần giữ nguyên ranh giới `auth_version` dùng cho vô hiệu hóa JWT Access Token của chính user.
- **Quyết định:**
  1. Bổ sung cột đơn điệu `users.admin_version BIGINT NOT NULL DEFAULT 0` (`V11__add_user_admin_version.sql`), trả về trong `UserResponse.adminVersion`.
  2. Mọi lệnh `PATCH /api/v1/admin/users/{id}/status` và `PUT /api/v1/admin/users/{id}/roles` bắt buộc truyền `expectedAdminVersion`: cập nhật có điều kiện/khóa kiểm tra phiên bản trả **`409 USER_VERSION_CONFLICT`** nếu lệch phiên bản; khi có thay đổi thực sự mới tăng đồng thời `adminVersion` và `authVersion` (và thu hồi Refresh Tokens khi lock/disable hoặc đổi role), còn no-op thì giữ nguyên cả hai version và token.
  3. Giữ nguyên bảo vệ tự khóa/tự hạ quyền chính Admin (`422 SELF_ADMIN_ACTION_NOT_ALLOWED`) và bảo vệ Admin hoạt động cuối cùng (`409 LAST_ACTIVE_ADMIN_REQUIRED`).
  4. Giao diện Next.js `/admin/users/[id]` giữ lại thay đổi Admin vừa đề xuất khi gặp `409 USER_VERSION_CONFLICT`, tải lại bản ghi mới nhất từ server để so sánh diff và yêu cầu Admin xác nhận lại tường minh trước khi gửi tiếp.
- **Hệ quả:** Triệt tiêu lost-update khi quản trị tài khoản đa tab/đa Admin mà không làm thay đổi vòng đời phiên JWT của user khi gặp conflict hay no-op.
