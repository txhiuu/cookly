# COOKLY — BATCH 04 / WP04-D0
# Admin Dashboard & Catalog Management — Design Specification

> **Trạng thái:** DESIGN REVIEW (WP04-D0)  
> **Thương hiệu:** COOKLY — *"Mỗi món ngon – Một câu chuyện"*  
> **Phong cách:** Warm Modern • Editorial Food • Premium Minimalist  
> **Mục tiêu kỹ thuật:** Next.js 16.5.3 App Router • React 19.3.1 • TypeScript • Tailwind CSS 4.3.3  
> **Phạm vi:** Tài liệu đặc tả thiết kế & Audit trước khi triển khai `WP04-D`. Không chỉnh sửa `web/src/`, `backend/`, `docs/`, hoặc database.

---

## 1. Design Audit — Hiện trạng Design System & Thành phần tái sử dụng (Batch 03)

### 1.1. Tokens màu sắc & Typography hiện hữu (`web/src/app/globals.css`, `web/src/app/layout.tsx`)

Admin Dashboard & Catalog Management kế thừa toàn bộ semantic tokens của Batch 03 thay vì định nghĩa palette mới:

| Vai trò | CSS Variable (`globals.css`) | Hex thực tế | Quy chuẩn tương phản & sử dụng |
|---|---|---|---|
| Canvas nền trang | `--color-background` | `#F5EFE4` | Nền tổng thể vùng nội dung chính Admin. |
| Bề mặt chính | `--color-surface` | `#FFFFFF` | Sidebar, Topbar, KPI Cards, Bảng dữ liệu, Drawer/Modal, Input. |
| Bề mặt xen kẽ | `--color-surface-tint` | `#FAF7F2` | Table header row, zebra/hover row, card phụ, footer dialog. |
| Viền phân tách | `--color-border` | `#E9E1D5` | Viền 1px mảnh cho cards, bảng, sidebar (hạn chế drop-shadow). |
| Primary Action (Sage) | `--color-action-primary` / `--color-on-action-primary` | `#87977A` / `#211F1B` | Nút hành động chính (`+ Tạo mới`, `Lưu thay đổi`), đạt WCAG AA tương phản chữ đậm trên nền Sage. |
| Sage Ink / Tint | `--color-sage-ink` / `--color-sage-tint` | `#4E5B44` / `#EEF2EB` | Active nav item, badge `Đang hoạt động`, `PUBLISHED`, `ATTACHED`. |
| Secondary / Brand Accent (Terracotta) | `--color-action-secondary` / `--color-terracotta-ink` / `--color-terracotta-tint` | `#D9825B` / `#9A4D2B` / `#FBECE4` | Focus outline (`2px`), role badge `ADMIN`, nguồn `USER_SUBMISSION`, nút thử lại / điểm nhấn thứ cấp. |
| Warm Highlight (Butter Yellow) | `--color-butter` / `--color-butter-tint` / `--color-on-butter` | `#F0D58B` / `#FBF4DC` / `#302D27` | Cảnh báo nhẹ, trạng thái `PENDING_REVIEW`, `LOCKED`, `STAGED`, `UPLOAD_PENDING`. |
| Văn bản chính & phụ | `--color-text-primary` / `--color-text-secondary` / `--color-text-muted` | `#302D27` / `#817A70` / `#686158` | `#302D27` cho tiêu đề & cell chính; `#817A70` cho metadata lớn/placeholder; `#686158` cho caption nhỏ cần độ tương phản cao trên `#FAF7F2`. |
| Destructive / Lỗi (Warm Brick) | `--color-danger` / `--color-danger-ink` / `--color-danger-tint` | `#B84A39` / `#8E3022` / `#FAEBE8` | Xóa mềm, validation error, trạng thái `REJECTED`, `DISABLED`, `DELETE_FAILED`. |

**Typography:**
- **Editorial Headings (`Lora`):** Tiêu đề trang Admin (`typo-h1`), tên section chính (`typo-h2`), tiêu đề Empty/Error state.
- **UI, Bảng & Số liệu (`Plus Jakarta Sans`):** Toàn bộ nhãn sidebar, table header, cell, input, nút bấm; **bắt buộc bật `tabular-nums`** (`font-variant-numeric: tabular-nums`) cho KPI counters, `sortOrder`, `page/totalElements`, `version`, và timestamp.
- **Bo góc & Bóng đổ:** `--radius-control` (`0.6875rem` ≈ `11px`) cho button/input/nav-item; `--radius-card` (`1.125rem` ≈ `18px`) cho cards/table container/toast; `--radius-panel` (`1.25rem` = `20px`) cho modal/drawer; ưu tiên viền `#E9E1D5` và `--shadow-soft` (`0 4px 20px rgba(48, 45, 39, 0.05)`).

### 1.2. Thành phần Batch 03 tái sử dụng trực tiếp trong `WP04-D`

