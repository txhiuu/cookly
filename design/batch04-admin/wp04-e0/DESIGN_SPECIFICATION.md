# COOKLY — BATCH 04 / WP04-E0
# Recipe Management, Moderation & User Management — Design Specification

> **Trạng thái:** `DESIGN_REVIEW` (bản R2.2 — áp dụng các khuyến nghị từ Gemini Review trên nền R2.1; chưa triển khai Backend hoặc Frontend ứng dụng).
> **Phạm vi:** chỉ thiết kế. Không sửa `backend/`, `web/`, `docs/`, `database/`.
> Hợp đồng API: [API_CAPABILITY_MATRIX.md](API_CAPABILITY_MATRIX.md). Prototype: [index.html](index.html). Gói review: [GEMINI_REVIEW_PACKAGE.md](GEMINI_REVIEW_PACKAGE.md).

**Phân loại trạng thái được áp dụng xuyên suốt tài liệu:**
- `IMPLEMENTED AND VERIFIED`: Đã xác minh trong source Backend/Web hiện có.
- `IMPLEMENTED BUT NOT LIVE-VERIFIED`: Đã có trong codebase nhưng luồng WP04-E chưa chạy kiểm thử live E2E.
- `PROPOSED BACKEND CHANGE`: Thay đổi Backend đề xuất ở `WP04-E1A` (`If-Match`/`412`/`428`) và `WP04-E2A` (`users.admin_version`/`409`), **chưa tồn tại**.
- `FUTURE FRONTEND IMPLEMENTATION`: Triển khai UI tương lai (`WP04-E1B1`, `WP04-E1B2`, `WP04-E2B`).

## 1. Audit component

| Component | Existing Behavior | Design Reuse | Future Extension |
|---|---|---|---|
| `AdminShell`, `AdminSidebar`, `AdminTopbar` | Sidebar 268px, drawer 280px dưới `lg`, content tối đa 1320px | Giữ nguyên | — |
| `AdminAccessGate` | Chặn 401/403 phía UI | Giữ nguyên cho route mới | — |
| `AdminNavConfig` | Recipes và Users đang `href: null`, badge `WP04-E` | Bật link | `WP04-E1B1`: bật `/admin/recipes`; `WP04-E1B2`: thêm `Hàng đợi duyệt` (`/admin/recipes/review`); `WP04-E2B`: bật `/admin/users`; mở rộng `getAdminBreadcrumbTitle` |
| `AdminBreadcrumbs` | Theo pathname | Giữ | Tiêu đề cho route con (`E1B1`, `E1B2`, `E2B`) |
| `AdminDataTable` | Bảng từ `xl` (≥1280), card dưới đó; page size 10/20/50 | Dùng cho 3 danh sách | — |
| `SlideOverDrawer` | Có `isDirty`, xác nhận khi đóng | Không dùng cho Recipe editor (form quá dài) | — |
| `ConfirmDialog` | `tone` danger/warning/neutral, `alertdialog` | Publish, Reject, Archive, Delete, status, role | Reject đặt textarea trong `children`, dùng `confirmDisabled` |
| `overlay-stack` | Quản lý chồng overlay | Giữ | — |
| `Button`, `IconButton`, `Card`, `FormField`, `Input`, `Select`, `Textarea`, `Checkbox`, `SearchInput` | Primitive chuẩn | Giữ | — |
| `Badge`, `StatusBadge` | `StatusKind` có PUBLISHED, PENDING_REVIEW, DRAFT, REJECTED | Giữ | Thêm ARCHIVED, ACTIVE, LOCKED, DISABLED, “Đã xóa mềm” |
| `Skeleton`, `EmptyState`, `ErrorState`, `FeedbackBanner`, `ToastProvider`, `CloudinaryImage` | State chuẩn | Giữ | — |
| `AuthProvider`/`useAuth`, `apiClient` | Token in-memory, refresh single-flight | Giữ | Xử lý mất phiên sau khi tự đổi role (`E2B`); đọc HTTP header `ETag` qua CORS exposed header và gửi `If-Match` cho `publish`/`reject` (`E1B2` + `CorsConfig` trong `E1A`, **không tự dựng ETag từ `version`**) |
| `query-keys.ts` | Có nhóm admin categories/ingredients | Theo cùng mẫu | Thêm `admin.recipes`, `admin.moderationLogs`, `admin.users` |
| `errors.ts` | Chưa có mã lỗi recipe/user mới và `412`/`428` | — | Thêm mã đã verified trong Matrix và mã đề xuất `412`/`428` (`E1A`), `409 USER_VERSION_CONFLICT` (`E2A`) |
| `media-api.ts` | `uploadRecipeImageToStaging`, `discardStagedMediaImage` | Dùng nguyên | — |

