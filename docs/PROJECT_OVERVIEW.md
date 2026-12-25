# PROJECT OVERVIEW – COOKLY

> **Tên dự án:** Cookly – Smart Recipe & Cooking Platform  
> **Tagline:** *"Mỗi ngày một món ngon"*  
> **Giai đoạn hiện tại:** Batch 01 – Project Foundation & System Design

---

## 1. Tổng quan sản phẩm

**Cookly** là nền tảng công thức nấu ăn và trợ lý vào bếp thông minh, kết hợp trải nghiệm khám phá ẩm thực phong cách tạp chí trên **Website** với trợ lý nấu ăn tiện lợi trên **Mobile App**.

Toàn bộ hệ sinh thái vận hành trên nguyên tắc **One Core Platform**:
- **Một Backend REST API duy nhất** (Java + Spring Boot).
- **Một Cơ sở dữ liệu duy nhất** (PostgreSQL).
- **Một Kho lưu trữ hình ảnh thống nhất** (Cloudinary).
- **Một Hệ thống xác thực, phân quyền và quy tắc nghiệp vụ duy nhất**.

Không xây dựng hai Backend tách biệt cho Website và Mobile App. **Website (kèm Admin Dashboard)** sẽ được phát triển và kiểm chứng hoàn chỉnh trước, sau đó **Mobile App** mới được xây dựng và kết nối trực tiếp vào Backend sẵn có.

---

## 2. Giá trị cốt lõi & Định vị hai nền tảng

| Kênh | Định vị trải nghiệm | Mục tiêu sử dụng chính |
| :--- | :--- | :--- |
| **Website (Next.js)** | **Editorial Food Experience** | Khám phá món ngon mỗi ngày trên màn hình rộng, đọc chi tiết công thức với ảnh lớn, tìm kiếm thông minh, tương tác cộng đồng, lập kế hoạch bữa ăn và quản trị hệ thống (**Admin Dashboard** tích hợp). |
| **Mobile App (Expo)** | **Personal Cooking Assistant** | Đồng hành ngay trong gian bếp với thao tác một tay: xem công thức nhanh, **Cooking Mode**, **Cooking Timer**, quản lý **Meal Planner** và tích chọn **Shopping List** khi đi chợ. |

Hai nền tảng chia sẻ **cùng một bản sắc thương hiệu COOKLY** (ấm áp, hiện đại, tối giản, gần gũi thiên nhiên), nhưng tối ưu bố cục và luồng tương tác riêng theo đặc thù thiết bị.

---

## 3. Đối tượng người dùng & Phân quyền (RBAC)

Hệ thống định nghĩa chính xác **3 vai trò** với phạm vi quyền hạn rõ ràng:

### 3.1. `GUEST` (Khách vãng lai – Chưa đăng nhập)
- Xem trang chủ, danh mục món ăn, danh sách công thức đã được `PUBLISHED`.
- Xem chi tiết công thức (nguyên liệu, các bước nấu, hình ảnh, thông tin dinh dưỡng, đánh giá và bình luận công khai).
- Sử dụng tìm kiếm, bộ lọc cơ bản và **Smart Ingredient Search** (tìm món theo nguyên liệu đang có).
- Xem bài viết / hoạt động cộng đồng công khai.
- Đăng ký tài khoản hoặc đăng nhập để mở khóa các tính năng cá nhân hóa.

### 3.2. `USER` (Thành viên đã xác thực)
- Bao gồm toàn bộ quyền của `GUEST`.
- Quản lý hồ sơ cá nhân (`User Profile`), ảnh đại diện, thông tin tài khoản và mật khẩu.
- Lưu công thức yêu thích (`Favorites`).
- Gửi đánh giá sao & nhận xét (`Reviews`), bình luận & phản hồi (`Comments`).
- Tạo/chia sẻ công thức cá nhân hoặc bài viết trong `Community` (tùy thuộc quy trình kiểm duyệt trước khi xuất bản công khai).
- Sử dụng **Meal Planner** (lập thực đơn theo ngày/tuần), **Shopping List** (tự động tổng hợp hoặc thêm tay nguyên liệu cần mua).
- Sử dụng **Cooking Mode** và **Cooking Timer** (trải nghiệm tối ưu trên Mobile và đồng bộ Web).
- Nhận thông báo (`Notifications`) về tương tác, nhắc lịch nấu ăn hoặc trạng thái duyệt nội dung.
- Gửi báo cáo nội dung vi phạm (hỗ trợ `Content Moderation`).

