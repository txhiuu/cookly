# Cookly – Smart Recipe & Cooking Platform

> **Tagline:** *"Mỗi ngày một món ngon"*

**Cookly** là hệ sinh thái công thức nấu ăn đa nền tảng bao gồm **Website** (trải nghiệm tạp chí ẩm thực kết hợp **Admin Dashboard**) và **Mobile App** (trợ lý nấu ăn cá nhân), cùng sử dụng chung một **Backend REST API**, **PostgreSQL Database**, **Cloudinary Media Storage**, hệ thống xác thực và quy tắc nghiệp vụ.

---

## 1. Trạng thái hiện tại

- **Batch đã hoàn thành:**
  - `BATCH 01 – Project Foundation & System Design` (`COMPLETED`)
  - `BATCH 02 – Backend Foundation & Recipe Core` (`COMPLETED` — `WP01`–`WP08`, commit `5cfe782`)
  - `BATCH 03 – Web Frontend Core Platform` (`COMPLETED` — `WP03-A`–`WP03-H`, commit `35aa96c`)
  - `BATCH 04 – Admin Dashboard & Excel Import` (`COMPLETED` — `WP04-A`–`WP04-G`, `426/426` Backend tests across `106` XMLs, `254/254` Frontend Vitest tests across `53` files, Flyway `V1`–`V11`; sẵn sàng cho `1` consolidated Git commit/push sau nghiệm thu `WP04-G`)
- **Batch tiếp theo:** `BATCH 05 – Web Advanced Features` (`NOT_STARTED` — chờ sau consolidated commit Batch 04)
- **Batch 05 – 09:** `NOT_STARTED`
- Xem bảng theo dõi chi tiết tại [IMPLEMENTATION_STATUS.md](docs/IMPLEMENTATION_STATUS.md).

---

## 2. Cấu trúc Monorepo

```text
cookly/
├── docs/           # Tài liệu kiến trúc, lộ trình, DB, API, UI/UX, Import & ADRs
├── backend/        # Spring Boot 4.2.1 Modular Monolith REST API (Java 21 LTS, Maven)
├── web/            # Next.js 16.5.3 App Router + TypeScript + Tailwind CSS 4.3.3
├── mobile/         # Giữ chỗ cho React Native + Expo (triển khai từ Batch 07)
├── database/       # Tài liệu & script phụ trợ DB (Flyway SQL migrations tạo ở Batch 02)
├── compose.yaml    # Docker Compose chạy PostgreSQL 18 (postgres:18-alpine)
├── .env.example    # Mẫu biến môi trường dùng chung cho Docker, Backend & Web
├── .gitignore      # Quy tắc ignore cho toàn bộ Monorepo
└── README.md       # Tài liệu điểm vào chính của dự án
```

---

## 3. Technology Stack & Phiên bản đã chốt

| Thành phần | Công nghệ & Phiên bản đã lựa chọn (Batch 01 Step 2) |
| :--- | :--- |
| **Web Frontend** | Node.js `v24.14.0` (LTS), npm `11.21.0`, Next.js `16.5.3` (App Router, Turbopack), React `19.3.1`, TypeScript `^5`, Tailwind CSS `4.3.3`, TanStack Query `^5.108.9`, Axios `^1.22.0`, React Hook Form `^7.94.0`, Zod `^4.6.7`, Lucide React `^1.96.0`, Vitest `^4.1.12` |
| **Mobile App** | React Native, Expo, TypeScript, Expo Router, Zustand, TanStack Query, Axios, React Hook Form, Zod, Expo Notifications, Expo SecureStore *(chỉ scaffold ở Batch 07)* |
| **Backend** | Java `21.0.11 LTS`, Spring Boot `4.2.1`, Spring Security, Spring Data JPA, Hibernate, Bean Validation, Flyway (`spring-boot-starter-flyway`), Spring Boot Actuator, Apache POI `poi-ooxml 6.0.1`, Cloudinary HTTP5 `2.8.0`, TwelveMonkeys `imageio-webp 3.15.3`, Maven `3.9.11`, Springdoc OpenAPI `3.3.0` |
| **Database & Hạ tầng** | PostgreSQL `18-alpine` (Docker Compose), Cloudinary *(tích hợp ở Batch 02)*, Git `2.53.0`, GitHub, Postman, JUnit, Mockito |

---

## 4. Hướng dẫn chạy môi trường Development

### Bước 1: Chuẩn bị biến môi trường
1. Tại thư mục gốc `cookly/`, sao chép `.env.example` thành `.env`, điền mật khẩu local và sinh hai khóa tách biệt `JWT_SECRET` và `CSRF_SECRET` dạng Base64 tối thiểu 32 bytes (256-bit):
   ```powershell
   Copy-Item .env.example .env
   # Ví dụ sinh 2 khóa local 256-bit độc lập (JWT_SECRET & CSRF_SECRET) bằng PowerShell:
   [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
   [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(32))
   ```