## 2. Design System (không đổi)

Token lấy từ `globals.css`: nền `#F5EFE4`, surface `#FFFFFF` / `#FAF7F2`, viền `#E9E1D5`, Sage `#87977A` / chữ `#211F1B` (Primary CTA), Sage ink `#4E5B44`, Terracotta `#D9825B`, Butter `#F0D58B`, Danger `#B84A39`. Heading Lora, UI Plus Jakarta Sans, số `tabular-nums`. Radius 11/18/20px.

Chữ nhỏ dùng `#686158` thay cho `#817A70` để dễ đọc hơn.

| Trạng thái | Nhãn | Badge |
|---|---|---|
| DRAFT | Bản nháp | neutral |
| PENDING_REVIEW | Chờ duyệt | butter |
| PUBLISHED | Đã xuất bản | sage |
| REJECTED | Từ chối | danger |
| ARCHIVED | Đã lưu trữ | outline |
| deleted | Đã xóa mềm | danger, kèm status gốc |
| ACTIVE / LOCKED / DISABLED | Hoạt động / Đã khóa / Vô hiệu hóa | sage / butter / danger |

Mọi badge có chữ và dot, không chỉ dựa vào màu.

## 3. Quyết định kiến trúc (R1 đã duyệt, đồng bộ R2)

### D1 — Conditional Request (`If-Match` / `412` / `428`) cho Publish/Reject (`WP04-E1A` — Proposed)

**Hiện trạng Backend (`IMPLEMENTED AND VERIFIED` từ source):**
- `publishRecipe(id, adminId)` không nhận body hay header điều kiện; `RejectRecipeRequest` chỉ nhận `rejectionReason`. Cả hai hiện **không kiểm concurrency precondition** (last write wins nếu trạng thái vẫn là `DRAFT` hoặc `PENDING_REVIEW`).
- `GlobalExceptionHandler` hiện chưa xử lý `412 Precondition Failed` / `428 Precondition Required`, và `CorsConfig` hiện chưa khai báo `If-Match` trong `allowedHeaders` hay `ETag` trong `exposedHeaders`.
- Ngược lại, `PUT /api/v1/admin/recipes/{id}` **đã có sẵn** `UpdateRecipeRequest.version` và trả `409 RECIPE_VERSION_CONFLICT`.

**Quyết định chính thức (R2-A — `PROPOSED BACKEND CHANGE`):**
- **`WP04-E1A` (Moderation Concurrency Precondition) là prerequisite bắt buộc trước `WP04-E1B2` (Recipe Moderation UI)**. Ngược lại, `WP04-E1B1` (Recipe Management UI) dùng `PUT /{id}` sẵn có nên **độc lập với `WP04-E1A`** sau khi `WP04-E0` được duyệt.
- Không thêm `expectedVersion` vào JSON body của `publish`/`reject`; chuyển sang **HTTP Conditional Request chuẩn RFC với header `If-Match`**:

| Endpoint | Request (`PROPOSED WP04-E1A`) | Thiếu `If-Match` | Lệch `If-Match` |
|---|---|---|---|
| `PATCH /api/v1/admin/recipes/{id}/publish` | Header `If-Match*` (đúng `ETag` nhận từ GET header); body rỗng | `428 PRECONDITION_REQUIRED` | `412 PRECONDITION_FAILED` |
| `PATCH /api/v1/admin/recipes/{id}/reject` | Header `If-Match*` + `{ "rejectionReason": "…" }` | `428 PRECONDITION_REQUIRED` | `412 PRECONDITION_FAILED` |

