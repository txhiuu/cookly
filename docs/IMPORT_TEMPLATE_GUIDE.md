# IMPORT TEMPLATE GUIDE – COOKLY

Tài liệu này đặc tả toàn bộ chuẩn định dạng gói nén **ZIP**, cấu trúc workbook **Excel 4 sheet**, quy ước **hình ảnh** và **quy trình kiểm duyệt** cho tính năng **Excel / ZIP Recipe Import** của Cookly.

---

## 1. Tổng quan nghiệp vụ

Admin có thể nhập mới hàng loạt hoặc cập nhật các công thức nấu ăn hiện có bằng cách tải lên một gói ZIP chuẩn thông qua **Admin Dashboard**.

- **Khóa liên kết cốt lõi:** Mọi sheet trong Excel và ảnh liên kết đều gắn với nhau qua **`recipe_code`** duy nhất.
- **Hỗ trợ Upsert an toàn:** Cho phép vừa thêm công thức mới vừa cập nhật công thức đã tồn tại thông qua `recipe_code`.
- **Cổng kiểm duyệt bắt buộc:** Dữ liệu sau khi Import **chỉ được đưa vào trạng thái `DRAFT` hoặc `PENDING_REVIEW`**. Hệ thống **tuyệt đối không tự động `PUBLISHED`** bất kỳ công thức nào khi chưa có thao tác phê duyệt của Admin.

---

## 2. Cấu trúc gói ZIP chuẩn

Tên gói gợi ý: `cookly_recipes_import.zip`

```text
cookly_recipes_import.zip
├── cookly_recipes.xlsx
└── images/
    ├── pho-bo.jpg
    ├── bun-cha.jpg
    ├── com-tam.jpg
    └── pho-bo-step-01.jpg
```
*(Các tên file trên chỉ mang tính minh họa quy ước đặt tên theo món ăn thực tế).*

### Quy tắc cấu trúc gói ZIP
1. Tại thư mục gốc (root) bên trong file ZIP phải tồn tại **chính xác 1 file Excel** mang tên `cookly_recipes.xlsx` (không hỗ trợ đọc file ẩn kiểu `.__MACOSX` hoặc file ngoài định dạng `.xlsx`).
2. Thư mục `images/` nằm cùng cấp với `cookly_recipes.xlsx` và chứa toàn bộ tệp ảnh được tham chiếu trong sheet `RecipeImages`.
3. Kiểm tra bảo mật khi giải nén:
   - Chặn **Zip Slip / Path Traversal** (từ chối entry chứa `../` hoặc đường dẫn tuyệt đối).
   - Giới hạn kích thước tổng giải nén và kích thước từng tệp ảnh (được cấu hình cụ thể ở Backend Batch 04).

---

## 3. Quy ước đặt tên & định dạng hình ảnh

- **Định dạng chấp nhận:** `.jpg`, `.jpeg`, `.png`, `.webp`.
- **Quy ước đặt tên file ảnh:**
  - Chữ thường, không dấu tiếng Việt, phân tách bằng dấu gạch ngang (`kebab-case`), không chứa khoảng trắng hoặc ký tự đặc biệt.
  - Ảnh bìa / thư viện: `<recipe-slug>.jpg` hoặc `<recipe-slug>-01.jpg` (ví dụ minh họa: `pho-bo.jpg`, `bun-cha.jpg`).
  - Ảnh bước nấu: `<recipe-slug>-step-<2-chữ-số>.jpg` (ví dụ minh họa: `pho-bo-step-01.jpg`).
- **Tham chiếu trong Excel:** Cột `image_file_name` trong sheet `RecipeImages` khai báo tên file (hoặc đường dẫn tương đối `images/<file-name>` — chuẩn hóa thống nhất theo tên file bên trong `images/`, ví dụ `pho-bo.jpg`). Hệ thống sẽ kiểm tra chính xác sự tồn tại của tệp trong `images/` trước khi cho phép Confirm Import.

---