| Component / Module | Nguồn hiện tại | Cách tái sử dụng trong Admin (`WP04-D`) |
|---|---|---|
| `Button`, `buttonVariants` | `web/src/components/ui/button.tsx` | Đủ 5 variants (`primary`, `secondary`, `outline`, `ghost`, `danger`), `sm`/`md`/`lg`, trạng thái `isLoading`. |
| `IconButton` | `web/src/components/ui/icon-button.tsx` | Đóng drawer/modal (`close`), mở/đóng sidebar mobile (`menu`), nút icon bảng có `aria-label` bắt buộc. |
| `Badge`, `StatusBadge` | `web/src/components/ui/badge.tsx` | Badge `PUBLISHED`, `PENDING_REVIEW`, `DRAFT`, `REJECTED`, và dùng `Badge` variants (`sage`, `neutral`, `butter`, `terracotta`, `danger`) cho `active`/`inactive` và `IngredientGroup`. |
| `Card`, `CardHeader`, `CardContent`, `CardFooter` | `web/src/components/ui/card.tsx` | Khung KPI Dashboard, Queue card, Filter toolbar container, Mobile item cards. |
| `Input`, `SearchInput`, `Select`, `Textarea`, `Checkbox`, `FormField` | `web/src/components/ui/*.tsx` | Đầy đủ form controls có `aria-invalid`, double-chevron fix ở `Select`, label/hint/error role `alert`. |
| `Skeleton`, `EmptyState`, `ErrorState`, `FeedbackBanner`, `ToastProvider` | `web/src/components/ui/*.tsx` | Tái sử dụng đồng bộ cho toàn bộ Loading, Empty, Forbidden/Error, Feedback inline và Toast góc dưới phải. |
| `CloudinaryImage` | `web/src/components/ui/cloudinary-image.tsx` | Render thumbnail an toàn cho `imageUrl` danh mục/nguyên liệu. |
| `AuthProvider` / `useAuth`, `apiClient`, `errors.ts` | `web/src/components/providers/AuthProvider.tsx`, `web/src/lib/api-client.ts` | Access token in-memory, auto single-flight refresh, cross-tab sync, chuẩn hóa `ErrorResponsePayload` (`errorCode`, `fieldErrors`). |
| `media-api.ts` | `web/src/features/media/media-api.ts` | Đã hỗ trợ `CATEGORY_IMAGE` & `INGREDIENT_IMAGE` upload + validate magic bytes & MIME client-side (tối đa 5 MB). |

**Thành phần mới cần bổ sung ở `WP04-D` (khi triển khai thật):**
- `AdminShell` (`AdminSidebar`, `AdminTopbar`, `AdminBreadcrumbs`, `AdminAccessGate`).
- `DataTable` / `ResponsiveTableShell` theo phong cách Warm Minimalist.
- `SlideOverDrawer` & `ConfirmDialog` (có focus trap, `Esc` to close, restore focus, `aria-modal="true"`).
- `UnitTagInput` cho `allowedUnits` của Nguyên liệu (đảm bảo `defaultUnit` luôn hiển thị đầu tiên).

---

## 2. API Capability & Security Audit Matrix

> **Nguyên tắc bảo mật:** Backend Spring Security (`SecurityConfig`: `requestMatchers("/api/v1/admin/**").hasRole("ADMIN")`) kết hợp `@PreAuthorize("hasRole('ADMIN')")` và PostgreSQL-backed `CooklyUserPrincipal` là **nguồn xác thực quyền cuối cùng**. Admin guard phía Next.js chỉ phục vụ trải nghiệm UI (hiển thị skeleton khi hydrating, nhắc đăng nhập khi `401`, hiển thị màn hình `403` thân thiện khi user thiếu `ROLE_ADMIN`), không bao giờ là rào cản bảo mật độc lập.

