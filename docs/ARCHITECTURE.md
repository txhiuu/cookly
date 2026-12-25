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
| `user` | Hồ sơ người dùng, quản lý tài khoản, thiết bị nhận push notification | `media`, `common` |
| `category` | Quản lý danh mục món ăn, slug, phân cấp danh mục (nếu có) | `common` |
| `ingredient` | Từ điển nguyên liệu chuẩn hóa và tìm kiếm khớp nguyên liệu | `common` |
| `recipe` | Quản lý công thức, nguyên liệu theo công thức, các bước nấu, hình ảnh, thông tin dinh dưỡng, Search & Smart Ingredient Search | `category`, `ingredient`, `user`, `media`, `common` |
| `interaction` | Favorites, Reviews (rating + nhận xét), Comments phân cấp | `recipe`, `user`, `notification`, `common` |
| `community` | Bài đăng cộng đồng chia sẻ thành phẩm nấu nướng, thích/bình luận bài cộng đồng | `recipe`, `user`, `media`, `notification`, `common` |
| `planner` | Meal Planner theo ngày/tuần và tổng hợp Shopping List | `recipe`, `ingredient`, `user`, `common` |
| `notification` | Lưu thông báo trong ứng dụng và điều phối gửi Expo Push Notification | `user`, `common` |
| `admin` | Dashboard tổng hợp số liệu, quản trị user, kiểm duyệt nội dung (`Content Moderation`), lịch sử duyệt công thức | `user`, `recipe`, `interaction`, `community`, `notification`, `common` |
| `recipeimport` | Đọc gói ZIP, parse Excel 4 sheet, đối chiếu ảnh, phát hiện trùng `recipe_code`, preview, confirm import & audit log | `recipe`, `category`, `ingredient`, `media`, `user`, `common` |
| `media` | Adapter làm việc với Cloudinary API (upload, transform metadata, xóa ảnh mồ côi khi cần) | `common` |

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
   - **Web:** Axios interceptor gắn Access Token vào header `Authorization: Bearer <token>` (hoặc quản lý qua phiên an toàn phía web client/cookie strategy thống nhất ở Batch 02–03) và tự động gọi `/api/v1/auth/refresh` khi nhận HTTP `401`.
   - **Mobile:** Lưu token bằng **Expo SecureStore** (mã hóa cấp hệ điều hành iOS Keychain / Android Keystore) và tự động refresh qua Axios interceptor.
4. Backend `JwtAuthenticationFilter` giải mã token, nạp `SecurityContext` kèm role (`USER` hoặc `ADMIN`). Người dùng chưa đăng nhập mang quyền `GUEST` và chỉ truy cập được các endpoint public (như đọc công thức `PUBLISHED`).

### 5.2. Luồng Khám phá công thức & Smart Ingredient Search
1. Người dùng (`GUEST` hoặc `USER`) mở Website hoặc Mobile App để xem danh sách hoặc lọc món ăn.
2. **Web** tận dụng Next.js App Router (Server Components cho trang editorial/SEO công khai + TanStack Query cho bộ lọc tương tác, favorites, planner). **Mobile** sử dụng TanStack Query gọi trực tiếp cùng endpoint REST API.
3. Với **Smart Ingredient Search**, client gửi danh sách nguyên liệu hiện có (ID hoặc tên chuẩn hóa). Backend truy vấn PostgreSQL đối chiếu bảng `recipe_ingredients`, xếp hạng công thức theo mức độ khớp nguyên liệu và trả về số nguyên liệu đã có / còn thiếu.
4. Mọi endpoint công khai đều áp đặt điều kiện bắt buộc `status = 'PUBLISHED'`.

### 5.3. Luồng Lưu trữ & Phân phối hình ảnh (Cloudinary)
1. Khi tạo/cập nhật công thức hoặc thực hiện bước Confirm Import, `backend` (`media` module) kiểm tra định dạng/dung lượng ảnh và upload trực tiếp lên **Cloudinary** thông qua SDK server-side (không lộ `CLOUDINARY_API_SECRET` ra Web hoặc Mobile).
2. Cloudinary trả về `secure_url` và `public_id`. Backend lưu cả hai thông tin vào PostgreSQL (`recipe_images`, `users.avatar_url`, `community_posts.image_url`).
3. Website và Mobile App tải ảnh trực tiếp từ **Cloudinary CDN** (có thể kèm URL transformation theo kích thước màn hình desktop hoặc mobile để tối ưu băng thông).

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

> **Cam kết an toàn dữ liệu:** Không một công thức nào từ gói Import được tự động chuyển sang `PUBLISHED`. Nếu bất kỳ bước xác thực cấu trúc hoặc upload ảnh gặp lỗi nghiêm trọng ở pha Confirm, giao dịch cơ sở dữ liệu sẽ rollback nhất quán.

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
