# WP04-E0 — Gói review cho Gemini (R2.2 Remediated)

> **Trạng thái gói review:** `DESIGN_REVIEW` (`WP04-E0-R1 = REVIEW ACCEPTED`; `WP04-E0-R2.1` & `WP04-E0-R2.2` đã áp dụng các góp ý từ Gemini Review).
> **Lưu ý phạm vi:** Chỉ chỉnh thiết kế & prototype tĩnh tại `design/batch04-admin/wp04-e0/`. Chưa triển khai Backend (`WP04-E1A`, `WP04-E2A`) và chưa triển khai React/Next.js (`WP04-E1B1`, `WP04-E1B2`, `WP04-E2B`).

## 1. Bộ tài liệu & Prototype đính kèm

Khi gửi cho Gemini, đính kèm đầy đủ các tệp trong `design/batch04-admin/wp04-e0/` (Gemini không truy cập repository nên chỉ đánh giá dựa trên gói này):

- **Design Specification:** [DESIGN_SPECIFICATION.md](DESIGN_SPECIFICATION.md) (`design/batch04-admin/wp04-e0/DESIGN_SPECIFICATION.md`)
- **API Capability Matrix:** [API_CAPABILITY_MATRIX.md](API_CAPABILITY_MATRIX.md) (`design/batch04-admin/wp04-e0/API_CAPABILITY_MATRIX.md`)
- **HTML Prototype độc lập:** [index.html](index.html) (`design/batch04-admin/wp04-e0/index.html`, chạy cùng `assets/styles.css`, `assets/fixtures.js`, `assets/app.js`)
- **Thư mục ảnh chụp (30 ảnh hiện hành R2.2):** `design/batch04-admin/wp04-e0/screenshots/`

### Danh sách đầy đủ ảnh chụp (`screenshots/`)

| Nhóm | Viewport | Trạng thái | Danh sách file chính xác trên đĩa |
|---|---|---|---|
| `screenshots/desktop/` (9 ảnh) | `1440×900` | Hiện hành | `01_recipes.png`, `02_recipe_detail.png`, `03_recipe_edit.png`, `04_queue.png`, `05_review_detail.png`, `06_history.png`, `07_users.png`, `08_user_detail.png`, `09_forbidden.png` |
| `screenshots/tablet/` (3 ảnh) | `834×1024` | Hiện hành | `01_recipes.png`, `02_review_detail.png`, `03_users.png` |
| `screenshots/mobile/` (5 ảnh) | `390×844` | Hiện hành | `01_recipes.png`, `02_recipe_detail.png`, `03_queue.png`, `04_users.png`, `05_user_detail.png` |
| `screenshots/r2/` (10 ảnh) | `1440×900`, `862×698`, `390×844` | **Hiện hành R2.2** | `01_publish_version_matched_if_match.png`, `02_publish_version_matched_result.png`, `03_publish_428_precondition_required.png`, `04_reject_412_precondition_failed.png`, `05_review_reloaded_actual_etag.png`, `06_editor_409_preserve_copy.png`, `07_editor_reorder_clientkey.png`, `08_editor_images_step_link_cover.png`, `09_user_self_protection_r22.png`, `10_editor_mobile_390.png` |
| `screenshots/r1/` (3 ảnh hiện hành) | `1440×900` & `390×844` | Hiện hành bổ sung | `02_publish_stale.png` *(client best-effort pre-check)*, `06_user_409_proposed.png` *(WP04-E2A)*, `08_image_reorder_mobile.png` *(mobile image reorder)* |

> **Quy ước ảnh & harness:** Ảnh chụp theo khung nhìn (above-the-fold / interaction target), không chụp toàn trang dài. Banner `CONTROLLED DESIGN FIXTURE — NOT LIVE PRODUCTION DATA` và thanh `Mô phỏng (không thuộc UI)` chỉ là công cụ kiểm thử prototype, **không thuộc sản phẩm thật**.

## 2. Phân biệt trạng thái hệ thống (Tránh nhầm Prototype Fixture với Production)

### Phân loại trạng thái kỹ thuật