| Màn hình | API Endpoint | Method | Request / Query / Validation Rules (Backend thực tế) | Response DTO & Field chính | Permission | Hành động hỗ trợ / Giới hạn thực tế |
|---|---|---|---|---|---|---|
| **Auth Guard / Shell** | `/api/v1/auth/me` | `GET` | Session cookie + Bearer JWT | `ApiResponse<UserResponse>` (`id`, `email`, `fullName`, `avatarUrl`, `roles`, `status`) | Authenticated | Xác định hiển thị UX shell; mọi call `/admin/**` vẫn do Backend quyết định 401/403. |
| **Admin Dashboard** | `/api/v1/admin/dashboard/summary` | `GET` | Query `queueLimit` (`int`, `@Min(1)`, `@Max(20)`, default `5`) | `ApiResponse<AdminDashboardSummaryResponse>`: `recipes` (`totalNonDeleted`, `draft`, `pendingReview`, `published`, `rejected`, `archived`, `softDeleted`, `bySource.{manual,imported,userSubmission}`), `users` (`total`, `active`, `locked`, `disabled`, `emailVerified`, `activeAdmins`), `catalog` (`totalCategories`, `activeCategories`, `inactiveCategories`, `totalIngredients`, `activeIngredients`, `inactiveIngredients`), `media` (`totalAssets`, `uploadPending`, `staged`, `attached`, `deletePending`, `deleted`, `deleteFailed`), `pendingReviewQueue` (`RecipeSummaryResponse[]`) | `ROLE_ADMIN` | **Read-only.** Hiển thị KPI và hàng đợi `PENDING_REVIEW` cũ nhất. Không tự bịa KPI doanh thu, lượt xem, rating hay nút Approve/Reject giả tại WP04-D. |
| **Category List** | `/api/v1/admin/categories` | `GET` | `q` (`<= 100` chars, code/name/slug), `active` (`true`/`false`/omit), `page` (`>= 0`, def `0`), `size` (`1..100`, def `20`), `sort` (`sortOrder`, `name`, `code`, `slug`, `active`, `createdAt`, `updatedAt`, def `sortOrder,asc` + `name,asc`) | `ApiResponse<List<CategoryResponse>>` + `PageMeta` (`id`, `code`, `name`, `slug`, `description`, `imageUrl`, `imagePublicId`, `sortOrder`, `active`, `createdAt`, `updatedAt`) | `ROLE_ADMIN` | **Read + Filter + Sort + Pagination.** Không hiển thị bản ghi đã xóa mềm; không có endpoint Restore hoặc Reorder hàng loạt. |
| **Category Detail** | `/api/v1/admin/categories/{id}` | `GET` | Path `id` (`UUID`) | `ApiResponse<CategoryResponse>` | `ROLE_ADMIN` | **Read.** `404` nếu không tồn tại hoặc đã xóa mềm. |
| **Create Category** | `/api/v1/admin/categories` | `POST` | JSON `CreateCategoryRequest`: `code` (req, `<=50`, `^[A-Za-z0-9][A-Za-z0-9_-]*$`), `name` (req, `<=100`, no HTML), `slug` (opt, kebab-case `<=120`), `description` (opt, `<=2000`, no HTML), `imageUrl` (opt, `<=2048`, HTTP/S), `imagePublicId` (opt, `<=255`), `sortOrder` (opt `>=0`, def `0`), `active` (opt, def `true`) | `201 Created` + `ApiResponse<CategoryResponse>`; `409`: `CATEGORY_CODE_ALREADY_EXISTS`, `CATEGORY_NAME_ALREADY_EXISTS`, `CATEGORY_SLUG_ALREADY_EXISTS` | `ROLE_ADMIN` | **Create.** Auto-sinh `slug` từ `name` nếu để trống; chuẩn hóa `code` uppercase trên server. |
| **Edit Category** | `/api/v1/admin/categories/{id}` | `PUT` | Path `id` + JSON `UpdateCategoryRequest` (cùng ràng buộc `CreateCategoryRequest`; `active` null giữ nguyên cũ) | `200 OK` + `ApiResponse<CategoryResponse>`; `404`, `409` | `ROLE_ADMIN` | **Update (Full replacement).** Giải phóng ảnh cũ tự động nếu đổi `imagePublicId`. |
| **Toggle Category Status** | `/api/v1/admin/categories/{id}/status` | `PATCH` | JSON `UpdateCategoryStatusRequest` (`@NotNull Boolean active`) | `200 OK` + `ApiResponse<CategoryResponse>` | `ROLE_ADMIN` | **Enable / Disable.** Ẩn khỏi lựa chọn mới mà không làm hỏng recipe đang tham chiếu. |
| **Soft Delete Category** | `/api/v1/admin/categories/{id}` | `DELETE` | Path `id` (`UUID`) | `200 OK` + `ApiResponse<Void>`; `409 CATEGORY_IN_USE` nếu còn recipe non-deleted đang dùng | `ROLE_ADMIN` | **Soft Delete.** Giải phóng `code`/`name`/`slug` để tái sử dụng; **không có Restore**. |
| **Ingredient List** | `/api/v1/admin/ingredients` | `GET` | `q` (khi khác rỗng bắt buộc **2..100** chars), `ingredientGroup` (enum token `<=60`), `active` (`true`/`false`/omit), `page` (`>=0`), `size` (`1..100`), `sort` (`name`, `code`, `ingredientGroup`, `active`, `createdAt`, `updatedAt`, def `name,asc` — *lưu ý: khi có `q` và `active != false`, backend sắp xếp theo độ tương đồng `pg_trgm` và bỏ qua `sort`*) | `ApiResponse<List<IngredientResponse>>` + `PageMeta` (`id`, `code`, `name`, `normalizedName`, `ingredientGroup`, `defaultUnit`, `allowedUnits`, `imageUrl`, `imagePublicId`, `active`, `createdAt`, `updatedAt`) | `ROLE_ADMIN` | **Read + Search + Filter + Pagination + Conditional Sort.** UI cần chặn query `q` 1 ký tự và ghi chú rõ khi sort theo relevance. Không có Bulk Upsert / Restore. |
| **Ingredient Detail** | `/api/v1/admin/ingredients/{id}` | `GET` | Path `id` (`UUID`) | `ApiResponse<IngredientResponse>` | `ROLE_ADMIN` | **Read.** |
| **Create Ingredient** | `/api/v1/admin/ingredients` | `POST` | JSON `CreateIngredientRequest`: `code` (req `<=60`, `^[A-Za-z0-9][A-Za-z0-9_-]*$`), `name` (req `<=120`, no HTML), `ingredientGroup` (opt `IngredientGroup`, def `OTHER`), `defaultUnit` (req `<=30`, no HTML), `allowedUnits` (opt `<=30` items, mỗi item non-blank `<=30`), `imageUrl` (`<=2048`), `imagePublicId` (`<=255`), `active` (opt, def `true`) | `201 Created` + `ApiResponse<IngredientResponse>`; `409`: `INGREDIENT_CODE_ALREADY_EXISTS`, `INGREDIENT_NAME_ALREADY_EXISTS` | `ROLE_ADMIN` | **Create.** Server tự sinh `normalizedName` (bỏ dấu tiếng Việt) và luôn chèn/giữ `defaultUnit` đứng đầu `allowedUnits`. |
| **Edit Ingredient** | `/api/v1/admin/ingredients/{id}` | `PUT` | Path `id` + JSON `UpdateIngredientRequest` (cùng rule) | `200 OK` + `ApiResponse<IngredientResponse>`; `404`, `409` | `ROLE_ADMIN` | **Update (Full replacement).** |
| **Toggle Ingredient Status** | `/api/v1/admin/ingredients/{id}/status` | `PATCH` | JSON `UpdateIngredientStatusRequest` (`@NotNull Boolean active`) | `200 OK` + `ApiResponse<IngredientResponse>` | `ROLE_ADMIN` | **Enable / Disable.** |
| **Soft Delete Ingredient** | `/api/v1/admin/ingredients/{id}` | `DELETE` | Path `id` (`UUID`) | `200 OK` + `ApiResponse<Void>`; `409 INGREDIENT_IN_USE` nếu có `RecipeIngredient` thuộc recipe non-deleted đang dùng | `ROLE_ADMIN` | **Soft Delete.** Giải phóng `code`/`normalizedName`; **không có Restore**. |
| **Catalog Media Staging** | `/api/v1/media/images` & `/api/v1/media/images/staged/{assetId}` | `POST` / `DELETE` | `file` (JPEG/PNG/static WebP <= 5 MB) + `scope=CATEGORY_IMAGE` hoặc `INGREDIENT_IMAGE` | `MediaUploadResponse` (`assetId`, `publicId`, `imageUrl`, `width`, `height`, `bytes`) | `ROLE_ADMIN` | Upload ảnh danh mục/nguyên liệu vào staging trước khi Save form; dọn rác khi admin hủy form. |