### 3.3. `ADMIN` (Quản trị viên hệ thống)
- Bao gồm quyền truy cập **Admin Dashboard** tích hợp bên trong Website.
- Quản lý người dùng (`User Management`): xem danh sách, kích hoạt/khóa tài khoản, phân quyền hợp lệ.
- Quản lý danh mục (`Category Management`) và từ điển nguyên liệu chuẩn (`Ingredient Management`).
- Quản lý vòng đời công thức (`Recipe Management`): tạo, chỉnh sửa, kiểm duyệt (`Draft`, `Pending Review`, `Published`, `Rejected`, `Archived`).
- Vận hành hệ thống **Excel / ZIP Recipe Import**: upload gói `cookly_recipes_import.zip`, xem kết quả validate/preview, xác nhận import, theo dõi lịch sử import và **phê duyệt / publish** thủ công.
- Kiểm duyệt nội dung (`Content Moderation`): xử lý báo cáo vi phạm, kiểm duyệt công thức người dùng gửi, bình luận, đánh giá và bài đăng cộng đồng.

---

## 4. Phạm vi chức năng nghiệp vụ đã chốt

Toàn bộ **23 nhóm chức năng** sau đây thuộc phạm vi chính thức của Cookly:

| STT | Chức năng | Mô tả nghiệp vụ cốt lõi |
| :-: | :--- | :--- |
| 01 | **Authentication** | Đăng ký, đăng nhập, JWT Access/Refresh Token, đăng xuất, bảo vệ route theo vai trò. |
| 02 | **User Management** | Quản trị danh sách tài khoản, trạng thái hoạt động và vai trò người dùng trên Admin Dashboard. |
| 03 | **Recipe Management** | Tạo, cập nhật, quản lý trạng thái vòng đời công thức, liên kết `recipe_code` duy nhất. |
| 04 | **Category Management** | Quản lý phân loại món ăn (bữa sáng, món chính, tráng miệng, chế độ ăn, vùng miền...). |
| 05 | **Ingredient Management** | Quản lý từ điển nguyên liệu chuẩn hóa và thành phần nguyên liệu trong từng công thức. |
| 06 | **Cooking Steps** | Danh sách các bước thực hiện theo thứ tự, kèm mô tả, mẹo nhỏ, thời lượng và ảnh minh họa từng bước. |
| 07 | **Recipe Images** | Quản lý ảnh bìa, bộ ảnh thư viện món ăn và ảnh từng bước nấu lưu trên Cloudinary. |
| 08 | **Search & Filter** | Tìm kiếm từ khóa, lọc theo danh mục, độ khó, thời gian nấu, mức năng lượng và sắp xếp. |
| 09 | **Favorites** | Lưu và quản lý bộ sưu tập công thức yêu thích của người dùng. |
| 10 | **Reviews** | Đánh giá chất lượng công thức bằng thang điểm sao kèm nhận xét và tổng hợp điểm trung bình. |
| 11 | **Comments** | Thảo luận, đặt câu hỏi và phản hồi trực tiếp trên trang chi tiết công thức. |
| 12 | **Community** | Không gian chia sẻ thành phẩm nấu nướng, mẹo bếp núc và kết nối cộng đồng yêu bếp. |
| 13 | **Smart Ingredient Search** | Tìm kiếm công thức phù hợp dựa trên danh sách nguyên liệu sẵn có trong tủ lạnh của người dùng. |
| 14 | **Meal Planner** | Lập kế hoạch bữa ăn (sáng, trưa, tối, bữa phụ) theo lịch ngày/tuần từ thư viện công thức. |
| 15 | **Shopping List** | Danh sách mua sắm thông minh tổng hợp nguyên liệu từ Meal Planner hoặc công thức, hỗ trợ đánh dấu đã mua. |
| 16 | **Cooking Mode** | Giao diện chuyên biệt khi nấu: chữ lớn rõ ràng, hiển thị từng bước tập trung, hạn chế thao tác thừa. |
| 17 | **Cooking Timer** | Bộ đếm ngược thời gian nấu tích hợp theo từng bước hoặc tùy chỉnh nhanh. |
| 18 | **Nutrition Information** | Thông tin dinh dưỡng theo khẩu phần (calories, protein, carbs, fat, fiber...). |
| 19 | **Notification** | Thông báo trong ứng dụng và push notification trên Mobile (Expo Notifications). |
| 20 | **User Profile** | Trang hồ sơ cá nhân: thông tin hiển thị, sở thích, công thức đã lưu/đánh giá và cài đặt tài khoản. |
| 21 | **Admin Dashboard** | Bảng điều khiển quản trị tích hợp trong Website để điều hành toàn bộ hệ thống và số liệu tổng quan. |
| 22 | **Excel / ZIP Recipe Import** | Nhập hàng loạt và cập nhật công thức qua gói ZIP chứa Excel 4 sheet + thư mục `images/`. |
| 23 | **Content Moderation** | Quy trình kiểm duyệt công thức trước khi Publish, xử lý bình luận/đánh giá/bài cộng đồng vi phạm. |