- **`ETag` / `If-Match` & CORS (`WP04-E1A`):** `GET /api/v1/admin/recipes/{id}` trả HTTP strong **`ETag` response header** từ server và phải được mở qua CORS `Access-Control-Expose-Headers: ETag` cùng `If-Match` trong `CorsConfig.allowedHeaders`. **Frontend tuyệt đối không tự dựng (fabricate) `ETag` từ trường JSON `version`**. Nếu thiếu header `ETag` hoặc `If-Match`, không tự retry; gửi thiếu sẽ trả `428 PRECONDITION_REQUIRED`.
- **Tính nguyên tử trong Backend (`@Transactional`):** Khóa dòng recipe (`lockNonDeletedRecipeForUpdate`) -> kiểm `If-Match` trước -> kiểm trạng thái (`422 INVALID_RECIPE_STATE_TRANSITION`) và tính đầy đủ (`422 RECIPE_INCOMPLETE`) -> cập nhật trạng thái và ghi `moderation_logs` trong cùng transaction. Khi `428` hoặc `412` (hoặc `If-Match` không hợp lệ), **tuyệt đối không thay đổi trạng thái và không ghi `moderation_logs`**.
- **Quy tắc UI (`WP04-E1B2`):**
  - Hiển thị `version` và `ETag` đọc được từ `GET` header; gắn nhãn **`PROPOSED FUTURE BACKEND CONTRACT — NOT CURRENTLY IMPLEMENTED`**.
  - **State B (`428 PRECONDITION_REQUIRED`):** Không tự retry `Publish`/`Reject`; giữ nguyên lý do từ chối đã gõ (nếu có); buộc Admin tải lại trạng thái máy chủ hiện tại và `ETag` thực trước khi xác nhận lại.
  - **State C (`412 PRECONDITION_FAILED`):** Thông báo nội dung đã thay đổi (hiển thị `If-Match` đã gửi vs `ETag` thực mới nhận); không tự Publish/Reject lại, không tự ghi đè; giữ nguyên lý do từ chối và ngữ cảnh kiểm duyệt; buộc tải lại, rà soát nội dung mới và xác nhận lại tường minh.
- *(Ghi chú prototype: HTML prototype và bộ ảnh `screenshots/r2/01..05` đã được cập nhật ở R2.1/R2.2 dùng `_etag` opaque mô phỏng server `ETag` header (không suy từ `version`), `If-Match`, `428` và `412` kèm nhãn **`PROPOSED FUTURE BACKEND CONTRACT — NOT CURRENTLY IMPLEMENTED`**. Các ảnh R1 bị thay thế đã được chuyển ra kho lưu trữ ngoài repository.)*

### D2 — Tự bảo vệ tài khoản Admin & Ma trận phân quyền (`WP04-E2B`)

- **Hiện trạng đã xác minh (`UserServiceImpl` & `AdminUserServiceImpl`):** Tự khóa/tự vô hiệu hóa hoặc tự gỡ role `ADMIN` đều bị Backend chặn bằng `422 SELF_ADMIN_ACTION_NOT_ALLOWED`; gỡ hoặc khóa Admin hoạt động cuối cùng bị chặn bằng `409 LAST_ACTIVE_ADMIN_REQUIRED` (đồng bộ qua `pg_advisory_xact_lock` + khóa dòng user). Đổi role hoặc chuyển status ≠ `ACTIVE` sẽ tăng `auth_version` nội bộ và gọi `refreshTokenService.revokeAllUserTokens(...)`.
- **Yêu cầu UI (`WP04-E2B`):**
  - Định danh tài khoản hiện tại bằng badge **`Bạn (Đang đăng nhập)`** trên User List và User Detail; **không có thao tác Xóa người dùng**.
  - Với chính tài khoản Admin đang đăng nhập (`u.id === currentUser.id`): disable nút `LOCKED`/`DISABLED` và khóa bỏ tick checkbox `ADMIN` (`disabled` + `aria-describedby="self-note"`). Truyền đạt rõ rằng **kiểm soát từ Backend (`422 SELF_ADMIN_ACTION_NOT_ALLOWED` / `409 LAST_ACTIVE_ADMIN_REQUIRED`) luôn là lớp thực thi có thẩm quyền tối hậu**. Vẫn xử lý `422` nếu request đi trực tiếp tới Backend (không silent retry).
  - Với người dùng khác: xử lý rõ `401` (mất phiên -> `/login`), `403` (màn Forbidden), `404` (`USER_NOT_FOUND`), `409` (`LAST_ACTIVE_ADMIN_REQUIRED` / `USER_VERSION_CONFLICT` sau E2A).
  - Tự thêm/bớt role `USER` (vẫn giữ `ADMIN`) là hợp lệ ở Backend nhưng làm tăng `auth_version` và thu hồi refresh token: UI phải cảnh báo trước khi xác nhận rằng phiên hiện tại sẽ kết thúc ngay.
  - **Không lộ bí mật:** UI và admin DTO **tuyệt đối không** đọc/hiển thị `passwordHash`, `authVersion`, refresh token hay `tokenHash`.