---

## 3. UI/UX & Component Specification

### 3.1. Screen A — Admin Shell (`/admin/**`)

1. **Cấu trúc bố cục tổng thể:**
   - **Desktop (`>= 1024px`):** Bố cục 2 vùng trên nền canvas `#F5EFE4`:
     - **Sidebar cố định (`264px`)** bên trái nền `#FFFFFF`, viền phải `1px solid #E9E1D5`, gồm:
       - Brand block: `COOKLY` (Lora SemiBold `22px`) + badge nhỏ `Admin Studio` (Sage tint `#EEF2EB`).
       - Nhóm điều hướng tách rõ **hoạt động hiện tại (WP04-D)** và **lộ trình sắp mở (WP04-E / WP04-F)** để tránh tính năng giả:
         - **TỔNG QUAN:** `Dashboard` (`/admin`) — active trong WP04-D.
         - **DANH MỤC HỆ THỐNG:** `Categories` (`/admin/categories`), `Ingredients` (`/admin/ingredients`) — active trong WP04-D.
         - **LỘ TRÌNH ADMIN:** `Recipes` (tag `WP04-E`, disabled/aria-disabled), `Users` (tag `WP04-E`, disabled), `Import Recipes` (tag `WP04-F`, disabled).
       - Chân sidebar:
         - Liên kết `Quay lại Cookly` (`/`) thoát ra website biên tập công khai.
         - Card tài khoản Admin hiện tại (`fullName`, avatar initials chữ cái đầu nền `#EEF2EB`, badge `ADMIN` nền `#FBECE4`, liên kết nhanh tới `/profile` và nút `Đăng xuất`).
     - **Vùng làm việc chính (`flex-1`, `max-width: 1280px` bên trong vùng mở rộng):**
       - **Sticky Admin Topbar (`64px`, `bg-surface/95`, viền dưới `#E9E1D5`):** Breadcrumb (`Admin / ...`), nút mở Menu trên mobile/tablet (`< 1024px`), và chip thông tin quyền (`RBAC: ROLE_ADMIN`).
       - **Content Container:** Padding `24px` (`sm: 24px`, `lg: 32px`).
   - **Tablet (`768px – 1023px`) & Mobile (`< 768px`):**
     - Sidebar ẩn mặc định; Topbar hiển thị nút `Menu` (`40x40px`) mở **Slide-over Navigation Drawer** phủ backdrop ấm `rgba(48, 45, 39, 0.35)` (khóa `Esc` để đóng, trả focus về nút toggle).
2. **Trạng thái Auth & Forbidden:**
   - **Hydrating:** Khung Shell skeleton nhẹ.
   - **401 Unauthenticated:** Card `ErrorState`/`FeedbackBanner` ấm mời đăng nhập lại kèm CTA tới `/login?next=/admin`.
   - **403 Forbidden (đăng nhập bằng tài khoản `USER` thường hoặc Backend trả `403`):** Card cảnh báo quyền truy cập với biểu tượng Shield, giải thích tài khoản hiện tại chỉ có quyền thành viên và backend chặn mọi API `/api/v1/admin/**`, kèm 2 nút `Quay lại Cookly` (`/`) và `Xem hồ sơ` (`/profile`).

### 3.2. Screen B — Admin Dashboard (`/admin`)

- **Header:** Tiêu đề `Lora 30px` *"Bảng điều hành quản trị"*, phụ đề ngắn + Bộ chọn `Giới hạn hàng đợi` (`5` / `10` / `20` khớp `queueLimit=1..20`) và nút `Làm mới số liệu`.
- **Hàng 1 — 4 Khối Thống kê cốt lõi (2x2 trên Tablet, 4 cột `xl`, 1 cột Mobile):**
  1. **Công thức (`recipes`):** Số lớn `totalNonDeleted` (`tabular-nums`), mô tả chia chi tiết 6 badge nhỏ gọn theo đúng API: `published` (Sage), `pendingReview` (Butter), `draft` (Neutral), `rejected` (Danger), `archived` (Outline), `softDeleted` (Muted text note). Phía dưới là thanh **Nguồn tạo (`bySource`)**: `Thủ công (manual)`, `Nhập Excel (imported)`, `Cộng đồng (userSubmission)` hiển thị tỷ lệ thanh ngang + số đếm chính xác.
  2. **Người dùng (`users`):** Số lớn `total`, phân rã `active`, `emailVerified`, `activeAdmins` (Terracotta tint), cùng chỉ số cần lưu ý `locked` & `disabled`.
  3. **Danh mục & Nguyên liệu (`catalog`):** Chia 2 hàng số trực diện: `Danh mục` (`activeCategories / totalCategories` + số `inactiveCategories` đang ẩn) và `Nguyên liệu` (`activeIngredients / totalIngredients` + số `inactiveIngredients` đang ẩn), gắn link action tới `/admin/categories` và `/admin/ingredients`.
  4. **Media & Lưu trữ (`media`):** Số lớn `totalAssets`, nhóm trạng thái sạch (`attached`, `staged`, `deleted`) và nhóm cần giám sát (`uploadPending`, `deletePending`, `deleteFailed`). Nếu `deleteFailed > 0`, tự động bật thẻ nhấn nhẹ `--color-danger-tint` để cảnh báo admin theo dõi cleanup worker.