## 4. Đặc tả chi tiết 4 Sheet trong `cookly_recipes.xlsx`

Workbook bắt buộc có **đúng 4 sheet** với tên chính xác như sau (phân biệt rõ cấu trúc từng sheet):
1. `Recipes`
2. `Ingredients`
3. `CookingSteps`
4. `RecipeImages`

### 4.1. Sheet 1: `Recipes`
Mỗi dòng đại diện cho **1 công thức duy nhất**.

| Tên cột | Bắt buộc | Kiểu dữ liệu | Mô tả & Quy tắc Validate |
| :--- | :---: | :--- | :--- |
| `recipe_code` | Có | String (max 64) | Mã định danh nghiệp vụ duy nhất (ví dụ quy ước: `REC-PHO-BO`). Không trùng trong cùng file. Nếu đã có trong DB → chế độ **Update**. |
| `title` | Có | String (max 200) | Tên món ăn hiển thị. |
| `slug` | Tùy chọn | String (max 220) | URL slug (`kebab-case`). Nếu để trống, hệ thống tự sinh từ `title` + kiểm tra duy nhất. |
| `summary` | Có | String (max 500) | Mô tả ngắn kiểu editorial hiển thị trên card. |
| `description` | Tùy chọn | Text | Câu chuyện món ăn / giới thiệu chi tiết. |
| `category_code` | Có | String | Phải khớp `categories.code` đang hoạt động trong PostgreSQL. |
| `difficulty` | Có | Enum | Một trong: `EASY`, `MEDIUM`, `HARD`. |
| `prep_time_minutes` | Có | Integer (`>= 0`) | Thời gian chuẩn bị (phút). |
| `cook_time_minutes` | Có | Integer (`>= 0`) | Thời gian nấu (phút). |
| `servings` | Có | Integer (`> 0`) | Số khẩu phần tiêu chuẩn. |
| `tags` | Tùy chọn | String | Danh sách tag cách nhau bởi dấu phẩy (ví dụ: `Món nước, Bữa sáng`). |
| `calories` | Tùy chọn | Integer (`>= 0`) | Năng lượng trên 1 khẩu phần (kcal). |
| `protein_g` | Tùy chọn | Decimal (`>= 0`) | Đạm (gram). |
| `carbs_g` | Tùy chọn | Decimal (`>= 0`) | Tinh bột (gram). |
| `fat_g` | Tùy chọn | Decimal (`>= 0`) | Chất béo (gram). |
| `fiber_g` | Tùy chọn | Decimal (`>= 0`) | Chất xơ (gram). |
| `import_status` | Tùy chọn | Enum | Chỉ chấp nhận `DRAFT` hoặc `PENDING_REVIEW` (mặc định `PENDING_REVIEW`). Từ chối nếu điền `PUBLISHED`. |

### 4.2. Sheet 2: `Ingredients`
Mỗi dòng là **1 nguyên liệu thuộc 1 công thức**.

| Tên cột | Bắt buộc | Kiểu dữ liệu | Mô tả & Quy tắc Validate |
| :--- | :---: | :--- | :--- |
| `recipe_code` | Có | String | Phải tồn tại trong sheet `Recipes` của cùng file Excel. |
| `sort_order` | Có | Integer (`>= 1`) | Thứ tự hiển thị nguyên liệu trong công thức. |
| `group_name` | Tùy chọn | String (max 100) | Nhóm nguyên liệu (ví dụ: `Phần nước dùng`, `Phần topping`). |
| `ingredient_code` | Tùy chọn | String | Nếu có, phải khớp `ingredients.code` để liên kết chuẩn Smart Ingredient Search. |
| `ingredient_name` | Có | String (max 150) | Tên nguyên liệu hiển thị. |
| `quantity` | Tùy chọn | Decimal (`> 0`) | Định lượng (cho phép trống với gia vị "tùy thích/vừa đủ"). |
| `unit` | Tùy chọn | String (max 40) | Đơn vị (`g`, `ml`, `muỗng canh`, `quả`...). |
| `preparation_note` | Tùy chọn | String (max 200) | Sơ chế (`thái mỏng`, `đập dập`). |
| `is_optional` | Tùy chọn | Boolean | `TRUE` / `FALSE` (mặc định `FALSE`). |