| Tác động lên tài khoản | Refresh token | Khi user đó dùng token cũ |
|---|---|---|
| Đổi role (`PUT /roles`) | Thu hồi (`REASON_ADMIN_ROLE_CHANGE`) | `401 INVALID_ACCESS_TOKEN` (do `auth_version` tăng) |
| Khóa (`LOCKED`) | Thu hồi (`REASON_ADMIN_STATUS_CHANGE`) | `403 ACCOUNT_LOCKED` (sau xác thực/refresh) |
| Vô hiệu hóa (`DISABLED`) | Thu hồi (`REASON_ADMIN_STATUS_CHANGE`) | `403 ACCOUNT_DISABLED` |
| Kích hoạt lại (`ACTIVE`) | Không thu hồi | Bình thường |

### D3 — Optimistic Concurrency cho User Governance (`users.admin_version` — `WP04-E2A` Proposed)

**Hiện trạng (`IMPLEMENTED AND VERIFIED`):** `users` và `UserResponse` hiện không có cột/field version quản trị; `pg_advisory_xact_lock` và `findByIdAndDeletedAtIsNullForUpdate` chỉ tuần tự hóa transaction chứ không phát hiện stale read của Admin -> last write wins.

**Quyết định (`PROPOSED BACKEND CHANGE` — `WP04-E2A` bắt buộc trước `WP04-E2B`):**
- Thêm Flyway migration mới trong `WP04-E2A`: bổ sung cột riêng **`admin_version BIGINT NOT NULL DEFAULT 0`** trên bảng `users`, chỉ tăng khi Admin cập nhật `status` hoặc `roles` thực sự thay đổi.
- **Cấm dùng `updatedAt`** (dễ trùng timestamp) và **cấm dùng `@Version` JPA chung** trên `User` (vì thao tác user đăng nhập cập nhật `lastLoginAt` trên cùng row `users` sẽ gây xung đột giả với Admin). **Không** dùng hoặc làm lộ `auth_version`.
- `PATCH /api/v1/admin/users/{id}/status` và `PUT /api/v1/admin/users/{id}/roles` kiểm tra version trong cùng transaction khóa dòng; nếu lệch trả **`409 USER_VERSION_CONFLICT`** (không sửa user, không tăng `auth_version`, không thu hồi refresh token). Giao diện `WP04-E2B` chỉ được triển khai sau khi **`WP04-E2A` accepted**.

*(Trong prototype HTML hiện có màn giả lập `409 USER_VERSION_CONFLICT` gắn nhãn **Contract đề xuất WP04-E2A — Backend hiện chưa hỗ trợ**.)*

### D4 — Sắp xếp `CookingSteps` & `RecipeImages`, liên kết ảnh `STEP` và quy tắc ảnh bìa (`WP04-E1B1`)

**Hành vi Backend đã xác minh (`RecipeServiceImpl` & `RecipeMapper`):**

| Thành phần | Quy tắc & giới hạn thực tế trong Backend |
|---|---|
| `CookingStepRequest` | Không có field `id`. `stepNumber >= 1`, không trùng và **bắt buộc liên tục `1..N` không có khoảng trống** (`400 INVALID_COOKING_STEPS`). Tối đa 100 bước. Khi `PUT`, Backend xóa và tạo mới toàn bộ `CookingStep` (UUID mới) rồi nối ảnh `STEP` theo `stepNumber`. |
| `RecipeImageRequest` | Tối đa 50 ảnh. `imageType` thuộc `COVER`, `GALLERY`, `STEP`. `STEP` bắt buộc có `stepNumber` tồn tại trong `cookingSteps`; `COVER`/`GALLERY` bắt buộc `stepNumber = null` (`400 INVALID_STEP_IMAGE_REFERENCE`). Tối đa 1 ảnh `primary = true` toàn công thức (`400 MULTIPLE_PRIMARY_IMAGES`). `sortOrder >= 0` (nếu `null` lấy index mảng). |
| Khoảng trống Backend đã kiểm chứng | Backend hiện **không** cấm gắn `primary = true` cho ảnh `GALLERY`/`STEP`, **không** tự gán `primary` khi chưa ảnh nào chọn, và **không** chặn `sortOrder` trùng nhau (chỉ lấy theo `sortOrder ASC, cloudinaryPublicId ASC`). |
| Chọn ảnh bìa (`resolveCoverImageUrl`) | Ưu tiên: (1) ảnh `primary == true`, (2) ảnh `imageType == COVER`, (3) ảnh đầu tiên theo `(sortOrder ASC, cloudinaryPublicId ASC)`. |

