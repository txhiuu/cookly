# MASTER ROADMAP – COOKLY (9 BATCHES)

Tài liệu này quy định lộ trình triển khai chính thức của dự án **Cookly – Smart Recipe & Cooking Platform** qua **9 Batch tuần tự**.

> **Nguyên tắc bắt buộc:**  
> 1. Triển khai tuần tự từ `BATCH 01` đến `BATCH 09`, **không được nhảy qua Batch**.  
> 2. Hoàn thiện **Backend + Website + Admin Dashboard** và kiểm thử ổn định trước khi khởi tạo **Mobile App**.  
> 3. Mọi Batch chỉ được chuyển trạng thái hoàn thành khi đáp ứng đầy đủ **Điều kiện nghiệm thu (Acceptance Criteria)**.

---

## Tổng quan 9 Batch

```text
[BATCH 01] Project Foundation & System Design
    │
    ▼
[BATCH 02] Backend Foundation & Recipe Core
    │
    ▼
[BATCH 03] Web Frontend – Core Platform
    │
    ▼
[BATCH 04] Admin Dashboard & Excel Import
    │
    ▼
[BATCH 05] Web Advanced Features
    │
    ▼
[BATCH 06] Web Release & Mobile Preparation
    │
    ▼
[BATCH 07] Mobile App – Core Development
    │
    ▼
[BATCH 08] Mobile App – Advanced Features
    │
    ▼
[BATCH 09] Final Testing & Production Release
```

---

## BATCH 01: Project Foundation & System Design

**Mục tiêu:** Thiết lập toàn bộ nền tảng tài liệu kiến trúc, cơ sở dữ liệu, hợp đồng API, quy chuẩn lập trình, hệ thống thiết kế UI/UX và đặc tả Import trước khi viết bất kỳ dòng code nào.

### Các Phase & Nhiệm vụ
- **Phase 1.1 – Khởi tạo cấu trúc Monorepo & Tài liệu lõi:**
  - Thiết lập cây thư mục chuẩn (`docs/`, `backend/`, `web/`, `mobile/`, `database/`), `.gitignore`, `README.md`.
  - Hoàn thiện `PROJECT_OVERVIEW.md`, `MASTER_ROADMAP.md`, `IMPLEMENTATION_STATUS.md`.
- **Phase 1.2 – Thiết kế Hệ thống, Dữ liệu & Giao diện:**
  - Hoàn thiện `ARCHITECTURE.md`, `DATABASE_SCHEMA.md`, `API_DOCUMENTATION.md`.
  - Hoàn thiện `CODING_CONVENTIONS.md`, `DESIGN_SYSTEM.md`.
- **Phase 1.3 – Đặc tả Nghiệp vụ Import & Quyết định Kiến trúc:**
  - Hoàn thiện `IMPORT_TEMPLATE_GUIDE.md` và `ARCHITECTURE_DECISIONS.md`.
  - Rà soát tính nhất quán giữa toàn bộ 10 tài liệu trong `docs/`.

### Deliverables
- Bộ 10 tài liệu nền tảng trong `docs/`, file cấu trúc thư mục và các `README.md` cấp module.

### Điều kiện nghiệm thu
- Tất cả file tài liệu đầy đủ, không mâu thuẫn công nghệ hay thiếu tính năng đã chốt.
- Không có source code hoặc package cài đặt tùy tiện trong workspace.
- Chủ dự án xác nhận hoàn tất Batch 01 để mở khóa Batch 02.

---

## BATCH 02: Backend Foundation & Recipe Core

**Mục tiêu:** Dựng hạ tầng Docker Compose + PostgreSQL, khởi tạo Spring Boot Modular Monolith và hoàn thiện lõi nghiệp vụ Auth, User, Category, Ingredient, Recipe, Media & Search cơ bản.