- **Hàng 2 — Hàng đợi công thức chờ duyệt (`pendingReviewQueue`) + Điều hướng nhanh (`Quick Actions`):**
  - Bảng / Danh sách gọn tối đa `queueLimit` công thức `PENDING_REVIEW` cũ nhất: hiển thị Ảnh bìa (`44x44`), Tiêu đề & `recipeCode`, Danh mục & Tác giả, Nguồn (`MANUAL`/`IMPORT`/`USER_SUBMISSION`), Thời gian tạo & tổng phút nấu, trạng thái `Chờ duyệt`.
  - Gắn thông báo trung thực *"Thao tác Duyệt / Từ chối chi tiết sẽ mở khóa ở WP04-E (Quản lý Công thức)"* thay vì đặt nút Approve/Reject giả.
  - Khối **Tác vụ nhanh (WP04-D):** 4 card dẫn thẳng tới `Quản lý Danh mục`, `Thêm Danh mục mới`, `Quản lý Nguyên liệu`, `Thêm Nguyên liệu mới` (và các mục Roadmap `WP04-E`/`WP04-F` hiển thị mờ rõ ràng).
- **States:**
  - `Loading`: Skeleton matching 4 KPI cards + 5 queue rows.
  - `Empty Queue`: Card `EmptyState` (*"Không có công thức nào đang chờ duyệt"*).
  - `All-Zero Catalog`: Banner gợi ý chuyển sang tạo danh mục / nguyên liệu đầu tiên.
  - `API Error / Data Unavailable`: `ErrorState` kèm mã lỗi chuẩn hóa từ Backend + nút `Thử lại`.

### 3.3. Screen C — Category Management (`/admin/categories`)

- **Phân biệt hành động bắt buộc:**
  1. **Read (Danh sách & Chi tiết):** Toolbar lọc gồm:
     - `SearchInput`: Tìm theo tên, mã (`code`), hoặc slug (tối đa 100 ký tự).
     - `Select` Trạng thái hiển thị: `Tất cả trạng thái`, `Đang hoạt động (active=true)`, `Đang ẩn (active=false)`.
     - `Select` Sắp xếp (`ADMIN_SORT_FIELDS`): `Thứ tự ưu tiên (sortOrder ↑)`, `Tên (A → Z)`, `Tên (Z → A)`, `Mã danh mục (A → Z)`, `Cập nhật mới nhất (updatedAt ↓)`, `Trạng thái hiển thị`.
     - CTA chính: `+ Tạo danh mục` (`Button variant="primary"`).
  2. **Bảng dữ liệu (Desktop `>= 1024px`) / Card danh sách (Tablet & Mobile `< 1024px`):**
     - Cột: `Danh mục` (Ảnh 40x40 + `name` + `description` 1 dòng rút gọn) | `Mã` (`code` badge trung tính) | `Slug` | `Thứ tự` (`sortOrder`, `tabular-nums`) | `Trạng thái` (`StatusBadge`: `Hiển thị` / `Đang ẩn`) | `Cập nhật` (`updatedAt` 2 dòng ngày/giờ gọn) | `Thao tác` (`Sửa`, `Ẩn`/`Hiện` gọi `PATCH /{id}/status`, `Xóa mềm`).
     - Footer phân trang: `Trang X / Y • Tổng N danh mục`, điều hướng `← Trước` / số trang / `Sau →` (khi triển khai React ở `WP04-D` sẽ gắn thêm chọn `size` `10` / `20` / `50` trong khoảng `1..100`).
  3. **Drawer Tạo mới & Chỉnh sửa Category (`Create` / `Update`):**
     - Chế độ Drawer bên phải (`520px`, full-screen trên mobile `< 640px`), giữ context bảng phía sau.
     - Các trường khớp `CreateCategoryRequest` / `UpdateCategoryRequest`:
       - `Mã danh mục (code)` * (tối đa 50 ký tự, `A-Z`, `0-9`, `_`, `-`; hiển thị ghi chú server tự viết hoa).
       - `Tên danh mục (name)` * (tối đa 100 ký tự, không HTML).
       - `Slug (tùy chọn)` (kebab-case `<= 120`; nếu bỏ trống hiển thị preview *"Tự động tạo từ tên trên server"*).
       - `Thứ tự ưu tiên (sortOrder)` (`integer >= 0`, mặc định `0`, giải thích chỉ dùng để sắp xếp hiển thị chứ không có API kéo thả reorder).
       - `Trạng thái hiển thị` (`Checkbox active`: bật mặc định khi tạo).
       - `Mô tả` (`Textarea <= 2000`, đếm ký tự trực tiếp).
       - `Hình ảnh danh mục`: Hỗ trợ tải ảnh trực tiếp (`POST /api/v1/media/images?scope=CATEGORY_IMAGE`, JPG/PNG/WebP <= 5MB) lấy `imageUrl` + `imagePublicId`, hoặc dán URL HTTP/HTTPS hợp lệ, có nút `Gỡ ảnh` (xóa asset staged nếu vừa tải lên ở form hiện tại).
     - Validation inline theo field + hiển thị lỗi `409 Conflict` (`CATEGORY_CODE_ALREADY_EXISTS`, `CATEGORY_NAME_ALREADY_EXISTS`, `CATEGORY_SLUG_ALREADY_EXISTS`) ngay dưới trường bị trùng.
  4. **Confirmation Dialog cho Soft Delete (`DELETE /api/v1/admin/categories/{id}`):**
     - Dialog xác nhận tách biệt hoàn toàn với nút `Bật/Tắt`.
     - Giải thích rõ hệ quả: Danh mục sẽ bị **xóa mềm** (`active=false`, ẩn khỏi danh sách và giải phóng `code`/`name`/`slug` để dùng lại); **hệ thống hiện chưa hỗ trợ Khôi phục (Restore)**.
     - Nếu Backend trả `409 CATEGORY_IN_USE`: giữ dialog hoặc chuyển thành `FeedbackBanner` lỗi giải thích *"Danh mục đang được gắn với công thức hoạt động nên không thể xóa mềm — bạn có thể dùng thao tác Tắt hiển thị (`PATCH /status`) để ẩn khỏi lựa chọn mới."*