**Bắt buộc khi triển khai `WP04-E1B1`:**
1. **Nút Lên/Xuống (`↑` / `↓`) & Accessibility:** Mọi dòng bước nấu và hình ảnh có nút di chuyển lên/xuống thao tác được hoàn toàn bằng bàn phím (disable nút đầu/cuối), focus giữ theo phần tử vừa di chuyển, kèm thông báo `aria-live` ("Bước 2 chuyển thành Bước 1 trên 3..."). Drag-and-drop chỉ là tùy chọn bổ sung, không bao giờ là cách duy nhất.
2. **Định danh client ổn định (`clientKey`):** Mỗi bước và mỗi ảnh trong form state phải mang `clientKey` bất biến phía client (tuyệt đối không dùng array index làm React `key` hoặc làm khóa gắn ảnh `STEP`), tránh lệch ảnh/trạng thái input khi chèn, xóa hoặc đổi chỗ.
3. **Invariant liên kết ảnh `STEP`:** Ảnh `STEP` liên kết qua `stepClientKey` của bước trong form; trước khi gửi `PUT`/`POST`, UI đánh số lại `cookingSteps[i].stepNumber = i + 1` (liên tục từ `1`), ánh xạ lại `image.stepNumber` về đúng `stepNumber` mới của bước đó, ép `stepNumber = null` nếu `imageType !== 'STEP'`, và khi xóa bước đang có ảnh `STEP` thì **không âm thầm xóa ảnh đã upload** mà xóa liên kết `stepClientKey`/`stepNumber`, gắn gợi ý cảnh báo chọn bước mới hoặc đổi loại ảnh kèm thông báo `aria-live="polite"`.
4. **Invariant `sortOrder` & Ảnh bìa (`Cover`/`Primary`):** UI luôn đánh số lại `images[i].sortOrder = i` liên tục từ `0`, chỉ cho phép tối đa 1 ảnh `primary = true` (single-select), và hiển thị rõ ảnh nào sẽ đóng vai trò ảnh bìa/thumbnail theo đúng thứ tự ưu tiên của `RecipeMapper.resolveCoverImageUrl` (tránh đổi thứ tự vô tình làm thay ảnh bìa khi không có ảnh `primary` hoặc gắn nhầm `primary` lên ảnh `STEP`).
5. **Kiểm chứng bắt buộc sau lưu trong `WP04-E1B1`:** Test tự động/integration cho màn Edit phải thực hiện reorder/xóa/chèn bước có ảnh `STEP` + reorder ảnh -> gọi `PUT /api/v1/admin/recipes/{id}` -> gọi `GET /api/v1/admin/recipes/{id}` xác nhận `stepNumber` liên tục `1..N`, `sortOrder` `0..M-1`, ảnh `STEP` vẫn gắn đúng nội dung bước đã chuyển (dù `cookingStepId` được Backend cấp UUID mới), và ảnh bìa nhất quán.

### D5 — Sửa công thức `PUBLISHED`

Backend cho phép `PUT /api/v1/admin/recipes/{id}` khi công thức đang `PUBLISHED` với hiệu lực công khai **ngay lập tức** (không đưa về nháp, không tạo luồng duyệt lại). Màn Edit bắt buộc hiển thị banner cảnh báo rõ ràng **trước khi lưu**.

### D6 — Thời gian hiển thị trong Hàng đợi duyệt (`Ngày tạo`)

`RecipeSummaryResponse` và `RecipeDetailResponse` **không có trường `submittedAt`**. Hàng đợi duyệt (`/admin/recipes/review`) dùng `sort=createdAt,asc` và bắt buộc giữ nhãn cột/sắp xếp là **`Ngày tạo`** cùng chú thích rõ ràng cho Admin.

### Quyết định UI khác

- Recipe editor là trang riêng, không dùng drawer.
- Publish/Reject không nằm trực tiếp trên bảng; Admin phải mở nội dung.

## 4. Recipe Management

### Route