- **`IMPLEMENTED AND VERIFIED`** (đã có trong source Backend & nền tảng Web hiện tại):
  - Recipe CRUD & lifecycle (`GET/POST/PUT/DELETE /api/v1/admin/recipes`, `archive`, `unarchive`, `restore`, `moderation-logs`). `PUT /{id}` **đã có** `UpdateRecipeRequest.version` trả `409 RECIPE_VERSION_CONFLICT`.
  - Quy tắc reorder & ảnh trong Backend (`RecipeServiceImpl`, `RecipeMapper`): `CookingStepRequest.stepNumber` bắt buộc liên tục từ `1..N`, `STEP` image gắn theo `stepNumber`, tối đa 1 `primary=true`, `resolveCoverImageUrl` chọn `primary` -> `COVER` -> ảnh đầu theo `sortOrder`.
  - Admin User Management (`GET/PATCH /status`, `PUT /roles`), chặn tự khóa/vô hiệu hóa/tự hạ quyền (`422 SELF_ADMIN_ACTION_NOT_ALLOWED`), chặn gỡ/khóa Admin cuối (`409 LAST_ACTIVE_ADMIN_REQUIRED`, `pg_advisory_xact_lock`), tăng `auth_version` nội bộ và thu hồi refresh token (`revokeAllUserTokens`). Tuyệt đối không lộ `passwordHash`, `authVersion`, `tokenHash`.
  - Admin Shell & primitives đã duyệt ở WP04-D0/D1/D2 (`AdminShell`, `AdminAccessGate`, `AdminDataTable`, `ConfirmDialog`, `StatusBadge`).
- **`IMPLEMENTED BUT NOT LIVE-VERIFIED`**:
  - Ma trận khả năng Backend được tổng hợp từ audit source working tree; chưa chạy kiểm thử live HTTP/PostgreSQL cho các màn hình Recipe/Moderation/User mới thuộc WP04-E.
- **`PROPOSED BACKEND CHANGE` (CHƯA TỒN TẠI trong Backend — phải làm trước UI phụ thuộc):**
  1. **`WP04-E1A` (`If-Match` / `412` / `428` cho Publish & Reject):** Bổ sung HTTP Conditional Request header `If-Match` cho `PATCH /api/v1/admin/recipes/{id}/publish` và `PATCH /api/v1/admin/recipes/{id}/reject`, CORS header `If-Match`/`ETag`, trả **`428 PRECONDITION_REQUIRED`** nếu thiếu `If-Match`, **`412 PRECONDITION_FAILED`** nếu lệch version (không đổi trạng thái, không ghi `moderation_logs`).
  2. **`WP04-E2A` (`admin_version` cho User Governance):** Flyway migration thêm cột riêng **`users.admin_version BIGINT NOT NULL DEFAULT 0`** (tách biệt hoàn toàn khỏi `updatedAt`, `lastLoginAt` và `auth_version`), trả **`409 USER_VERSION_CONFLICT`** khi stale.
- **`FUTURE FRONTEND IMPLEMENTATION` (chưa triển khai code):**
  - `WP04-E1B1` (Recipe Management UI), `WP04-E1B2` (Recipe Moderation UI), `WP04-E2B` (User Management UI).

### Giải thích đồng bộ Prototype R2.2 (`If-Match` / `428` / `412`, Editor `409`, Reorder & Self-Protection)

- Prototype HTML ([index.html](index.html), [fixtures.js](assets/fixtures.js), [app.js](assets/app.js), [styles.css](assets/styles.css)) và bộ ảnh `screenshots/r2/01..10` áp dụng trọn vẹn các chỉnh sửa sau Gemini Review:
  - **Moderation (`WP04-E1A` / `WP04-E1B2`):** `_etag` trong `fixtures.js` chỉ là chuỗi opaque mô phỏng HTTP `ETag` response header từ `GET` (tuyệt đối **không tự tạo từ trường `version`**). Thiếu header trả `428 PRECONDITION_REQUIRED` (`r2/03`), sai lệch ETag trả `412 PRECONDITION_FAILED` (`r2/04`), giữ nguyên lý do từ chối và ngữ cảnh người duyệt, buộc tải lại trạng thái + `ETag` thực (`r2/05`) và xác nhận lại tường minh, gắn nhãn `PROPOSED FUTURE BACKEND CONTRACT — NOT CURRENTLY IMPLEMENTED`.
  - **Recipe Editor (`WP04-E1B1`):** `409 RECIPE_VERSION_CONFLICT` tách biệt khỏi `412` (`r2/06`, `r2/10`), giữ nguyên mọi giá trị form chưa lưu, cung cấp nút **`Sao chép bản đang sửa (JSON)`** + hộp xem/chép thủ công + xác nhận trước khi hủy/tải lại; không autosave hay draft endpoint; sửa `PUBLISHED` có hiệu lực công khai ngay; reorder `CookingSteps` & `RecipeImages` bằng nút `44×44px` với `clientKey` ổn định (`r2/07`, `r2/08`) bảo toàn `STEP` & `Primary`.
  - **Admin Self-Protection (`WP04-E2B`):** Gắn badge **`Bạn (Đang đăng nhập)`**, vô hiệu hóa tự khóa/vô hiệu hóa/gỡ `ADMIN`, không có nút Xóa user, và nêu rõ kiểm soát Backend là thẩm quyền tối hậu (`r2/09`).
