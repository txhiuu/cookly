# SYSTEM ARCHITECTURE – COOKLY

Tài liệu này mô tả kiến trúc tổng thể của hệ sinh thái **Cookly – Smart Recipe & Cooking Platform**, bao gồm cấu trúc Monorepo, kiến trúc **Modular Monolith** cho Backend và các luồng giao tiếp chuẩn giữa Website, Mobile App, Backend, PostgreSQL và Cloudinary.

---

## 1. Nguyên tắc kiến trúc cốt lõi

1. **One Shared Backend:** Cả Website (Next.js + Admin Dashboard) và Mobile App (React Native + Expo) cùng gọi vào một hệ thống REST API duy nhất viết bằng Java + Spring Boot.
2. **Single Source of Truth:** Toàn bộ quy tắc nghiệp vụ, xác thực, phân quyền, dữ liệu công thức, người dùng, kế hoạch bữa ăn và lịch sử import được kiểm soát tập trung tại Backend & PostgreSQL.
3. **Modular Monolith thay vì Microservices sớm:** Đảm bảo giao dịch ACID nhất quán (đặc biệt cho ZIP Bulk Import và Meal Planner → Shopping List), triển khai gọn nhẹ, chi phí vận hành tối ưu nhưng vẫn tách ranh giới module rõ ràng để dễ bảo trì và mở rộng.
4. **Web-First Delivery:** Backend và Website (bao gồm Admin Dashboard) được hoàn thiện và kiểm chứng trước khi Mobile App kết nối vào cùng hợp đồng API.

---

## 2. Kiến trúc Monorepo

```text
cookly/
├── docs/          # Tài liệu kiến trúc, DB, API, Design System, Import Specs & ADRs
├── backend/       # Spring Boot Modular Monolith (REST API + Business Logic + Flyway)
├── web/           # Next.js App Router (Public Editorial Website + Admin Dashboard)
├── mobile/        # React Native + Expo (Android & iOS Personal Cooking Assistant - từ Batch 07)
├── database/      # Tài liệu & cấu hình phụ trợ vận hành Database
├── compose.yaml   # Docker Compose khởi chạy PostgreSQL cho môi trường phát triển
├── .env.example   # Mẫu biến môi trường chuẩn cho toàn Monorepo
├── .gitignore     # Quy tắc loại trừ file build, secrets & dependencies
└── README.md      # Điểm vào chính & hướng dẫn chạy môi trường development
```

**Lợi ích của cấu trúc Monorepo:**
- Đồng bộ thay đổi giữa API Contract (`backend/`) và Client Consumers (`web/`, `mobile/`) trong cùng một kho mã nguồn.
- Tài liệu thiết kế (`docs/`) nằm cạnh mã nguồn, dễ kiểm tra chéo trong quá trình review.
- Ranh giới triển khai vẫn độc lập: `backend`, `web`, và `mobile` có pipeline build/deploy riêng biệt.

---

## 3. Sơ đồ kiến trúc tổng quan

```mermaid
flowchart TB
    subgraph Clients["Client Applications"]
        WebUser["Web Frontend - Next.js (Editorial Website)"]
        WebAdmin["Admin Dashboard - Next.js (/admin)"]
        MobileApp["Mobile App - React Native / Expo (iOS & Android)"]
    end

    subgraph Backend["Single Shared Backend - Spring Boot Modular Monolith"]
        Gateway["REST API Layer & Spring Security JWT Filter"]
        subgraph Modules["Business Modules"]
            AuthMod["auth & user"]
            RecipeMod["recipe, category & ingredient"]
            SocialMod["interaction & community"]
            PlannerMod["mealplan & shopping"]
            ImportMod["recipeimport (ZIP / Excel)"]
            AdminMod["admin & moderation"]
            NotifyMod["notification"]
            MediaMod["media (Cloudinary Adapter)"]
        end
    end

    subgraph DataInfra["Persistence & External Services"]
        PG["PostgreSQL Database (Single Source of Truth)"]
        Cloudinary["Cloudinary (Image CDN & Storage)"]
        ExpoPush["Expo Push Service (Mobile Notifications)"]
    end

    WebUser -->|"HTTPS REST / JSON"| Gateway
    WebAdmin -->|"HTTPS REST / JSON + Multipart ZIP"| Gateway
    MobileApp -->|"HTTPS REST / JSON"| Gateway

    Gateway --> AuthMod
    Gateway --> RecipeMod
    Gateway --> SocialMod
    Gateway --> PlannerMod
    Gateway --> ImportMod
    Gateway --> AdminMod
    Gateway --> NotifyMod

    ImportMod --> MediaMod
    RecipeMod --> MediaMod

    AuthMod --> PG
    RecipeMod --> PG
    SocialMod --> PG
    PlannerMod --> PG
    ImportMod --> PG
    AdminMod --> PG
    NotifyMod --> PG

    MediaMod -->|"Signed Upload / Delete API"| Cloudinary
    WebUser -.->|"Optimized CDN Image Delivery"| Cloudinary
    MobileApp -.->|"Optimized CDN Image Delivery"| Cloudinary
    NotifyMod -->|"Push Payload"| ExpoPush
    ExpoPush -.->|"Push Notification"| MobileApp
```

