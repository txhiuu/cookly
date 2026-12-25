# CODING CONVENTIONS – COOKLY

Tài liệu này quy định tiêu chuẩn lập trình thống nhất cho toàn bộ Monorepo **Cookly** (`backend/`, `web/`, `mobile/`), nhằm đảm bảo mã nguồn sạch, nhất quán, dễ review và dễ mở rộng qua cả 9 Batch.

---

## 1. Quy chuẩn chung toàn Monorepo

### 1.1. Git Workflow & Commit Messages
- **Nhánh chính:**
  - `main`: Mã nguồn ổn định đã nghiệm thu theo Batch / Release.
  - `develop`: Nhánh tích hợp tính năng đang phát triển.
  - Nhánh tính năng: `feat/<batch-or-scope>-<short-name>`, `fix/<scope>-<short-name>`, `docs/<short-name>`.
- **Conventional Commits:**
  - `feat: ...`, `fix: ...`, `docs: ...`, `refactor: ...`, `test: ...`, `chore: ...`.
- **Nguyên tắc trước khi merge:**
  - Không commit file `.env`, credentials, key bí mật, file build hoặc gói ZIP tạm.
  - Mọi biến môi trường mới phải được khai báo mẫu trong `.env.example` của module tương ứng.

### 1.2. Nguyên tắc chất lượng mã nguồn chung
- Hàm ngắn, tập trung một trách nhiệm (Single Responsibility), ưu tiên early return thay cho lồng ghép `if/else` sâu.
- Không copy-paste logic trùng lặp: trích xuất helper hoặc service dùng chung.
- Không tạo mock/hardcode dữ liệu giả thay thế cho luồng API thật trong production code.
- Mọi thay đổi API Contract ở `backend/` phải cập nhật đồng bộ tài liệu Swagger/OpenAPI và `docs/API_DOCUMENTATION.md`.

---

## 2. Quy chuẩn Backend – Java & Spring Boot (`backend/`)

### 2.1. Cấu trúc Package (Modular Monolith)
Tổ chức theo domain module dưới `com.cookly`:
```text
com.cookly
├── common/             # BaseEntity, ApiResponse, GlobalExceptionHandler, SecurityUtils, PageMeta
├── config/             # SecurityConfig, CorsConfig, OpenApiConfig, CloudinaryConfig
├── auth/               # controller, service, repository, dto, security (JWT filter & provider)
├── user/               # controller, service, repository, entity, dto, mapper
├── category/
├── ingredient/
├── recipe/
├── interaction/        # favorites, reviews, comments
├── community/
├── planner/            # meal plans & shopping lists
├── notification/
├── admin/
├── recipeimport/       # ZIP extractor, Excel parser, validator, preview/confirm engine
└── media/              # Cloudinary service adapter
```

### 2.2. Quy tắc Layering & DTO
- **Controller:** Chỉ chịu trách nhiệm nhận HTTP request, kích hoạt `@Valid`, kiểm tra quyền (`@PreAuthorize`), gọi Service và bọc kết quả trong `ApiResponse<T>`. Không chứa business logic hay truy cập Repository trực tiếp.
- **DTO Separation:** Tuyệt đối **không expose JPA `@Entity`** trực tiếp qua Request/Response của Controller. Tách rõ `*Request` và `*Response` DTO (có thể dùng Java `record` cho DTO bất biến).
- **Service:** Chứa toàn bộ business rules, quản lý `@Transactional` (mặc định `@Transactional(readOnly = true)` cho các hàm đọc trên service truy vấn), ném domain exception rõ nghĩa (ví dụ `ResourceNotFoundException`, `BusinessRuleException`, `DuplicateResourceException`).
- **Exception Handling:** Tập trung xử lý lỗi tại `GlobalExceptionHandler` (`@RestControllerAdvice`), trả về format chuẩn đã thống nhất trong `API_DOCUMENTATION.md`.

### 2.3. JPA, Hibernate & Flyway
- Mọi thay đổi schema bắt buộc đi qua **Flyway** trong `src/main/resources/db/migration/` với quy tắc đặt tên:
  `V<version>__<snake_case_description>.sql` (ví dụ: `V1__init_core_schema.sql`).
- Không bật `spring.jpa.hibernate.ddl-auto=update` trên staging/production; dùng `validate` để Flyway làm chủ schema.
- Khai báo quan hệ `@ManyToOne` / `@OneToMany` mặc định `FetchType.LAZY` để tránh N+1 query; sử dụng `@EntityGraph` hoặc `JOIN FETCH` có chủ đích.

### 2.4. Kiểm thử Backend (JUnit 5 + Mockito)
- Mỗi module nghiệp vụ trọng yếu phải có unit test cho lớp Service bằng **JUnit 5 + Mockito**.
- Tên test method theo chuẩn `should_<ExpectedBehavior>_when_<Condition>`.
- Đặc biệt bắt buộc có bộ test kỹ lưỡng cho:
  - Phân quyền RBAC (`GUEST`, `USER`, `ADMIN`) & trạng thái `PUBLISHED` guard.
  - Logic **ZIP/Excel Import** (validate 4 sheet, đối chiếu ảnh, trùng `recipe_code`, giữ trạng thái `DRAFT`/`PENDING_REVIEW`).
  - Logic quy đổi khẩu phần & gộp nguyên liệu **Meal Planner → Shopping List**.