- Các ảnh R1 bị thay thế đã được chuyển ra kho lưu trữ ngoài repository; toàn bộ luồng tương ứng hiện dùng `screenshots/r2/01..10` (`r2/01..02`, `r2/03..04`, `r2/05`, `r2/07..08`, `r2/09`).

## 3. Lộ trình triển khai & Dependency Matrix (Chính thức sau `WP04-E0-R1`)

| WP | Tên | Phạm vi chính | Prerequisite | Status |
|---|---|---|---|---|
| `WP04-E0` | Recipe & User Admin Design Spec + Prototype | Spec + API Matrix + Prototype + Gemini Review | WP04-D2 accepted | `DESIGN_REVIEW` |
| `WP04-E1A` | Moderation Concurrency Precondition (`If-Match` / `412` / `428`) | Conditional Request cho `publish` & `reject` + atomic moderation check/log + tests | WP04-E0 approved | `NOT_STARTED` |
| `WP04-E1B1` | Recipe Management UI | `/admin/recipes`, detail, create/edit, cooking steps & images reorder, archive/unarchive/delete/restore | WP04-E0 approved *(không phụ thuộc WP04-E1A)* | `NOT_STARTED` |
| `WP04-E1B2` | Recipe Moderation UI | `/admin/recipes/review`, review detail, history, `publish` / `reject` với `If-Match` (`412`/`428`) + reload-and-re-review | WP04-E0 approved **và WP04-E1A accepted** | `NOT_STARTED` |
| `WP04-E2A` | User Admin Optimistic Concurrency (`admin_version`) | Migration thêm `admin_version` cho `users` + `409 USER_VERSION_CONFLICT` + tests | WP04-E0 approved *(đề xuất tách riêng khỏi E1A)* | `NOT_STARTED` |
| `WP04-E2B` | User Management UI | `/admin/users`, `/admin/users/[id]`, filter, self-protection UI, status/roles concurrency conflict UX | WP04-E0 approved **và WP04-E2A accepted** | `NOT_STARTED` |

## 4. Prompt đề xuất gửi Gemini Review

```markdown
Bạn là chuyên gia UX, Accessibility và Design System cho sản phẩm Cookly (Smart Recipe & Cooking Platform).
Hãy review độc lập thiết kế 3 phân hệ Admin của Cookly gồm: Quản lý công thức (WP04-E1B1), Kiểm duyệt công thức (WP04-E1B2) và Quản lý người dùng (WP04-E2B), dựa trên `DESIGN_SPECIFICATION.md`, `API_CAPABILITY_MATRIX.md` và bộ ảnh hiện hành trong `screenshots/` (`desktop/`, `tablet/`, `mobile/`, `r2/01..10`, `r1/02,06,08`).

**1. Bối cảnh & Prototype vs Sản phẩm thật.**
- Người dùng mục tiêu là quản trị viên (`ROLE_ADMIN`), thao tác chính trên Desktop (≥1280px) và có hỗ trợ Tablet/Mobile.
- Giao diện bạn đang xem là **HTML Prototype dùng fixture bộ nhớ cục bộ** (`CONTROLLED DESIGN FIXTURE`). Banner fixture và thanh công cụ “Mô phỏng (không thuộc UI)” chỉ để minh họa các kịch bản lỗi/xung đột; không đưa vào sản phẩm thật.

**2. Design System đã chốt (KHÔNG đề xuất thay đổi token cốt lõi).**
- Hướng mỹ thuật: Warm Modern — Editorial Food — Premium Minimalist.
- Token: Nền `#F5EFE4`, Surface `#FFFFFF` / `#FAF7F2`, Viền `#E9E1D5`, Primary CTA nền `#87977A` chữ `#211F1B`, Sage ink `#4E5B44`, Terracotta `#D9825B`, Butter `#F0D58B`, Danger `#B84A39`. Font Lora (Heading) + Plus Jakarta Sans (UI), số dùng `tabular-nums`. Admin Shell giữ nguyên chuẩn WP04-D0/D1/D2.