---

## 5. Technology Stack đã chốt

> **Nguyên tắc quản lý phiên bản:** Danh sách công nghệ dưới đây đã được chốt cố định. Việc lựa chọn phiên bản cụ thể của từng framework/thư viện sẽ được thực hiện tại bước scaffold từng ứng dụng để đảm bảo tương thích tốt nhất tại thời điểm triển khai.

### 5.1. Web Frontend (`web/`)
- **Core:** Next.js (App Router), React, TypeScript
- **UI & Styling:** Tailwind CSS
- **Server State & HTTP:** TanStack Query, Axios
- **Form & Validation:** React Hook Form, Zod

### 5.2. Mobile App (`mobile/`)
- **Core:** React Native, Expo, TypeScript, Expo Router
- **Client & Server State:** Zustand, TanStack Query, Axios
- **Form & Validation:** React Hook Form, Zod
- **Native Modules:** Expo Notifications, Expo SecureStore

### 5.3. Backend (`backend/`)
- **Core:** Java, Spring Boot
- **Security:** Spring Security, JWT Authentication
- **Data Access:** Spring Data JPA, Hibernate
- **Validation & Migration:** Bean Validation, Flyway
- **Build & Docs:** Maven, Swagger / OpenAPI

### 5.4. Database & Infrastructure
- **Database:** PostgreSQL
- **Media Storage:** Cloudinary
- **Container & VCS:** Docker Compose, Git, GitHub
- **API & Testing Tools:** Postman, JUnit, Mockito

---

## 6. Hệ thống Import dữ liệu công thức (Tóm tắt điều hành)

Cookly cung cấp cơ chế nhập và cập nhật dữ liệu công thức hàng loạt thông qua gói nén `cookly_recipes_import.zip` gồm `cookly_recipes.xlsx` (4 sheet: `Recipes`, `Ingredients`, `CookingSteps`, `RecipeImages`) và thư mục `images/`.

- Các sheet liên kết chặt chẽ bằng mã **`recipe_code`** duy nhất.
- Quy trình bắt buộc đi qua các bước: **Upload ZIP → Parse Excel → Validate dữ liệu → Kiểm tra ảnh → Phát hiện trùng lặp → Preview → Admin xác nhận Import → Upload ảnh lên Cloudinary → Lưu PostgreSQL → Ghi lịch sử Import → Đưa vào `DRAFT` / `PENDING_REVIEW` → Admin phê duyệt & Publish**.
- Hệ thống **tuyệt đối không tự động Publish** nội dung chưa được Admin kiểm duyệt và hỗ trợ cập nhật an toàn công thức hiện hữu thông qua `recipe_code`.

Chi tiết đặc tả xem tại [IMPORT_TEMPLATE_GUIDE.md](IMPORT_TEMPLATE_GUIDE.md).