- **`WP04-E1B1` (Recipe Management UI):** `/admin/recipes`, `/admin/recipes/new`, `/admin/recipes/[id]`, `/admin/recipes/[id]/edit` (cùng các action archive, unarchive, soft-delete, restore).
- **`WP04-E1B2` (Recipe Moderation UI — chờ `WP04-E1A`):** `/admin/recipes/review`, `/admin/recipes/review/[id]`, `/admin/recipes/[id]/history` (và nút Publish/Reject kèm `If-Match`).

### List

- Header: tiêu đề, phụ đề, CTA `+ Tạo công thức`, link hàng đợi kèm số lượng (`WP04-E1B2`).
- Filter: tìm kiếm, trạng thái, nguồn, danh mục, sắp xếp. Nâng cao: độ khó, thời gian nấu, calo, tag. Checkbox đã xóa mềm. Nút đặt lại. Trên mobile thu gọn, chỉ để ô tìm kiếm.
- Cột: ảnh + tên + mã, danh mục, tác giả, nguồn, trạng thái, cập nhật, thao tác.
- Row: `Xem` + menu `⋯` (dòng đã xóa: `Khôi phục` + menu).

| Trạng thái | Action (`E1B1` quản lý / `E1B2` kiểm duyệt) |
|---|---|
| DRAFT | Sửa, Xem & xuất bản (`E1B2`), Lịch sử (`E1B2`), Xóa mềm |
| PENDING_REVIEW | Sửa, Duyệt / Từ chối (`E1B2`), Lịch sử (`E1B2`), Xóa mềm |
| PUBLISHED | Sửa (cảnh báo hiệu lực ngay), Lưu trữ, Lịch sử (`E1B2`), Xóa mềm |
| REJECTED | Sửa, Lịch sử (`E1B2`), Xóa mềm |
| ARCHIVED | Sửa, Bỏ lưu trữ, Lịch sử (`E1B2`), Xóa mềm |
| Đã xóa | Khôi phục, Lịch sử (`E1B2`) |

### Detail

Cột chính: Tổng quan, Nguyên liệu (theo nhóm), Các bước, Dinh dưỡng, Hình ảnh. Cột phụ: Trạng thái (version, mốc thời gian, lý do từ chối), Nguồn gốc (nguồn, tác giả, người duyệt), Lịch sử gần đây. Một cột dưới 1100px.

DTO không có liên kết tới lô import, nên “Nguồn gốc” không hiển thị batch.

### Create / Edit

- Nhóm: Thông tin, Nguyên liệu, Bước, Dinh dưỡng, Hình ảnh. Header hiển thị trạng thái lưu (`#dirty-indicator`) và thanh Lưu/Hủy dính đáy (`#dirty-bar-note`); **không có autosave và không tạo draft endpoint giả**.
- Sửa công thức `PUBLISHED`: cảnh báo rõ ngay đầu form rằng `PUT` có hiệu lực công khai **ngay lập tức** (không qua nhánh nháp hay duyệt lại).
- `PUT` thay toàn bộ: form nạp và gửi lại đủ mọi collection.
- Mã công thức chỉ đọc khi sửa.
- Chọn nguyên liệu từ điển thì đơn vị giới hạn theo `allowedUnits`.
- Gỡ một bước thì đánh số lại các bước từ `1..N`, gỡ liên kết `stepClientKey` trên ảnh `STEP` tương ứng và cảnh báo chọn bước mới hoặc đổi loại ảnh.
- Lỗi: tóm tắt đầu form, lỗi theo field với `aria-invalid` + `aria-describedby`.
- Dirty form: chỉ báo chưa lưu ở header + thanh đáy, chặn điều hướng rời trang bằng `alertdialog` và `beforeunload`.
- Xung đột `409 RECIPE_VERSION_CONFLICT` (tách biệt hoàn toàn với `412` của Moderation): giữ nguyên toàn bộ giá trị form chưa lưu, khóa nút Lưu, cung cấp nút **`Sao chép bản đang sửa (JSON)`** + khung xem/chép thủ công dữ liệu chưa lưu, và yêu cầu hộp thoại xác nhận trước khi hủy dữ liệu để nạp bản mới từ máy chủ. Đây là contract `PUT` **đã có**.
- Sắp xếp bước và ảnh: xem D4.

Khi triển khai thật: ô chọn nguyên liệu phải là ô tìm kiếm gọi `GET /api/v1/admin/ingredients?q=` (2–100 ký tự); ảnh upload `RECIPE_IMAGE` vào staging và dọn khi hủy form.

## 5. Moderation (`WP04-E1B2` + `WP04-E1A`)