**3. Ràng buộc Backend & Quyết định kiến trúc (mọi góp ý UI/UX phải tôn trọng các ràng buộc này):**
- **Sắp xếp lại & tách pha:** `WP04-E1B1` (Recipe Management UI) độc lập và triển khai được ngay sau `WP04-E0` dựa trên `PUT /api/v1/admin/recipes/{id}` (đã có `version` + `409 RECIPE_VERSION_CONFLICT`). Riêng `WP04-E1B2` (Moderation UI) phải chờ `WP04-E1A`, và `WP04-E2B` (User UI) phải chờ `WP04-E2A`.
- **Kiểm soát đồng thời cho Publish/Reject (`WP04-E1A` — `PROPOSED BACKEND CHANGE`):** Backend hiện tại chưa kiểm version ở `publish`/`reject`. Thiết kế và prototype R2.2 (`screenshots/r2/01..05`) minh họa luồng đề xuất **`PROPOSED FUTURE BACKEND CONTRACT — NOT CURRENTLY IMPLEMENTED`**: `GET` trả strong `ETag` opaque từ server (qua CORS `ETag` exposed header — **client tuyệt đối không tự dựng từ `version`**), `Publish`/`Reject` gửi `If-Match`, Backend kiểm tra precondition, trạng thái và mutation trong cùng transaction — thiếu header trả `428 PRECONDITION_REQUIRED` (`r2/03`), không khớp trả `412 PRECONDITION_FAILED` (`r2/04`), không ghi Moderation Log khi conflict, giữ nguyên lý do từ chối đã nhập và buộc tải lại rà soát bản mới cùng ETag mới (`r2/05`) trước khi xác nhận lại.
- **Xung đột `PUT` trong Editor (`WP04-E1B1`):** `409 RECIPE_VERSION_CONFLICT` tách biệt với `412`, giữ nguyên toàn bộ form chưa lưu, hỗ trợ `Sao chép bản đang sửa (JSON)` + xác nhận trước khi bỏ dữ liệu để tải lại (`r2/06`, `r2/10`).
- **Kiểm soát đồng thời cho User Status/Roles (`WP04-E2A` — `PROPOSED BACKEND CHANGE`):** Backend hiện tại chưa phát hiện ghi đè đồng thời trên user (`lastLoginAt` cập nhật khi user đăng nhập nên không được dùng `updatedAt` hay `@Version` chung). Đề xuất `WP04-E2A` thêm cột `users.admin_version BIGINT NOT NULL DEFAULT 0` và trả `409 USER_VERSION_CONFLICT` (ảnh `r1/06_user_409_proposed.png` là bản đề xuất tương lai).
- **Sắp xếp bước nấu & hình ảnh (`WP04-E1B1`):** Backend dùng `stepNumber` liên tục `1..N`, tạo lại UUID mới khi `PUT` và gắn ảnh `STEP` theo `stepNumber`; ảnh bìa ưu tiên `primary=true` rồi tới `COVER` có `sortOrder` nhỏ nhất. Thiết kế dùng nút Lên/Xuống (`↑`/`↓`) `≥44×44px` với `clientKey` ổn định (`r2/07`), giữ focus `:focus-visible`, `aria-live="polite"`, tự cập nhật `STEP` image & hiển thị rõ ảnh bìa (`r2/08`), không xóa ảnh nếu bước bị xóa mà cảnh báo gắn lại bước. Chưa có drag-and-drop trong MVP.
- **Sửa công thức `PUBLISHED`:** Backend áp dụng thay đổi công khai ngay lập tức, không tạo nhánh nháp hay duyệt lại; UI bắt buộc hiện banner cảnh báo rõ trước khi lưu; không có autosave hay draft endpoint.
- **Hàng đợi duyệt:** API danh sách chỉ có `createdAt`, không có `submittedAt` hay SLA -> dùng nhãn **“Ngày tạo”** (`createdAt,asc`).
- **Quản lý người dùng & Tự bảo vệ (`r2/09`):** Gắn badge **`Bạn (Đang đăng nhập)`**; không có chức năng xóa user, tạo user, hay đặt lại mật khẩu. Tự khóa/tự vô hiệu hóa/tự gỡ `ADMIN` bị vô hiệu hóa ở UI và truyền đạt rõ kiểm soát tại Backend (`422 SELF_ADMIN_ACTION_NOT_ALLOWED`, `409 LAST_ACTIVE_ADMIN_REQUIRED`) luôn giữ thẩm quyền tối hậu. Đổi role hoặc khóa/vô hiệu hóa sẽ tăng `auth_version` nội bộ (không bao giờ lộ ra UI) và thu hồi toàn bộ refresh token ngay.
- **Không có bulk action & recipe đã xóa mềm:** Không có bulk action; recipe xóa mềm không mở màn Detail được (chỉ xem được `moderation-logs` và khôi phục `restore` từ danh sách `includeDeleted=true`).