### 4.3. Sheet 3: `CookingSteps`
Mỗi dòng là **1 bước nấu thuộc 1 công thức**.

| Tên cột | Bắt buộc | Kiểu dữ liệu | Mô tả & Quy tắc Validate |
| :--- | :---: | :--- | :--- |
| `recipe_code` | Có | String | Phải tồn tại trong sheet `Recipes`. |
| `step_number` | Có | Integer (`>= 1`) | Số thứ tự bước. Không trùng trong cùng `recipe_code`, liên tục `1..N`. |
| `title` | Tùy chọn | String (max 150) | Tiêu đề ngắn của bước (hiển thị đẹp trong Mobile Cooking Mode). |
| `instruction` | Có | Text | Nội dung hướng dẫn chi tiết của bước nấu. |
| `duration_seconds` | Tùy chọn | Integer (`>= 0`) | Thời lượng đếm ngược (giây) để tự động kích hoạt **Cooking Timer**. |
| `tip` | Tùy chọn | Text | Mẹo nhỏ hoặc lưu ý nhiệt độ cho bước này. |

### 4.4. Sheet 4: `RecipeImages`
Mỗi dòng là **1 hình ảnh liên kết với công thức** và trỏ tới file trong thư mục `images/`.

| Tên cột | Bắt buộc | Kiểu dữ liệu | Mô tả & Quy tắc Validate |
| :--- | :---: | :--- | :--- |
| `recipe_code` | Có | String | Phải tồn tại trong sheet `Recipes`. |
| `image_file_name` | Có | String | Tên tệp ảnh trong `images/` (ví dụ: `pho-bo.jpg`, `pho-bo-step-01.jpg`). Bắt buộc tồn tại thực tế trong gói ZIP. |
| `image_type` | Có | Enum | `COVER`, `GALLERY`, hoặc `STEP`. |
| `step_number` | Điều kiện | Integer | **Bắt buộc** nếu `image_type = STEP`, và phải khớp với `step_number` tương ứng trong sheet `CookingSteps` của cùng `recipe_code`. Để trống nếu là `COVER` hoặc `GALLERY`. |
| `is_primary` | Tùy chọn | Boolean | `TRUE` / `FALSE`. Mỗi công thức nên có đúng 1 ảnh `COVER` đặt `is_primary = TRUE`. |
| `alt_text` | Tùy chọn | String (max 255) | Mô tả ảnh hỗ trợ SEO & Accessibility. |
| `sort_order` | Tùy chọn | Integer (`>= 0`) | Thứ tự hiển thị trong gallery. |

---

## 5. Quan hệ dữ liệu & Ràng buộc chéo giữa 4 Sheet

```text
Recipes (1) ──< recipe_code >── (N) Ingredients
    │
    ├──< recipe_code >── (N) CookingSteps
    │                         ▲
    │                         │ (step_number khi image_type = STEP)
    └──< recipe_code >── (N) RecipeImages ──► images/<image_file_name> (trong ZIP)
```

### Các lỗi chặn không cho Confirm Import (Blocking Errors)
- Thiếu một trong 4 sheet bắt buộc hoặc thiếu cột bắt buộc.
- Trùng `recipe_code` ngay bên trong sheet `Recipes`.
- Dòng ở `Ingredients`, `CookingSteps`, hoặc `RecipeImages` có `recipe_code` không tồn tại ở sheet `Recipes`.
- Một công thức trong `Recipes` không có bất kỳ nguyên liệu nào (`Ingredients`) hoặc không có bước nấu nào (`CookingSteps`).
- `image_file_name` không tồn tại trong thư mục `images/` của gói ZIP, sai định dạng hoặc bị hỏng.
- `image_type = STEP` nhưng thiếu `step_number` hoặc `step_number` không tồn tại trong `CookingSteps` của công thức đó.
- `category_code` không tồn tại trong hệ thống.