- **Queue** `/admin/recipes/review`: `status=PENDING_REVIEW&sort=createdAt,asc`, cột **“Ngày tạo”** (`createdAt`, có ghi chú không có `submittedAt`). Không có SLA hay tuổi hàng đợi.
- **Review** `/admin/recipes/review/[id]`: toàn bộ nội dung đọc được; thanh quyết định dính đáy với `Từ chối` (viền đỏ) và `Xuất bản` (primary), kèm `version` đang xem.
- **Publish:** dialog tóm tắt mã, version, trạng thái, số nguyên liệu và bước; gửi header `If-Match`. Thiếu nội dung thì nút bị khóa (`422 RECIPE_INCOMPLETE`).
- **Reject:** textarea bắt buộc, đếm ký tự /2000, chặn HTML; gửi header `If-Match` + `{ rejectionReason }`.
- **Xung đột & điều kiện tiền đề:** xem D1 — `412 PRECONDITION_FAILED` / `428 PRECONDITION_REQUIRED` (`WP04-E1A`), hoặc `422 INVALID_RECIPE_STATE_TRANSITION` -> không silent retry, bắt buộc tải bản mới & xem lại.
- **History** `/admin/recipes/[id]/history`: timeline chỉ đọc, phân trang, mới nhất trước. Xem được cả khi recipe đã xóa mềm.

## 6. User Management (`WP04-E2B` + `WP04-E2A`)

- **List** `/admin/users`: tìm kiếm, vai trò, trạng thái, xác minh email, sắp xếp. Cột: tên + username, email, vai trò, trạng thái, xác minh, đăng nhập cuối. Ngày tạo có trên card.
- **Detail** `/admin/users/[id]`: định danh, thông tin tài khoản, thẻ Trạng thái, thẻ Vai trò (không hiển thị `authVersion`, `passwordHash`, refresh token/hash).
- **Tự thao tác:** khóa, vô hiệu hóa và checkbox `ADMIN` bị khóa (`disabled` + lý do), đồng thời xử lý `422 SELF_ADMIN_ACTION_NOT_ALLOWED`. Đổi role `USER` của chính mình: cảnh báo sẽ bị đăng xuất ngay, rồi hiện màn mất phiên (`401`).
- **Xác nhận:** nêu rõ tác động thu hồi phiên theo từng loại thay đổi (`LOCKED`, `DISABLED`, đổi roles).
- **Lỗi & concurrency:** `422` tự thao tác, `409 LAST_ACTIVE_ADMIN_REQUIRED`, **`409 USER_VERSION_CONFLICT` qua `admin_version` (đề xuất `WP04-E2A`)**, `403`, `401`. Không hiển thị exception nội bộ.

## 7. States

| State | Recipe | User |
|---|---|---|
| Loading | Skeleton | Skeleton |
| Empty | “Chưa có công thức” / “Không có công thức chờ duyệt” | “Chưa có người dùng” |
| Không kết quả | Có nút xóa bộ lọc | Có nút xóa bộ lọc |
| 500 / network | Thử lại | Thử lại |
| 403 | Màn riêng | Màn riêng |
| 404 | “Công thức không còn tồn tại” | “Không tìm thấy người dùng” |
| Mất phiên | Đăng nhập lại | Đăng nhập lại |
| Xung đột / Tiền đề | `PUT`: `409` (có sẵn); `publish`/`reject`: `412`/`428` (`WP04-E1A`); `422` trạng thái đã đổi | `409 USER_VERSION_CONFLICT` (`WP04-E2A`) / `409 LAST_ACTIVE_ADMIN_REQUIRED` |

Mất mạng khi đang gửi thay đổi: không biết server đã nhận chưa, nên yêu cầu tải lại trước khi thử lại.

## 8. Responsive & Accessibility

| Viewport | Điều hướng | Danh sách | Detail |
|---|---|---|---|
| 1440×900, ≥1280 | Sidebar | Bảng | 2 cột |
| 1100×900 | Sidebar | Card 2 cột | 2 cột |
| 1024×768 | Sidebar | Card 2 cột | 1 cột |
| 834×1024 | Drawer | Card 2 cột | 1 cột |
| 390×844 | Drawer | Card 1 cột | 1 cột |