**4. Câu hỏi cần bạn đánh giá kỹ:**
1. **Luồng kiểm duyệt & an toàn quyết định:** Trên `04_queue`, `05_review_detail`, `r2/01..02` và `r2/05`, Admin có đủ ngữ cảnh (trạng thái, version, ETag thực từ server, nguyên liệu/bước, lý do từ chối) trước khi bấm `Xuất bản` / `Từ chối` không?
2. **UX xử lý xung đột & tiên quyết (`428`/`412`/`422`/`409`):** Hộp thoại `428` (`r2/03`), `412` (`r2/04`), thông báo tải lại ETag thực (`r2/05`), và luồng `409` giữ form + sao chép JSON trên Editor (`r2/06`, `r2/10`) đã đủ rõ ràng, an toàn và tách biệt chưa?
3. **Sắp xếp bước & ảnh (`r2/07`, `r2/08`, `r1/08`):** Nút `↑`/`↓`, gắn `clientKey`, tự cập nhật `STEP` theo bước, cảnh báo nếu xóa bước có ảnh, và chọn ảnh `primary`/Cover có trực quan và dễ thao tác không?
4. **Form chỉnh sửa công thức dài (`03_recipe_edit`):** Với công thức có nhiều nhóm nguyên liệu, nhiều bước và nhiều ảnh, có cần điều hướng mục lục nhanh / neo mục hay tinh chỉnh cấu trúc nào trong giới hạn Design System hiện tại không?
5. **Mật độ bảng & card responsive (`desktop`, `tablet`, `mobile`):** Khả năng quét thông tin (`trạng thái`, `nguồn`, `ngày tạo`, `cập nhật`, `thao tác`), khoảng cách chạm (`>= 44px`) và cắt chữ ở từng viewport có điểm nghẽn nào không?
6. **Phân biệt hành động thường vs hành động nguy hiểm/tác động phiên (`user_detail`, `r2/09`, `02_recipe_detail`):** Hậu quả thu hồi refresh token khi khóa/vô hiệu hóa/đổi role, cơ chế tự bảo vệ tài khoản Admin (`Bạn (Đang đăng nhập)`, kiểm soát Backend tối hậu) và banner sửa công thức `PUBLISHED` có đủ nổi bật và dễ hiểu chưa?
7. **Thuật ngữ tiếng Việt & hiển thị mã lỗi kỹ thuật:** Việc giữ các mã như `409`/`412`/`428`/`422` cùng thông điệp tiếng Việt có phù hợp với đối tượng Admin vận hành không?
8. **Accessibility & Visual Hierarchy nhìn thấy trên ảnh:** Tương phản chữ phụ (`#686158`), phân cấp heading, focus/dialog/menu overflow và bố cục `09_forbidden` có lỗi nào cần chỉnh không?

**5. Định dạng trả lời bắt buộc:**
- Chia rõ từng phát hiện theo mức độ **Critical** hoặc **Minor**, kèm tên màn hình / tên file ảnh và đề xuất chỉnh sửa cụ thể (tuân thủ Design System & ràng buộc Backend).
- Kết luận cuối cùng chỉ chọn một trong ba giá trị: **`APPROVED`**, **`APPROVED WITH MINOR CHANGES`**, hoặc **`NEEDS REVISION`**.
```

## 5. Cách chạy HTML prototype cục bộ

```bash
python -m http.server 8765 --bind 127.0.0.1 --directory design/batch04-admin/wp04-e0
```

Mở trình duyệt tới `http://127.0.0.1:8765/index.html`.