---

## 6. Quy trình Import 12 bước & Kiểm duyệt bắt buộc

1. **Upload ZIP:** Admin tải file `cookly_recipes_import.zip` từ Admin Dashboard (`POST /api/v1/admin/imports/preview`).
2. **Parse Excel:** Backend giải nén an toàn vào vùng nhớ tạm, đọc lần lượt 4 sheet trong `cookly_recipes.xlsx`.
3. **Validate dữ liệu:** Kiểm tra kiểu dữ liệu, độ dài, enum, ràng buộc bắt buộc và liên kết chéo `recipe_code`.
4. **Kiểm tra ảnh:** Đối chiếu từng `image_file_name` trong `RecipeImages` với tệp thực tế trong thư mục `images/`.
5. **Phát hiện trùng lặp:** Truy vấn bảng `recipes` trong PostgreSQL theo `recipe_code` để phân loại rõ công thức nào sẽ **CREATE mới** và công thức nào sẽ **UPDATE công thức hiện có**.
6. **Preview:** Trả về cho Admin Dashboard báo cáo chi tiết (số lượng tạo mới, số lượng cập nhật, danh sách cảnh báo/lỗi theo từng sheet và số dòng, chưa ghi bảng `recipes` và chưa upload ảnh lên Cloudinary).
7. **Admin xác nhận Import:** Admin rà soát màn hình Preview; chỉ khi không còn lỗi chặn (hoặc theo quy tắc xử lý hợp lệ), Admin nhấn **Xác nhận Import** (`POST /api/v1/admin/imports/{batchId}/confirm`).
8. **Upload ảnh lên Cloudinary:** Backend upload toàn bộ ảnh hợp lệ lên Cloudinary và nhận về `public_id` + `secure_url`.
9. **Lưu dữ liệu vào PostgreSQL:** Thực thi giao dịch `@Transactional` tạo mới hoặc cập nhật `recipes`, `recipe_nutrition`, `recipe_ingredients`, `cooking_steps`, `recipe_images`.
10. **Ghi nhận lịch sử Import:** Lưu thông tin đợt nhập vào `import_batches` và từng dòng `recipe_code` vào `import_batch_items` để phục vụ truy vết.
11. **Đưa vào `DRAFT` hoặc `PENDING_REVIEW`:** Mọi công thức vừa tạo mới hoặc cập nhật từ Import đều mang trạng thái `DRAFT` hoặc `PENDING_REVIEW` (tuyệt đối không tự `PUBLISHED`).
12. **Admin phê duyệt & Publish:** Admin kiểm tra lại công thức hiển thị thực tế trên màn hình quản trị và nhấn **Approve & Publish** để đưa món ăn ra Website và Mobile App.

---

## 7. Quy tắc cập nhật công thức qua `recipe_code`

- Khi một `recipe_code` đã tồn tại trong PostgreSQL:
  - Các trường metadata của `recipes` và `recipe_nutrition` được cập nhật theo sheet `Recipes`.
  - Danh sách `recipe_ingredients`, `cooking_steps`, và `recipe_images` được đồng bộ lại theo bộ dữ liệu mới từ Excel/ZIP (xử lý dọn ảnh cũ trên Cloudinary một cách an toàn sau khi transaction DB thành công).
  - Các tương tác hiện hữu của người dùng gắn với `recipe_id` (`favorites`, `reviews`, `comments`, `meal_plans`) được **bảo toàn** nhờ khóa chính nội bộ `recipes.id` không đổi.
  - Trạng thái công thức được chuyển về `PENDING_REVIEW` (hoặc `DRAFT`) để Admin kiểm duyệt lại nội dung vừa cập nhật trước khi tái xuất bản (`PUBLISHED`), trừ khi chính sách chỉnh sửa bảo trì nhỏ được định nghĩa riêng ở Batch 04.