---

## 4. Kiến trúc Backend Modular Monolith

Bên trong `backend/`, mã nguồn được phân chia theo **Domain Module** (Package-by-Feature) thay vì chỉ gom theo layer kỹ thuật thuần túy:

| Module | Trách nhiệm chính | Phụ thuộc cho phép |
| :--- | :--- | :--- |
| `common` | Base audit entity, standard API response, exception handler, pagination, security context helper, utilities | Không phụ thuộc domain module khác |
| `auth` | Đăng ký, đăng nhập, phát hành/thu hồi JWT Access & Refresh Token, cấu hình Spring Security | `user`, `common` |
| `user` | Hồ sơ người dùng, quản lý tài khoản (`V1` + `V4 auth_version` + `V11 admin_version`), thiết bị nhận push notification | `media`, `common` |
| `category` | Quản lý danh mục món ăn phẳng (`code`, `name`, `slug`, `sort_order`, `is_active`, xóa mềm `deleted_at`), gắn/nhả ảnh `CATEGORY_IMAGE` & `MediaAssetReferenceChecker` | `media`, `common` |
| `ingredient` | Từ điển nguyên liệu chuẩn hóa (`code`, `normalized_name` + `pg_trgm`, `ingredient_group`, `allowed_units` JSONB), gắn/nhả ảnh `INGREDIENT_IMAGE` & `MediaAssetReferenceChecker` | `media`, `common` |
| `recipe` | Quản lý công thức, nhãn `tags` (`recipe_tags`), nguyên liệu theo công thức, các bước nấu, hình ảnh, thông tin dinh dưỡng, Search & Smart Ingredient Search, gắn/nhả ảnh `RECIPE_IMAGE` & `MediaAssetReferenceChecker` | `category`, `ingredient`, `user`, `media`, `common` |
| `interaction` | Favorites, Reviews (rating + nhận xét), Comments phân cấp | `recipe`, `user`, `notification`, `common` |
| `community` | Bài đăng cộng đồng chia sẻ thành phẩm nấu nướng, thích/bình luận bài cộng đồng | `recipe`, `user`, `media`, `notification`, `common` |
| `planner` | Meal Planner theo ngày/tuần và tổng hợp Shopping List | `recipe`, `ingredient`, `user`, `common` |
| `notification` | Lưu thông báo trong ứng dụng và điều phối gửi Expo Push Notification | `user`, `common` |
| `admin` | Dashboard tổng hợp số liệu (`AdminDashboardController`), quản trị user & RBAC kèm khóa lạc quan `adminVersion` (`AdminUserController`), kiểm duyệt báo cáo (*Batch 05*) | `user`, `recipe`, `category`, `ingredient`, `media`, `common` |
| `recipeimport` | Đọc gói ZIP an toàn, parse Excel 4 sheet (`poi-ooxml`), kiểm tra ảnh cục bộ pha Preview, confirm lease fencing (`confirm_attempt_id`), upload media ngoài DB tx, upsert recipe `DRAFT`/`PENDING_REVIEW` & dọn dẹp staging (`V9`–`V10`) | `recipe`, `category`, `ingredient`, `media`, `user`, `common` |
| `media` | Kiểm định ảnh (`JPEG`/`PNG`/`static WebP`, gỡ metadata EXIF/GPS/IPTC/XMP), Adapter Cloudinary API, vòng đời `media_assets` (`V6`), `MediaAssetReferenceChecker` SPI, `MediaAssetBindingService` (`MANDATORY`), `AFTER_COMMIT` wakeup & cleanup scheduler đa instance | `common` |