### 3.4. Screen D — Ingredient Management (`/admin/ingredients`)

- **Phân biệt hành động bắt buộc:**
  1. **Read (Tìm kiếm, Lọc nhóm & Phân trang):** Toolbar lọc gồm:
     - `SearchInput`: Tìm theo tên không dấu / có dấu hoặc mã nguyên liệu. **Guard UX quan trọng:** Backend yêu cầu từ khóa khác rỗng dài **2–100 ký tự** (`400 SEARCH_KEYWORD_TOO_SHORT` nếu 1 ký tự), nên UI hiển thị hint nhẹ *"Nhập từ 2 ký tự trở lên để tìm"* khi gõ 1 ký tự và không gửi request lỗi lên server.
     - `Select` Nhóm (`ingredientGroup`): 12 nhóm chuẩn (`MEAT_SEAFOOD` Thịt & Hải sản, `VEGETABLE` Rau củ, `FRUIT` Trái cây, `SPICE` Gia vị khô, `HERB` Rau thơm, `GRAIN` Ngũ cốc & Tinh bột, `DAIRY` Sữa & Phô mai, `OIL_SAUCE` Dầu & Nước chấm, `EGG_TOFU` Trứng & Đậu phụ, `NUT_SEED` Hạt, `BEVERAGE` Đồ uống, `OTHER` Khác).
     - `Select` Trạng thái: `Tất cả`, `Đang hoạt động`, `Đang ẩn`.
     - `Select` Sắp xếp: `Tên (A → Z)`, `Mã (A → Z)`, `Nhóm nguyên liệu`, `Cập nhật mới nhất`. Khi đang lọc từ khóa `q` (và không chọn riêng `active=false`), dropdown Sắp xếp chuyển sang chế độ thông báo *"Đang xếp theo độ khớp tìm kiếm (pg_trgm)"* khớp đúng logic Backend.
     - CTA chính: `+ Tạo nguyên liệu`.
  2. **Bảng dữ liệu (Desktop) / Card danh sách (Tablet & Mobile):**
     - Cột: `Nguyên liệu` (Ảnh 40x40 + `name` + caption `normalizedName` đọc nhẹ để Admin thấy chuỗi chuẩn hóa tiếng Việt) | `Mã` (`code`) | `Nhóm` (`Badge` nhãn nhóm) | `Đơn vị tính` (`defaultUnit` nổi bật bằng Sage tint + danh sách `allowedUnits` chip nhỏ gọn, giới hạn hiển thị + badge `+N`) | `Hiển thị` (`StatusBadge` + quick `PATCH /{id}/status`) | `Hành động` (`Sửa`, `Ẩn/Hiện`, `Xóa mềm`).
     - Không hiển thị nút `Bulk Import/Upsert` hay `Restore`.
  3. **Drawer Tạo mới & Chỉnh sửa Ingredient:**
     - `Mã nguyên liệu (code)` * (tối đa 60 ký tự, `A-Z`, `0-9`, `_`, `-`).
     - `Tên hiển thị (name)` * (tối đa 120 ký tự, không HTML). Khi đang chỉnh sửa, hiển thị ô read-only `normalizedName` để minh bạch tên tìm kiếm không dấu do Backend tự sinh.
     - `Nhóm nguyên liệu (ingredientGroup)`: Select 12 giá trị `IngredientGroup`, mặc định `OTHER`.
     - `Đơn vị mặc định (defaultUnit)` * (tối đa 30 ký tự, ví dụ `gram`, `ml`, `quả`, `thìa cà phê`).
     - `Các đơn vị cho phép (allowedUnits)`: Tag chip input cho phép thêm tối đa 30 đơn vị (`<= 30` ký tự/đơn vị). Chip của `defaultUnit` được gắn nhãn `Mặc định` và tự động đặt đầu danh sách (khóa nút xóa chip mặc định để khớp quy tắc `IngredientServiceImpl` luôn giữ `defaultUnit` đầu `allowedUnits`).
     - `Trạng thái hiển thị` (`Checkbox active`).
     - `Hình ảnh nguyên liệu`: Upload JPG/PNG/WebP `<= 5 MB` qua `POST /api/v1/media/images?scope=INGREDIENT_IMAGE` hoặc URL HTTP/HTTPS.
  4. **Confirmation Dialog cho Soft Delete (`DELETE /api/v1/admin/ingredients/{id}`):**
     - Xác nhận rõ xóa mềm giải phóng `code` & `normalizedName`, không có Restore.
     - Bắt và hiển thị rõ `409 INGREDIENT_IN_USE` kèm gợi ý chuyển sang `Ẩn (active=false)` nếu nguyên liệu đang xuất hiện trong công thức.