2. Tại thư mục `web/`, sao chép `web/.env.example` thành `web/.env.local`:
   ```powershell
   Copy-Item web\.env.example web\.env.local
   ```
   *(Lưu ý: Không commit `.env` hoặc `web/.env.local` lên Git).*

### Bước 2: Khởi chạy PostgreSQL bằng Docker Compose
Đảm bảo **Docker Desktop** đang chạy, sau đó khởi động container PostgreSQL 18 (cổng host mặc định `5433`, có thể đổi qua `POSTGRES_PORT` trong `.env`):
```powershell
docker compose up -d
docker compose ps
```

### Bước 3: Khởi chạy Backend (Spring Boot)
```powershell
cd backend
mvn spring-boot:run
```
Kiểm tra các endpoint nền tảng:
- REST Health Check (kèm kiểm tra kết nối PostgreSQL): `http://localhost:8080/api/v1/health`
- Web CSRF Bootstrap (Signed Double-Submit Cookie): `http://localhost:8080/api/v1/auth/csrf`
- Spring Boot Actuator Health: `http://localhost:8080/actuator/health`
- OpenAPI JSON / Swagger UI: `http://localhost:8080/v3/api-docs` và `http://localhost:8080/swagger-ui.html` *(hỗ trợ `bearerAuth` Bearer JWT cho các endpoint cần Access Token; không thay thế Web `HttpOnly` Cookie + CSRF + Origin)*

Chạy unit & PostgreSQL integration tests Backend (sử dụng database thử nghiệm tách biệt `cookly_test` cấu hình qua `TEST_DB_NAME`):
```powershell
docker compose exec -T postgres psql -U cookly -d cookly_db -c "CREATE DATABASE cookly_test;"
cd backend
mvn test
```

### Bước 4: Khởi chạy Web Frontend (Next.js)
```powershell
cd web
npm install
npm run dev
```
Truy cập `http://localhost:3000` để xem trang khởi đầu Cookly và kiểm tra trạng thái kết nối tới Backend.

Kiểm tra lint và production build Web:
```powershell
cd web
npm run lint
npm run build
```

---

## 5. Hệ thống tài liệu nền tảng (`docs/`)

| Tài liệu | Mục đích chính |
| :--- | :--- |
| [PROJECT_OVERVIEW.md](docs/PROJECT_OVERVIEW.md) | Tổng quan sản phẩm, đối tượng người dùng, 3 vai trò, 23 nhóm tính năng và tech stack |
| [MASTER_ROADMAP.md](docs/MASTER_ROADMAP.md) | Lộ trình chi tiết 9 Batch, các Phase, deliverables và tiêu chí nghiệm thu |
| [IMPLEMENTATION_STATUS.md](docs/IMPLEMENTATION_STATUS.md) | Bảng theo dõi trạng thái triển khai chính thức của toàn dự án |
| [ARCHITECTURE.md](docs/ARCHITECTURE.md) | Kiến trúc Monorepo, Backend Modular Monolith và các luồng giao tiếp hệ thống |
| [DATABASE_SCHEMA.md](docs/DATABASE_SCHEMA.md) | Đề xuất thiết kế PostgreSQL Schema, bảng, khóa ngoại và quan hệ nghiệp vụ |
| [API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md) | Nguyên tắc thiết kế REST API và danh mục các API module đề xuất |
| [CODING_CONVENTIONS.md](docs/CODING_CONVENTIONS.md) | Quy chuẩn lập trình cho Next.js, React Native/Expo, Spring Boot và Git |
| [DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md) | Nhận diện thương hiệu COOKLY, bảng màu, typography, spacing và định hướng UI/UX Web & Mobile |
| [IMPORT_TEMPLATE_GUIDE.md](docs/IMPORT_TEMPLATE_GUIDE.md) | Đặc tả hệ thống Import công thức hàng loạt bằng gói ZIP + Excel 4 sheet & quy trình duyệt |
| [ARCHITECTURE_DECISIONS.md](docs/ARCHITECTURE_DECISIONS.md) | Các quyết định kiến trúc (ADRs) đã thống nhất và lý do lựa chọn |
| [Postman Backend API Collection](docs/postman/README.md) | Bộ Postman Collection **15 thư mục (`94` requests)** (Auth, Catalog, Recipes + `If-Match`/`version`, Media, Admin Governance & User Concurrency, Bulk ZIP/Excel Import) & Environment phi-secret |