### Quy tắc ranh giới giữa các Module
- Một module chỉ gọi **Service interface** công khai (hoặc Application Facade) của module khác; **không inject trực tiếp Repository** của module khác trừ trường hợp query tổng hợp chỉ đọc đặc thù được ghi nhận rõ.
- Mọi thao tác thay đổi trạng thái nhiều bảng liên quan (ví dụ confirm Import, tạo Shopping List từ Meal Planner) chạy trong **Spring `@Transactional`**.
- Tuyệt đối không tạo phụ thuộc vòng (`A -> B -> A`). Khi cần thông báo bất đồng bộ giữa module (ví dụ khi có bình luận mới cần bắn thông báo), ưu tiên **Spring Application Events** (`@TransactionalEventListener`).

---

## 5. Các luồng giao tiếp chính

### 5.1. Luồng Authentication & Authorization (Web & Mobile)
1. Client (`web/` hoặc `mobile/`) gửi thông tin đăng nhập tới `/api/v1/auth/login`.
2. `auth` module xác thực mật khẩu (BCrypt), kiểm tra trạng thái tài khoản (`ACTIVE`), phát hành cặp **JWT Access Token** (thời hạn ngắn) và **Refresh Token** (thời hạn dài, lưu hash/record trong PostgreSQL để hỗ trợ thu hồi/rotation).
3. Lưu trữ phía Client:
   - **Web:** Lưu `accessToken` và `csrfToken` **hoàn toàn trong bộ nhớ JS** (`token-store.ts`), tuyệt đối không dùng `localStorage`/`sessionStorage`/`document.cookie`. Axios interceptor (`api-client.ts`, `withCredentials: true`) gắn `Authorization: Bearer <token>`, tự động bootstrap `GET /api/v1/auth/csrf` (`PRE_AUTH` vs `AUTH_SESSION`) và gửi `X-CSRF-TOKEN`, đồng thời điều phối Single-Flight Refresh & đồng bộ đa tab an toàn qua Web Locks API / BroadcastChannel lease kèm dọn cache `queryClient.clear()` khi đổi tài khoản (`ADR-033`).
   - **Mobile:** Lưu token bằng **Expo SecureStore** (mã hóa cấp hệ điều hành iOS Keychain / Android Keystore) và tự động refresh qua Axios interceptor (`Batch 07`).
4. Backend `JwtAuthenticationFilter` giải mã token, kiểm `auth_version` đối chiếu PostgreSQL, nạp `SecurityContext` kèm role (`USER` hoặc `ADMIN`). Người dùng chưa đăng nhập mang quyền `GUEST` và chỉ truy cập được các endpoint public (như đọc công thức `PUBLISHED`).

### 5.2. Luồng Khám phá công thức & Smart Ingredient Search
1. Người dùng (`GUEST` hoặc `USER`) mở Website hoặc Mobile App để xem danh sách hoặc lọc món ăn.
2. **Web** tận dụng Next.js App Router (Server Components cho trang editorial/SEO công khai + TanStack Query cho bộ lọc tương tác, favorites, planner). **Mobile** sử dụng TanStack Query gọi trực tiếp cùng endpoint REST API.
3. Với **Smart Ingredient Search**, client gửi danh sách nguyên liệu hiện có (ID hoặc tên chuẩn hóa). Backend truy vấn PostgreSQL đối chiếu bảng `recipe_ingredients`, xếp hạng công thức theo mức độ khớp nguyên liệu và trả về số nguyên liệu đã có / còn thiếu.
4. Mọi endpoint công khai đều áp đặt điều kiện bắt buộc `status = 'PUBLISHED'`.