### Các Phase & Nhiệm vụ
- **Phase 2.1 – Hạ tầng Database & Scaffold Spring Boot:**
  - Thiết lập `docker-compose.yml` cho PostgreSQL cục bộ.
  - Khởi tạo dự án Maven Spring Boot với Spring Security, Spring Data JPA, Flyway, Bean Validation, Swagger/OpenAPI.
  - Viết các Flyway migration nền tảng (`users`, `categories`, `ingredients`, `recipes`, `recipe_ingredients`, `cooking_steps`, `recipe_images`, `recipe_nutrition`).
- **Phase 2.2 – Authentication & User Core:**
  - Triển khai đăng ký, đăng nhập, refresh token (JWT), RBAC (`GUEST`, `USER`, `ADMIN`), quản lý profile cơ bản.
  - Cấu hình `GlobalExceptionHandler` và response wrapper chuẩn.
- **Phase 2.3 – Category, Ingredient, Recipe & Cloudinary Integration:**
  - Triển khai CRUD nghiệp vụ cho Category, Ingredient master, Recipe (gồm nguyên liệu, các bước nấu, dinh dưỡng).
  - Tích hợp Cloudinary upload/quản lý ảnh món ăn và ảnh từng bước.
  - Triển khai API tìm kiếm & lọc công thức cơ bản (`Search & Filter`) chỉ trả `PUBLISHED` cho người dùng công khai.
- **Phase 2.4 – Kiểm thử Unit & API Contract:**
  - Viết JUnit + Mockito test cho các Service trọng yếu.
  - Xuất Swagger/OpenAPI docs và Postman collection v1.

### Deliverables
- `backend/` hoạt động ổn định kết nối PostgreSQL qua Docker Compose.
- Flyway migrations chạy sạch từ đầu; Swagger UI và Postman collection kiểm chứng các endpoint lõi.

### Điều kiện nghiệm thu
- `mvn test` pass toàn bộ unit tests đã viết.
- Đăng ký/đăng nhập JWT hoạt động đúng RBAC; tạo/lấy/lọc công thức kèm upload Cloudinary thành công qua Postman.

---

## BATCH 03: Web Frontend – Core Platform

**Mục tiêu:** Khởi tạo Next.js App Router và hoàn thiện trải nghiệm Website Editorial Food cốt lõi cho `GUEST` và `USER` (khám phá, xem chi tiết, tìm kiếm lọc, tài khoản & yêu thích).

### Các Phase & Nhiệm vụ
- **Phase 3.1 – Scaffold Next.js & Design System Foundation:**
  - Khởi tạo dự án Next.js + TypeScript + Tailwind CSS, cấu hình font chữ, bảng màu COOKLY (`#F5EFE4`, `#FFFFFF`, `#87977A`, `#D9825B`, `#F0D58B`, `#302D27`, `#817A70`).
  - Thiết lập Axios instance (interceptors xử lý token/refresh), TanStack Query Provider, React Hook Form + Zod helpers.
- **Phase 3.2 – Editorial Home, Catalog & Search:**
  - Xây dựng Layout Header/Footer chuẩn tạp chí ẩm thực, Responsive Desktop/Tablet/Mobile Web.
  - Trang chủ Editorial giới thiệu công thức nổi bật, danh mục món ăn.
  - Trang danh sách & Search/Filter (từ khóa, danh mục, độ khó, thời gian nấu).
- **Phase 3.3 – Recipe Detail & Nutrition View:**
  - Trang chi tiết công thức với ảnh lớn, thông tin thời gian/khẩu phần, danh sách nguyên liệu, các bước nấu chi tiết và bảng Nutrition Information.
- **Phase 3.4 – Auth Pages, User Profile & Favorites:**
  - Trang Đăng nhập, Đăng ký, User Profile và bộ sưu tập Favorites.

### Deliverables
- `web/` chạy hoàn chỉnh luồng người dùng cốt lõi kết nối Backend thật.

### Điều kiện nghiệm thu
- Giao diện tuân thủ đúng `DESIGN_SYSTEM.md`, hiển thị tốt trên Desktop, Tablet và Mobile Web.
- Toàn bộ luồng auth, duyệt công thức, lọc, xem chi tiết và lưu Favorites hoạt động thông suốt không lỗi console/hydration.

