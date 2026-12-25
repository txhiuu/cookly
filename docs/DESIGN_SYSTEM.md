# DESIGN SYSTEM – COOKLY

> **Thương hiệu:** **COOKLY**  
> **Tagline:** *"Mỗi ngày một món ngon"*  
> **Phong cách chủ đạo:** Warm Modern • Editorial Food • Premium Minimalist • Natural Lifestyle

---

## 1. Triết lý thiết kế

Cookly mang tinh thần của một gian bếp tràn ánh nắng buổi sáng: **ấm áp, tinh tế, sạch sẽ và gần gũi với nguyên liệu tự nhiên**. Thiết kế không sử dụng hiệu ứng neon hay màu sắc công nghiệp gắt, mà tập trung làm nổi bật **nhiếp ảnh món ăn chân thực** trên nền kem ấm dịu mắt.

---

## 2. Bảng màu thống nhất (Color Palette)

### 2.1. Core Brand Tokens (Đã chốt)

| Tên Token | Tên màu | Mã Hex | Vai trò & Ngữ cảnh sử dụng |
| :--- | :--- | :---: | :--- |
| `--color-bg-canvas` | **Warm Beige** | `#F5EFE4` | Nền tổng thể (page background) cho Website và nền chủ đạo dịu mắt trên Mobile. |
| `--color-surface` | **White** | `#FFFFFF` | Nền thẻ công thức (card), modal, sheet, input fields, bảng dữ liệu Admin. |
| `--color-accent-sage` | **Sage Green** | `#87977A` | Nhấn thảo mộc tự nhiên: tag danh mục/dinh dưỡng, nút phụ, trạng thái hoàn thành, badge `PUBLISHED`. |
| `--color-accent-terracotta` | **Terracotta** | `#D9825B` | Màu nhấn chính (Primary CTA): nút "Bắt đầu nấu", "Lưu công thức", trạng thái active, điểm nhấn thương hiệu. |
| `--color-accent-butter` | **Butter Yellow** | `#F0D58B` | Điểm nhấn ấm: biểu tượng sao đánh giá (`Reviews`), thẻ mẹo bếp, highlight **Cooking Timer** & tag chuẩn bị. |
| `--color-text-primary` | **Text Primary** | `#302D27` | Tiêu đề, nội dung hướng dẫn nấu ăn, văn bản chính (độ tương phản cao, ấm hơn đen thuần). |
| `--color-text-secondary` | **Text Secondary** | `#817A70` | Metadata phụ (thời gian nấu, khẩu phần, tác giả, ghi chú, placeholder, nhãn phụ). |

### 2.2. Derived Semantic & Surface Tokens (Đề xuất hỗ trợ triển khai)
*(Giữ đúng sắc độ ấm từ bảng màu chính, dùng cho đường viền, hover và cảnh báo hệ thống)*:
- **Border Subtle:** `#E5DDD0` (viền mảnh phân tách card/bảng trên nền `#F5EFE4` hoặc `#FFFFFF`).
- **Surface Tint (Beige Soft):** `#FAF7F2` (nền xen kẽ bảng Admin hoặc box nguyên liệu).
- **Terracotta Hover:** `#C56F49` (trạng thái hover/pressed của nút chính).
- **Sage Tint:** `#EEF2EB` (nền nhạt cho badge thành công / nguyên liệu đã có).
- **Butter Tint:** `#FBF4DC` (nền nhạt cho hộp mẹo đầu bếp / cảnh báo nhẹ `PENDING_REVIEW`).
- **Error / Destructive (Warm Brick):** `#B84A39` (lỗi form, báo cáo vi phạm, lỗi validation Import).

### 2.3. Quy tắc tương phản (Accessibility)
- Văn bản `#302D27` trên nền `#F5EFE4` và `#FFFFFF` đạt tỷ lệ tương phản cao dễ đọc lâu.
- Trên nền nút **Terracotta (`#D9825B`)**, ưu tiên chữ `#FFFFFF` cỡ chữ từ `14px` SemiBold trở lên (hoặc `#302D27` khi dùng nền nhạt **Butter Yellow `#F0D58B`**).
- Tránh đặt chữ `#817A70` cỡ quá nhỏ trên nền tối hoặc nền ảnh không có lớp phủ gradient nhẹ.

---

## 3. Hệ thống Typography

| Vai trò | Định hướng Font | Đặc tả sử dụng |
| :--- | :--- | :--- |
| **Editorial Display (Web)** | Serif thanh lịch (ví dụ nhóm Playfair Display / Lora / Newsreader — chốt cụ thể khi scaffold) | Tiêu đề Hero, tên món ăn chính trên trang chi tiết công thức, trích dẫn tạp chí ẩm thực. |
| **UI & Body (Web & Mobile)** | Sans-serif hiện đại, hỗ trợ tiếng Việt hoàn hảo (ví dụ nhóm Plus Jakarta Sans / Be Vietnam Pro / Inter) | Nội dung các bước nấu, thanh điều hướng, bảng Admin, form, nhãn nút. |
| **Numeric Precision** | Bật `font-variant-numeric: tabular-nums` | Định lượng nguyên liệu (`250 g`), thông số dinh dưỡng (`420 kcal`), và đồng hồ đếm ngược **Cooking Timer** (`05:00`) để không nhảy số khi đếm. |