### 5.3. Luồng Lưu trữ, Gắn kết & Dọn dẹp hình ảnh (Cloudinary + `V6 media_assets`)
1. **Staging trước khi lưu domain (`WP07-C`):** Client upload ảnh qua `POST /api/v1/media/images`. Backend (`media`) kiểm tra stream tối đa `5 MB`, magic bytes & MIME, giải mã pure-Java (`imageio-webp:3.15.3`), gỡ sạch EXIF/GPS/IPTC/XMP qua `ImageMetadataStripper`, reserve bản ghi `UPLOAD_PENDING` (`REQUIRES_NEW`), gọi Cloudinary SDK kèm `"transformation": "fl_force_strip"` ngoài DB transaction, rồi chuyển sang `STAGED` (`staged_expires_at` 24h) hoặc kích hoạt mismatch compensation/recovery an toàn.
2. **Claim & Trusted URL Binding (`WP07-D`):** Khi tạo/cập nhật `Recipe` (`RECIPE_IMAGE`), `Category` (`CATEGORY_IMAGE`) hoặc `Ingredient` (`INGREDIENT_IMAGE`), domain service gọi `MediaAssetBindingService` (`Propagation.MANDATORY`) khóa dòng `media_assets` theo thứ tự `public_id` tăng dần (`FOR UPDATE`), xác thực quyền sở hữu (`uploaded_by` cho `USER`, hoặc `ROLE_ADMIN`), đúng `asset_scope` và còn `STAGED` chưa hết hạn rồi chuyển `STAGED -> ATTACHED`. Khi `APP_MEDIA_STRICT_ASSET_VERIFICATION=true`, mọi URL từ client bị ghi đè bằng `MediaAsset.secure_url` đã kiểm chứng; ảnh giữ nguyên tiếp tục được bảo toàn `ATTACHED` mà không re-claim.
3. **Nhả ảnh an toàn, Cross-Module SPI & Durable Cleanup Scheduler (`WP07-D`):** Sau khi xóa mềm thì **không** xóa ảnh (giữ nguyên toàn vẹn lịch sử/khôi phục). Khi cập nhật làm rơi `public_id` cũ, domain flush thay đổi xuống PostgreSQL rồi kiểm tra toàn bộ `MediaAssetReferenceChecker` (`recipe`, `category`, `ingredient` tính cả bản ghi soft-delete/inactive); nếu không còn tham chiếu, `MediaAsset` chuyển `ATTACHED -> DELETE_PENDING` và phát `MediaAssetCleanupRequestedEvent` để `MediaAssetCleanupEventListener` (`AFTER_COMMIT`, `NOT_SUPPORTED`) thử xóa nhanh trên Cloudinary. Đồng thời `MediaCleanupScheduler` đa instance (`pg_try_advisory_xact_lock` + `FOR UPDATE SKIP LOCKED` + gia hạn lease `REQUIRES_NEW` trước khi gọi HTTP ngoài DB tx) định kỳ thu hồi `UPLOAD_PENDING` quá hạn/ambiguous/mismatch, `STAGED` hết hạn chưa được tham chiếu, và retry `DELETE_PENDING` theo exponential backoff tới `DELETED` hoặc `DELETE_FAILED` (kèm scrub bí mật & fail-log cooldown).
4. **Phân phối CDN:** Website và Mobile App tải ảnh trực tiếp từ **Cloudinary CDN** theo `secure_url` chuẩn hóa đã lưu trong PostgreSQL.

### 5.4. Luồng Import công thức hàng loạt (ZIP + Excel 4 Sheet)
```mermaid
sequenceDiagram
    actor Admin
    participant WebAdmin as "Admin Dashboard (Next.js)"
    participant ImportAPI as "Backend (recipeimport)"
    participant Cloud as "Cloudinary"
    participant DB as "PostgreSQL"

    Admin->>WebAdmin: Upload cookly_recipes_import.zip
    WebAdmin->>ImportAPI: POST /api/v1/admin/imports/preview (multipart/form-data)
    ImportAPI->>ImportAPI: Giai nen an toan & doc cookly_recipes.xlsx (4 sheets)
    ImportAPI->>ImportAPI: Validate schema, cross-sheet recipe_code & kiem tra file anh trong images/
    ImportAPI->>DB: Doi chieu recipe_code hien co (phat hien Create vs Update)
    ImportAPI->>DB: Luu batch trang thai PREVIEWED (chua upload anh, chua sua bang recipes)
    ImportAPI-->>WebAdmin: Tra Preview Summary + danh sach loi + Create/Update diff
    Admin->>WebAdmin: Xem Preview va nhan Xac nhan Import
    WebAdmin->>ImportAPI: POST /api/v1/admin/imports/{batchId}/confirm
    ImportAPI->>Cloud: Upload cac anh hop le len Cloudinary
    ImportAPI->>DB: Transaction: Upsert recipes (DRAFT/PENDING_REVIEW), ingredients, steps, images + log lich su
    ImportAPI-->>WebAdmin: Ket qua Import thanh cong (chua Publish)
    Admin->>WebAdmin: Kiem duyet tung cong thuc & bam Approve/Publish
    WebAdmin->>ImportAPI: PATCH /api/v1/admin/recipes/{id}/publish
    ImportAPI->>DB: Cap nhat status = PUBLISHED
```