---

## BATCH 04: Admin Dashboard & Excel Import

**Mục tiêu:** Xây dựng khu vực Admin Dashboard tích hợp trong Website và hoàn thiện toàn bộ hệ thống **ZIP / Excel 4-sheet Recipe Import** + **Content Moderation** trên cả Backend và Web.

### Các Phase & Nhiệm vụ
- **Phase 4.1 – Backend Admin Management & Moderation APIs:**
  - API quản lý User (`User Management`), Category (`Category Management`), Ingredient (`Ingredient Management`), Recipe lifecycle (`DRAFT`, `PENDING_REVIEW`, `PUBLISHED`, `REJECTED`, `ARCHIVED`).
  - API thống kê tổng quan cho Admin Dashboard và hàng đợi kiểm duyệt (`Content Moderation`).
- **Phase 4.2 – Backend ZIP / Excel Import Engine:**
  - Xử lý giải nén an toàn `cookly_recipes_import.zip`, đọc 4 sheet (`Recipes`, `Ingredients`, `CookingSteps`, `RecipeImages`), đối chiếu ảnh trong `images/`.
  - Kiểm tra dữ liệu, phát hiện trùng lặp qua `recipe_code` (phân biệt Create mới vs Update công thức hiện có), trả dữ liệu Preview.
  - Xác nhận Import: upload ảnh lên Cloudinary, lưu transactional vào PostgreSQL ở trạng thái `DRAFT` hoặc `PENDING_REVIEW` (tuyệt đối không tự Publish), ghi nhận `import_batches` & `import_batch_items`.
- **Phase 4.3 – Web Admin Dashboard UI:**
  - Guard phân quyền `ADMIN` trên Next.js, layout Admin Dashboard đồng bộ thương hiệu COOKLY.
  - Giao diện quản lý User, Category, Ingredient, danh sách công thức & thao tác duyệt/từ chối/publish.
- **Phase 4.4 – Web ZIP Import Wizard & Lịch sử Import:**
  - Màn hình upload ZIP, hiển thị bảng Preview (dữ liệu hợp lệ, cảnh báo cập nhật theo `recipe_code`, danh sách lỗi theo dòng/sheet, trạng thái ảnh), nút xác nhận Import và màn hình lịch sử Import.

### Deliverables
- Hệ thống Admin Dashboard đầy đủ và luồng Import ZIP/Excel end-to-end hoạt động thực tế.

### Điều kiện nghiệm thu
- Import thành công file ZIP mẫu gồm đủ 4 sheet và thư mục ảnh; phát hiện đúng lỗi thiếu ảnh/sai `recipe_code`/trùng lặp ở bước Preview.
- Công thức sau Import luôn ở `DRAFT`/`PENDING_REVIEW`, chỉ hiển thị công khai sau khi Admin phê duyệt Publish; cập nhật lại cùng `recipe_code` hoạt động chính xác.
- JUnit test bao phủ đầy đủ logic parser, validator và upsert của Import Engine.

---

## BATCH 05: Web Advanced Features

**Mục tiêu:** Hoàn thiện toàn bộ các tính năng nâng cao trên Backend và Website để hoàn tất 100% phạm vi nghiệp vụ phía Web.

### Các Phase & Nhiệm vụ
- **Phase 5.1 – Reviews, Comments & Community:**
  - Backend + Web UI cho đánh giá sao (`Reviews`), bình luận phân cấp (`Comments`), khu vực cộng đồng (`Community`) và báo cáo/kiểm duyệt nội dung vi phạm.
- **Phase 5.2 – Smart Ingredient Search & Nutrition Enhancement:**
  - Backend truy vấn thông minh theo tập nguyên liệu sẵn có (`Smart Ingredient Search`), tính tỷ lệ nguyên liệu khớp/thiếu; Web UI nhập nguyên liệu từ tủ lạnh.