---

## 4. Responsive Architecture Summary

| Breakpoint | Admin Shell | Dashboard | Categories & Ingredients |
|---|---|---|---|
| **Desktop (`>= 1280px` / target `1440px`)** | Sidebar trái cố định `260px` + Content area rộng tối đa `1280px` | Lưới KPI 4 cột đều nhau + Hàng đợi & Quick Actions tỷ lệ `1.9fr / 0.85fr` | Bảng đầy đủ cột không tràn ngang (`0px` overflow), filter 1 hàng ngang, Slide-over Drawer `520px` |
| **Tablet (`768px – 1023px`, target `834px`)** | Sidebar chuyển thành Drawer mở qua nút Menu ở Topbar | Lưới KPI 2x2 + Hàng đợi full-width | Hiển thị dạng **Card Grid 2 cột** với các nút hành động ngang (`Sửa`, `Ẩn`/`Bật`, `Xóa`); Filter cân 2 cột x 2 hàng gọn |
| **Mobile (`< 768px`, target `390px`)** | Drawer toàn chiều cao bên trái + Topbar 1 hàng gọn | KPI stack 1 cột, thanh source breakdown xếp dọc dễ chạm | Chuyển sang **Mobile Stacked Cards** với đầy đủ trạng thái, `defaultUnit`/`allowedUnits`, nút action min-height `44px`; Form Drawer full-screen |

---

## 5. UI/UX & Design System Review Summary (Internal Audit)

> **Minh bạch phương pháp đánh giá:** Phần đánh giá này được thực hiện nội bộ có cấu trúc bằng cách đối chiếu trực tiếp ảnh chụp màn hình trình duyệt thực tế (Chromium WebView ở 3 khung `1440x900`, `834x1024`, `390x844`) với `docs/DESIGN_SYSTEM.md`, `web/src/app/globals.css`, các primitive trong `web/src/components/ui/**` và contract Backend WP04-B. Không phát sinh việc gửi ra công cụ Gemini Review bên ngoài.

### 5.1. Những điểm đạt chuẩn Design System & Usability
- **Tính liên tục thương hiệu & hệ token:** Toàn bộ canvas `#F5EFE4`, surface `#FFFFFF` / `#FAF7F2`, viền `#E9E1D5`, typography `Lora` + `Plus Jakarta Sans`, số liệu `tabular-nums`, radius (`11px` / `18px` / `20px`) khớp nhất quán với Website công khai Batch 03.
- **Tính trung thực nghiệp vụ & RBAC:** Phân tách rạch ròi hạng mục hoạt động ở `WP04-D` (`Dashboard`, `Categories`, `Ingredients`) với lộ trình `WP04-E`/`WP04-F` bị khóa rõ ràng; không có tính năng giả (Approve/Reject trên Dashboard, Restore, Bulk Reorder, Bulk Ingredient Upsert); các quy tắc Backend thực tế (`q` 2–100 ký tự trên Ingredient search, `pg_trgm` sort lock, `409 CATEGORY_IN_USE` / `INGREDIENT_IN_USE`) đều được thể hiện trực quan.

### 5.2. Các vấn đề phát hiện qua Browser QA & Đã khắc phục trong Prototype (`index.html`)

| STT | Vấn đề phát hiện trên ảnh chụp ban đầu | Cách khắc phục đã áp dụng & Kiểm chứng lại |
|---|---|---|
| **1** | **Tràn bảng & cắt chữ ở Desktop (`1440x900`):** Bảng hàng đợi Dashboard bị cắt badge `Chờ duyệt` trong khung 5 cột; bảng Danh mục 7 cột bị tràn `78.5px` làm cắt nút `Xóa mềm` thành `X...`. | Chuyển bảng hàng đợi Dashboard sang 4 cột + mở rộng tỷ lệ split `1.9fr / 0.85fr` (`739.6px === 739.6px`). Rút gọn padding bảng `0.68rem`, gộp timestamp `Cập nhật` thành 2 dòng ngày/giờ gọn, rút nhãn `Hiển thị` và `Ẩn`/`Hiện` trên hàng bảng Danh mục (`1091.2px === 1091.2px`, **0px overflow**). |
| **2** | **Double Chevron trên `<select>` & xuống dòng bộ chọn hàng đợi:** Native triangle `▼` hiện song song icon SVG `∨`; `#queue-limit-select` (`170px`) làm chữ `"Hàng đợi: 5 món"` bị bẻ dòng. | Đồng bộ style `appearance: none` (cùng `-webkit`/`-moz` inline như `web/src/components/ui/select.tsx`) và mở rộng `#queue-limit-select` lên `min-width: 196px`. Đã xác minh trên ảnh chụp chỉ còn 1 chevron gọn. |
| **3** | **Nút đóng `✕` sidebar lộ trên Desktop:** Rule `.btn` ghi đè `display: none` của nút đóng di động. | Tách class `.sidebar-close-btn` kèm media query ẩn hoàn toàn ở `>= 1024px` (`isVisible() === false`) nhưng vẫn hiển thị `36x36px` khi mở drawer ở `< 1024px`. |
| **4** | **Trộn icon Emoji không đồng bộ:** Dùng `🍳`, `👥`, `🌿`, `🖼`, `⚠`, `📂`, `🧂`, `★` dễ lệch nét giữa OS/font. | Thay toàn bộ bằng bộ SVG stroke thống nhất (`UI_ICONS`), tương đồng phong cách `lucide-react` của Batch 03. |
| **5** | **Trạng thái `403 Forbidden` chưa đồng bộ danh tính ở Topbar/Sidebar:** Khi chuyển sang màn hình chặn quyền user thường, góc trên vẫn hiện `ROLE_ADMIN Verified` và góc dưới vẫn hiện `ADMIN`. | Cập nhật `switchScreen('forbidden')` để chuyển Topbar thành badge đỏ `ROLE_USER • Blocked (403)`, footer thành `Nguyễn Minh Anh (USER)` và làm mờ nhẹ các mục menu Admin. |
| **6** | **Bố cục lưới bộ lọc Tablet (`834px`) và legend nguồn tạo:** Thanh lọc 4 mục tạo khoảng trống lẻ trên Tablet; legend nguồn tạo bẻ số ra dòng riêng. | Đặt `.toolbar-row` trên Tablet (`768px–1279px`) thành lưới 2 cột cân 2 hàng; đặt `.source-legend` kiểu flex-wrap với cụm số liệu không ngắt giữa chừng. |