> **Cam kết an toàn dữ liệu & Concurrency:** Không một công thức nào từ gói Import được tự động chuyển sang `PUBLISHED`. Pha Preview tạo `PREVIEWED` hoặc `PREVIEW_FAILED` (`V10`) mà không upload Cloudinary; pha Confirm giành fencing lock (`confirm_attempt_id`), upload media ngoài giao dịch PostgreSQL (`503 MEDIA_STORAGE_DISABLED` nếu có ảnh mà `APP_MEDIA_ENABLED=false`), commit atomically kèm `IMPORT_CREATE`/`IMPORT_UPDATE` logs bất biến (`V7`–`V8`), và tự động thu hồi media đã stage nếu commit lỗi (`ADR-035`). Ngoài luồng Import, mọi thao tác duyệt/từ chối trên Admin Moderation bắt buộc khớp strong `ETag`/`If-Match` (`428`/`412`, `ADR-034`) và mọi cập nhật User status/role bắt buộc khớp `expectedAdminVersion` (`409 USER_VERSION_CONFLICT`, `ADR-036`).

### 5.5. Luồng Meal Planner → Shopping List
1. Người dùng thêm công thức vào lịch bữa ăn theo ngày và buổi (`BREAKFAST`, `LUNCH`, `DINNER`, `SNACK`) kèm số khẩu phần mong muốn (`servings`).
2. Khi người dùng chọn **"Tạo danh sách mua sắm từ thực đơn"** cho khoảng ngày đã chọn, `planner` module đọc danh sách nguyên liệu từ các công thức liên quan, quy đổi tỷ lệ theo khẩu phần và gộp nhóm các nguyên liệu trùng (`ingredient_id` + `unit`).
3. Kết quả được lưu thành `shopping_lists` và `shopping_list_items` trong PostgreSQL, đồng bộ ngay lập tức giữa Website ở nhà và Mobile App khi đi chợ.

---

## 6. Hạ tầng, Phiên bản đã chốt & Môi trường vận hành

### 6.1. Phiên bản công nghệ đã lựa chọn ở Batch 01 – Step 2
- **Backend:** Java `21.0.11 LTS`, Spring Boot `4.2.1`, Maven `3.9.11`, Springdoc OpenAPI `3.3.0`.
- **Web Frontend:** Node.js `v24.14.0` (LTS), npm `11.21.0`, Next.js `16.5.3` (App Router, Turbopack), React `19.3.1`, TypeScript `^5`, Tailwind CSS `4.3.3`, TanStack Query `^5.108.9`, Axios `^1.22.0`.
- **Database Container:** PostgreSQL `18-alpine` (`compose.yaml` tại thư mục gốc, mount volume `/var/lib/postgresql`, cổng host tùy biến qua `POSTGRES_PORT`, mặc định `5433` để tránh xung đột cổng `5432`).

### 6.2. Các môi trường vận hành

| Môi trường | Thành phần | Ghi chú |
| :--- | :--- | :--- |
| **Local Development** | Docker Compose (`compose.yaml` - PostgreSQL 18), Spring Boot local (`mvn spring-boot:run`), Next.js dev server (`npm run dev`), Expo CLI (từ Batch 07) | Quản lý biến môi trường qua `.env` / `web/.env.local` (bị ignore khỏi Git) dựa trên `.env.example` và `web/.env.example`. Các bài test tích hợp PostgreSQL chạy tách biệt trên database `cookly_test` (`TEST_DB_NAME`) để không ghi đè dữ liệu `cookly_db`. |
| **Staging / Pre-Prod** | Containerized Backend + PostgreSQL + Web Build + Expo Preview Build | Dùng để nghiệm thu Batch 06 và Batch 09. |
| **Production** | Managed PostgreSQL + Backend Spring Boot Container + Next.js Production + Cloudinary CDN + EAS Mobile Store Builds | Tách biệt hoàn toàn Cloudinary folder/preset và credentials giữa dev/staging/prod. |