- **Phase 5.3 – Meal Planner & Shopping List:**
  - Backend + Web UI lập thực đơn theo ngày/tuần (`Meal Planner`) và tạo/tổng hợp danh sách đi chợ (`Shopping List`) từ kế hoạch bữa ăn hoặc công thức.
- **Phase 5.4 – Web Cooking Mode, Cooking Timer & Notifications:**
  - Chế độ nấu tập trung trên Web (`Cooking Mode`), đồng hồ đếm ngược (`Cooking Timer`) và trung tâm thông báo trong ứng dụng (`Notification`).

### Deliverables
- Toàn bộ 23 nhóm chức năng nghiệp vụ hoàn chỉnh trên Backend và Website.

### Điều kiện nghiệm thu
- Tất cả tính năng nâng cao hoạt động end-to-end giữa Next.js và Spring Boot/PostgreSQL.
- Không còn placeholder hay mock data trong luồng nghiệp vụ Web & Admin.

---

## BATCH 06: Web Release & Mobile Preparation

**Mục tiêu:** Củng cố chất lượng, bảo mật, hiệu năng, triển khai Website lên môi trường chạy thực tế và chuẩn hóa hợp đồng API để sẵn sàng cho Mobile App.

### Các Phase & Nhiệm vụ
- **Phase 6.1 – Web & Backend Hardening:**
  - Rà soát bảo mật (CORS, JWT expiration, file upload validation, rate limiting cơ bản, SQL/XSS guard), tối ưu query N+1 và index PostgreSQL.
  - Kiểm thử hồi quy toàn bộ tính năng Web + Admin Dashboard.
- **Phase 6.2 – Production Readiness & Web Release:**
  - Đóng gói Docker Compose / deployment configs, cấu hình biến môi trường production, kiểm tra SEO/metadata cho trang công thức Website.
  - Phát hành và nghiệm thu phiên bản Website chính thức.
- **Phase 6.3 – Mobile API Contract Readiness:**
  - Kiểm tra lại Swagger/OpenAPI spec và Postman collection cho các API phục vụ Mobile (refresh token flow cho mobile, push token registration endpoint, lightweight payload cho Cooking Mode/Shopping List).
  - Rà soát thiết kế màn hình Mobile theo `DESIGN_SYSTEM.md`.

### Deliverables
- Website & Backend ở trạng thái sẵn sàng phát hành; tài liệu OpenAPI & Postman đầy đủ cho team Mobile.

### Điều kiện nghiệm thu
- Toàn bộ test suite Backend pass; luồng End-to-End Web/Admin được nghiệm thu đầy đủ.
- API Contract ổn định, không cần sửa kiến trúc lõi khi bước vào Batch 07.

---

## BATCH 07: Mobile App – Core Development

**Mục tiêu:** Khởi tạo ứng dụng React Native + Expo và hoàn thiện các luồng cốt lõi của trợ lý nấu ăn trên Android và iOS, kết nối vào Backend đã sẵn sàng.

### Các Phase & Nhiệm vụ
- **Phase 7.1 – Scaffold Expo & Kiến trúc Client Mobile:**
  - Khởi tạo dự án Expo + TypeScript + Expo Router.
  - Cấu hình Zustand, TanStack Query, Axios, React Hook Form + Zod, Expo SecureStore (lưu JWT an toàn).
  - Thiết lập theme tokens từ `DESIGN_SYSTEM.md` tối ưu màn hình di động.
- **Phase 7.2 – Authentication & Navigation:**
  - Luồng Onboarding / Đăng nhập / Đăng ký / Tự động refresh token qua SecureStore.
  - Bottom Tab Navigation tối ưu thao tác một tay (thumb-zone).
- **Phase 7.3 – Khám phá, Tìm kiếm & Chi tiết công thức Mobile:**
  - Màn hình Home, Search & Filter, danh mục món ăn, chi tiết công thức với checklist nguyên liệu và các bước nấu thân thiện màn hình nhỏ.
