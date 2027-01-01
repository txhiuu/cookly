# Cookly Mobile App (`mobile/`)

> **Trạng thái:** `NOT_STARTED` – Thư mục giữ chỗ cho giai đoạn khởi tạo ở **BATCH 07: Mobile App – Core Development** (chỉ bắt đầu sau khi hoàn tất Batch 06).

---

## 1. Vai trò trong hệ sinh thái

`mobile/` là ứng dụng **Personal Cooking Assistant** trên nền tảng Android và iOS, sử dụng chung toàn bộ Backend REST API, tài khoản người dùng và dữ liệu công thức với Website.

Mobile App được thiết kế riêng cho bối cảnh sử dụng trong gian bếp (thao tác một tay, màn hình lớn cho từng bước nấu, đồng hồ đếm ngược tích hợp), đồng nhất thương hiệu COOKLY nhưng **không sao chép nguyên xi bố cục của Website**.

---

## 2. Công nghệ đã chốt

- **Framework & Navigation:** React Native, Expo, TypeScript, Expo Router
- **State & Data Fetching:** Zustand (client/UI/cooking state), TanStack Query (server state), Axios
- **Form & Validation:** React Hook Form, Zod
- **Native Capabilities:** Expo Notifications, Expo SecureStore

---

## 3. Tính năng trọng tâm trên Mobile

- Khám phá & tìm kiếm công thức nhanh (bao gồm Smart Ingredient Search)
- **Cooking Mode** tối ưu đọc từng bước khi đang nấu
- **Cooking Timer** gắn trực tiếp với thời gian của từng bước
- **Meal Planner** & **Shopping List** mang theo khi đi chợ
- Đồng bộ Favorites, Reviews, Comments, Profile và Push Notifications

---

## 4. Tài liệu tham chiếu bắt buộc trước khi triển khai

- [../README.md](../README.md) *(Tổng quan Monorepo, tech stack và hướng dẫn khởi chạy môi trường local)*
- [../backend/README.md](../backend/README.md) *(Tài liệu REST API dùng chung, OpenAPI `/v3/api-docs` / Swagger UI, Rate Limiting và bộ Postman Collection tại `backend/docs/postman/`)*
- **Design System & Quy chuẩn lập trình (COOKLY):** Áp dụng bảng màu *Warm Modern – Editorial Food* và quy chuẩn TypeScript/React đồng nhất với [../web/README.md](../web/README.md); lộ trình Mobile thuộc Batch 07–08 và chỉ khởi tạo sau khi hoàn tất Batch 06.