---

## 3. Quy chuẩn Web Frontend – Next.js + TypeScript (`web/`)

### 3.1. Cấu trúc thư mục dự kiến (`src/`)
```text
src/
├── app/                # Next.js App Router pages, layouts, route groups: (public), (auth), (user), admin/
├── features/           # Code theo domain: auth, recipes, planner, shopping, community, admin-import...
│   └── <feature>/
│       ├── api/        # Hàm gọi Axios endpoint của feature
│       ├── components/ # UI components riêng của feature
│       ├── hooks/      # TanStack Query hooks (useRecipes, useToggleFavorite...)
│       ├── schemas/    # Zod validation schemas & inferred types
│       └── types/      # TypeScript interfaces/types
├── components/         # Shared UI primitives (Button, Card, Modal, Badge, EditorialImage...)
├── lib/                # axiosClient, queryClient, formatters, constants, auth helpers
└── styles/             # Tailwind CSS config & global design tokens
```

### 3.2. Server Components vs Client Components
- Mặc định sử dụng **React Server Components (RSC)** cho các trang đọc công thức, trang chủ editorial, danh mục để tối ưu SEO và hiệu năng tải ban đầu.
- Chỉ thêm `'use client'` ở cấp component nhỏ nhất cần tương tác state, hooks (`useState`, `useEffect`), TanStack Query hoặc React Hook Form.

### 3.3. Data Fetching, Forms & Styling
- **TypeScript Strict:** Bật `"strict": true`; tránh dùng `any` (dùng `unknown` và type guard nếu cần).
- **Axios & TanStack Query:**
  - Dùng chung một `axiosInstance` cấu hình `baseURL`, timeout và interceptor gắn token / tự động refresh token.
  - Tập trung `queryKeys` theo domain để `invalidateQueries` nhất quán sau mọi mutation (ví dụ: sau khi đánh dấu favorite hoặc publish recipe).
- **React Hook Form + Zod:** Mọi form (đăng nhập, đăng ký, đánh giá, bình luận, tạo công thức, form Admin) dùng `zodResolver` và suy diễn type bằng `z.infer<typeof schema>`.
- **Tailwind CSS:** Khai báo màu sắc, font chữ, spacing của COOKLY trong cấu hình theme (tuân thủ `DESIGN_SYSTEM.md`), không hardcode mã hex rải rác trong component.
- **Đặt tên:** Components dùng `PascalCase.tsx`; hooks dùng `useSomething.ts`; utilities dùng `camelCase.ts` hoặc `kebab-case.ts` nhất quán trong toàn dự án.

---

## 4. Quy chuẩn Mobile App – React Native + Expo (`mobile/`)

### 4.1. Cấu trúc thư mục dự kiến (`src/` + `app/`)
```text
mobile/
├── app/                # Expo Router file-based routes: (auth)/, (tabs)/, recipe/[id].tsx, cooking/[id].tsx
└── src/
    ├── features/       # auth, recipes, cooking, planner, shopping, community, notifications
    ├── components/     # Shared mobile primitives (BottomSheet, PrimaryButton, RecipeCard, TimerPill...)
    ├── stores/         # Zustand stores (authSessionStore, cookingModeStore, timerStore)
    ├── lib/            # axiosClient, secureStore (Expo SecureStore), queryClient, notificationHelper
    └── theme/          # Tokens từ DESIGN_SYSTEM.md (colors, typography, spacing, radii)
```

### 4.2. Tách bạch State: Zustand vs TanStack Query
- **TanStack Query:** Quản lý toàn bộ **Server State** (công thức, danh mục, favorites, meal plan, shopping list, thông báo).
- **Zustand:** Chỉ quản lý **Client / UI / Ephemeral State**, ví dụ:
  - Trạng thái phiên đăng nhập đã hydrate từ SecureStore.
  - Trạng thái **Cooking Mode** (bước hiện tại đang nấu, giữ sáng màn hình).
  - Trạng thái **Cooking Timer** (danh sách bộ đếm đang chạy theo bước nấu).

### 4.3. Bảo mật & Trải nghiệm di động
- **Expo SecureStore:** Bắt buộc dùng `Expo SecureStore` để lưu Access/Refresh Token; không lưu token nhạy cảm trong storage thường không mã hóa.
- **Expo Notifications:** Xin quyền thông báo đúng ngữ cảnh (sau đăng nhập hoặc khi người dùng bật nhắc lịch Meal Planner), đồng bộ token lên `/api/v1/devices/push-token` và hủy token khi đăng xuất.
- **Form & Validation:** Dùng **React Hook Form + Zod** tương tự Web.
- **Ergonomics:** Tôn trọng `SafeAreaView`, tránh che nút bởi bàn phím (`KeyboardAvoidingView`), kích thước vùng chạm tối thiểu `44x44pt`, ưu tiên nút hành động chính ở nửa dưới màn hình cho thao tác một tay.