- **Phase 7.4 – Favorites & User Profile:**
  - Lưu/bỏ lưu công thức yêu thích đồng bộ thời gian thực với Web, màn hình User Profile.

### Deliverables
- Ứng dụng `mobile/` chạy mượt trên Android & iOS (Expo Go / Development Build) kết nối chung Backend với Web.

### Điều kiện nghiệm thu
- Đăng nhập cùng tài khoản giữa Web và Mobile thấy chung Favorites, Profile và dữ liệu công thức.
- Trải nghiệm thao tác một tay mượt mà, xử lý tốt trạng thái loading/empty/network error.

---

## BATCH 08: Mobile App – Advanced Features

**Mục tiêu:** Hoàn thiện các tính năng trợ lý vào bếp chuyên sâu trên Mobile App: Cooking Mode, Cooking Timer, Meal Planner, Shopping List, Smart Ingredient Search, Community & Push Notifications.

### Các Phase & Nhiệm vụ
- **Phase 8.1 – Cooking Mode & Cooking Timer:**
  - Giao diện **Cooking Mode** toàn màn hình, chữ lớn dễ đọc khi đang đứng bếp, chuyển bước nhanh bằng cử chỉ/nút lớn.
  - Tích hợp **Cooking Timer** đa bộ đếm theo bước nấu với cảnh báo hoàn tất.
- **Phase 8.2 – Meal Planner & Shopping List Mobile:**
  - Quản lý Meal Planner theo ngày/tuần và Shopping List tiện dụng khi đi chợ (nhóm nguyên liệu, đánh dấu nhanh).
- **Phase 8.3 – Smart Ingredient Search, Reviews, Comments & Community:**
  - Tìm món theo nguyên liệu đang có; đánh giá, bình luận và tương tác cộng đồng trên Mobile.
- **Phase 8.4 – Expo Notifications Integration:**
  - Đăng ký device push token với Backend, nhận và điều hướng khi nhấn Push Notification (nhắc lịch nấu ăn, tương tác mới).

### Deliverables
- Mobile App hoàn thiện 100% tính năng đã chốt.

### Điều kiện nghiệm thu
- Toàn bộ 23 nhóm chức năng đồng bộ dữ liệu hai chiều giữa Mobile App, Website và PostgreSQL qua một Backend duy nhất.
- Cooking Timer và Expo Notifications hoạt động ổn định trên thiết bị thật/emulator hỗ trợ.

---

## BATCH 09: Final Testing & Production Release

**Mục tiêu:** Kiểm thử tích hợp toàn hệ thống đa nền tảng (Backend + Web + Admin + Mobile), tối ưu hiệu năng, nghiệm thu bảo mật và phát hành Production đồng bộ.

### Các Phase & Nhiệm vụ
- **Phase 9.1 – System Integration & Cross-Platform Testing:**
  - Kiểm thử luồng chéo (ví dụ: Admin import công thức trên Web → Publish → Người dùng tìm thấy ngay trên Mobile & lưu Meal Planner → Đồng bộ Shopping List trên Web).
  - Rà soát regression test cho Backend (JUnit/Mockito), Web và Mobile.
- **Phase 9.2 – Performance, Security & Observability Audit:**
  - Kiểm tra tải API, tối ưu ảnh Cloudinary (responsive format/size), rà soát log, healthcheck và cấu hình bảo mật production.
- **Phase 9.3 – Production Deployment & Handover:**
  - Triển khai đồng bộ Backend, Database migration, Website và build phát hành Mobile App (EAS/Store readiness).
  - Cập nhật hoàn tất tài liệu vận hành và bảng `IMPLEMENTATION_STATUS.md`.

### Deliverables
- Hệ sinh thái Cookly hoàn chỉnh sẵn sàng vận hành thực tế trên cả Website và Mobile App.

### Điều kiện nghiệm thu
- Không còn lỗi nghiêm trọng (Blocker/Critical) trên toàn hệ thống.
- Tài liệu, mã nguồn, test và quy trình vận hành được bàn giao đầy đủ.