Keyboard và focus: `:focus-visible` tương phản cao thống nhất trên mọi phần tử tương tác (`2px solid --terra-ink`, `box-shadow`), phần tử HTML ngữ nghĩa chuẩn, focus trap trong dialog và drawer, trả focus về nút mở, Esc đóng, khóa cuộn, menu dùng phím mũi tên/Home/End, skip link, target `≥44×44px` cho toàn bộ nút/input/reorder controls, `role="alertdialog"` cho thao tác phá hủy, `aria-live="polite"` cho reorder, xóa dòng, sao chép JSON conflict và reload. Đã kiểm tra qua browser QA ở cả 6 mốc viewport (`1440`, `1280`, `1100`, `1024`, `834`, `390px`); kiểm tra chuyên sâu bằng screen reader thực tế sẽ thực hiện ở pha cài đặt React.

## 9. Giới hạn của prototype & phân biệt với sản phẩm thật

- Dữ liệu nằm hoàn toàn trong bộ nhớ (`CONTROLLED DESIGN FIXTURE`), tải lại trang là mất. Lọc/sắp xếp phía client, không mô phỏng `pg_trgm`.
- Upload ảnh, RBAC, mất phiên, `422`, `409`/`412`/`428` và `_etag` header là mô phỏng qua thanh “Mô phỏng (không thuộc UI)” và `fixtures.js` (`_etag` mô phỏng chuỗi opaque server header, **không** dựng từ `version`).
- **Đồng bộ R2.1 → R2.2:** Prototype HTML ([index.html](index.html), [fixtures.js](assets/fixtures.js), [app.js](assets/app.js), [styles.css](assets/styles.css)) và toàn bộ 10 ảnh trong `screenshots/r2/` đã áp dụng đầy đủ các chỉnh sửa sau Gemini Review: tách biệt Editor `409` (giữ form + sao chép JSON + xác nhận bỏ) khỏi Moderation `412`/`428` (ETag opaque từ GET header, không tự dựng từ `version`), `clientKey` reorder, badge `Bạn (Đang đăng nhập)` + backend authoritative enforcement, và kiểm tra 6 viewport. Các ảnh R1 bị thay thế đã được chuyển ra kho lưu trữ ngoài repository.
- Prototype có thêm lựa chọn 5 dòng/trang để thử phân trang; sản phẩm thật theo 10/20/50.
- Sidebar chỉ dẫn tới Recipes, Hàng đợi, Users; các mục khác hiển thị tĩnh.

## 10. Lộ trình triển khai chính thức (sau `WP04-E0-R1`, chưa được phép code)

| WP | Tên | Phạm vi chính | Prerequisite | Status |
|---|---|---|---|---|
| `WP04-E0` | Recipe & User Admin Design Spec + Prototype | Spec + API Matrix + Prototype + Gemini Review | WP04-D2 accepted | `DESIGN_REVIEW` |
| `WP04-E1A` | Moderation Concurrency Precondition (`If-Match` / `412` / `428`) | Conditional Request cho `publish` & `reject` + atomic moderation check/log + tests | WP04-E0 approved | `NOT_STARTED` |
| `WP04-E1B1` | Recipe Management UI | `/admin/recipes`, detail, create/edit, cooking steps & images reorder, archive/unarchive/delete/restore | WP04-E0 approved *(không phụ thuộc WP04-E1A)* | `NOT_STARTED` |
| `WP04-E1B2` | Recipe Moderation UI | `/admin/recipes/review`, review detail, history, `publish` / `reject` với `If-Match` (`412`/`428`) + reload-and-re-review | WP04-E0 approved **và WP04-E1A accepted** | `NOT_STARTED` |
| `WP04-E2A` | User Admin Optimistic Concurrency (`admin_version`) | Migration thêm `admin_version` cho `users` + `409 USER_VERSION_CONFLICT` + tests | WP04-E0 approved *(đề xuất tách riêng khỏi E1A)* | `NOT_STARTED` |
| `WP04-E2B` | User Management UI | `/admin/users`, `/admin/users/[id]`, filter, self-protection UI, status/roles concurrency conflict UX | WP04-E0 approved **và WP04-E2A accepted** | `NOT_STARTED` |

**Nguyên tắc cổng (Gate):** Chỉ sau khi `WP04-E0` đạt nghiệm thu đầy đủ (bao gồm Gemini Review), mới được phép bắt đầu `WP04-E1A`, `WP04-E1B1`, `WP04-E2A`. `WP04-E1B2` chỉ mở khi `WP04-E1A` đã `ACCEPTED`, và `WP04-E2B` chỉ mở khi `WP04-E2A` đã `ACCEPTED`.