### 5.3. Đánh giá Độ tương phản màu & Khuyến nghị khi triển khai `WP04-D` (React / Next.js)
1. **Độ tương phản nút Primary (`#211F1B` trên `#87977A`):** Qua ảnh chụp trực quan, nhãn chữ tối `#211F1B` trên nền Sage `#87977A` có phần trầm hơn so với các giao diện dùng chữ trắng, nhưng **vẫn đạt chuẩn WCAG AA (`4.77:1`)** và đây chính xác là semantic token `--color-action-primary` / `--color-on-action-primary` trong `web/src/app/globals.css` (nếu đổi chữ sang `#FFFFFF` trên `#87977A` chỉ đạt `2.95:1` và sẽ trượt WCAG AA). **Khuyến nghị:** Giữ nguyên token Batch 03 cho đồng bộ mặc định; nếu chủ dự án muốn nút hành động chính ở Admin (`+ Tạo danh mục`, `Lưu thay đổi`) sắc nét hơn khi vào `WP04-D`, có thể cân nhắc phương án nâng màu nền CTA sang `--color-sage-ink` (`#4E5B44`) với chữ `#FFFFFF` (`7.16:1`) sau khi được duyệt.
2. **Focus Trap & Accessibility cho `SlideOverDrawer` / `ConfirmDialog` trong React:** Prototype HTML đã minh họa `Esc` close, `role="dialog"`, `role="alertdialog"`, và focus đầu form; khi xây component React thật ở `WP04-D`, cần cài đặt đầy đủ focus trap trong modal/drawer và trả focus chính xác về nút trigger khi đóng.
3. **Chọn Page Size trong Pagination React:** Bảng phân trang khi viết component React cần bổ sung dropdown `size` (`10` / `20` / `50`, nằm trong giới hạn `1..100` của Backend) bên cạnh nút `Trước / Sau`.
4. **Hỗ trợ Search Ingredients bằng dấu & không dấu:** Giữ nguyên debounce nhẹ (`250–300ms`), chặn gửi request khi chuỗi trim có độ dài `1`, và hiện ghi chú rõ khi `pg_trgm` relevance override dropdown Sort.

---

## 6. Verified Responsive Browser Screenshots

Toàn bộ ảnh chụp được kiểm chứng trên trình duyệt Chromium WebView thực tế (`0` console errors, `0` page errors) phục vụ nghiệm thu thiết kế `WP04-D0`:

| Mã ảnh | Khung hình & Trạng thái | File lưu trữ |
|---|---|---|
| `wp04d0_01` | Desktop `1440x900` — Admin Dashboard (`0px` overflow) | `screenshots/wp04d0_01_desktop_dashboard.png` |
| `wp04d0_02` | Desktop `1440x900` — Danh mục món ăn (`0px` table overflow) | `screenshots/wp04d0_02_desktop_categories.png` |
| `wp04d0_03` | Desktop `1440x900` — Slide-Over Drawer Tạo danh mục | `screenshots/wp04d0_03_desktop_drawer.png` |
| `wp04d0_04` | Desktop `1440x900` — Dialog Xóa mềm & lỗi `409 INGREDIENT_IN_USE` | `screenshots/wp04d0_04_desktop_delete_conflict.png` |
| `wp04d0_05` | Desktop `1440x900` — Nguyên liệu chuẩn (`0px` table overflow) | `screenshots/wp04d0_05_desktop_ingredients.png` |
| `wp04d0_06` | Desktop `1440x900` — Màn hình `403 Forbidden` (User thường) | `screenshots/wp04d0_06_desktop_forbidden.png` |
| `wp04d0_07` | Tablet `834x1024` — Danh mục món ăn (Card Grid 2 cột) | `screenshots/wp04d0_07_tablet_categories.png` |
| `wp04d0_08` | Mobile `390x844` — Dashboard responsive 1 cột | `screenshots/wp04d0_08_mobile_dashboard.png` |
| `wp04d0_09` | Mobile `390x844` — Navigation Drawer đang mở | `screenshots/wp04d0_09_mobile_drawer.png` |