### Thang cỡ chữ tham khảo
- **Display Hero (Web):** `36px – 48px`, Line-height `1.15`, Tight tracking.
- **Recipe Title (Page):** `28px – 36px` (Web) / `24px – 28px` (Mobile).
- **Section Heading:** `20px – 24px`, Weight `600`.
- **Body / Step Instruction:** `16px` (`18px–20px` trong **Cooking Mode** để đọc từ xa trong bếp), Line-height `1.6`.
- **Metadata / Caption:** `13px – 14px`, màu `#817A70`.

---

## 4. Spacing, Border Radius & Elevation

- **Hệ lưới Spacing (8pt / 4pt scale):** `4px`, `8px`, `12px`, `16px`, `24px`, `32px`, `48px`, `64px`.
- **Border Radius:**
  - Nút & Input: `10px – 12px` (mềm mại, hiện đại).
  - Recipe Cards & Panels: `16px – 20px`.
  - Pills / Tags / Chips: `9999px` (full rounded).
- **Elevation (Bóng đổ nhẹ tự nhiên):**
  - Ưu tiên viền mảnh `#E5DDD0` kết hợp bóng đổ cực nhẹ `0 4px 20px rgba(48, 45, 39, 0.05)` thay vì drop-shadow nặng nề.

---

## 5. Định hướng trải nghiệm riêng biệt theo nền tảng

> **Nguyên tắc vàng:** Website và Mobile App dùng chung thương hiệu và bảng màu COOKLY, nhưng **không được sao chép nguyên xi một giao diện cho cả hai**.

### 5.1. Website (`web/`) – *Editorial Food Experience & Admin Dashboard*
- **Bố cục Desktop rộng:** Khai thác container rộng (`1280px – 1360px`), khoảng trắng thoáng đãng tạo cảm giác tạp chí ẩm thực cao cấp.
- **Hình ảnh món ăn lớn:** Ảnh bìa tỷ lệ `16:9` hoặc `4:3` sắc nét, ít chữ đè lên ảnh, giữ trọng tâm vào màu sắc tự nhiên của món ăn.
- **Trang chi tiết công thức:** Bố cục 2 cột trên Desktop (cột trái/sticky cho Nguyên liệu & Nutrition; cột phải rộng cho Câu chuyện món ăn, Các bước nấu kèm ảnh minh họa, Reviews & Comments).
- **Responsive toàn diện:** Tự động chuyển đổi mượt mà cho Desktop, Tablet (2 cột) và Mobile Web (1 cột).
- **Admin Dashboard (Tích hợp trong Website):**
  - Giao diện thanh lịch trên nền `#FAF7F2` / `#FFFFFF`, thanh điều hướng bên gọn gàng.
  - Ưu tiên bảng dữ liệu rõ ràng cho kiểm duyệt công thức (`DRAFT`, `PENDING_REVIEW`, `PUBLISHED`), báo cáo vi phạm và màn hình Preview gói ZIP Import nhiều cột.

### 5.2. Mobile App (`mobile/`) – *Personal Cooking Assistant*
- **Tối ưu thao tác một tay (Android & iOS):**
  - Điều hướng chính qua Bottom Tab Bar (Khám phá, Tìm nguyên liệu, Thực đơn/Đi chợ, Yêu thích/Hồ sơ).
  - Các nút hành động thường xuyên (Bắt đầu nấu, Thêm vào Meal Plan, Tick mua nguyên liệu) đặt trong **thumb-zone** ở phần dưới màn hình.
- **Cooking Mode chuyên biệt:**
  - Giao diện tối giản tuyệt đối, loại bỏ thanh điều hướng thừa.
  - Hiển thị từng bước nấu với font chữ lớn (`18px–22px`), tiến độ rõ ràng (`Bước 2 / 6`), nút `Trước` / `Tiếp theo` to bản dễ chạm khi tay đang bận nấu.
- **Cooking Timer tích hợp:**
  - Tự động đọc `duration_seconds` của bước hiện tại để hiển thị nút bấm 1 chạm (`Bật hẹn giờ 10:00`), hỗ trợ chạy nhiều timer song song bằng thanh nổi màu **Butter Yellow (`#F0D58B`)** / **Terracotta (`#D9825B`)**.
- **Meal Planner & Shopping List:**
  - Vuốt/chọn ngày nhanh theo tuần; danh sách đi chợ nhóm theo loại nguyên liệu, hàng mục cao tối thiểu `48dp` với checkbox lớn dễ tick bằng một ngón tay.
