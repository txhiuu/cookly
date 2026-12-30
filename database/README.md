# Cookly Database & Local Infrastructure (`database/`)

> **Trạng thái:** `COMPLETED` cho **Docker PostgreSQL 18 (`18.7`)** và **Flyway SQL Migrations `V1`–`V11`** (đã áp dụng & xác thực trên `cookly_test` với `ddl-auto=validate`; `cookly_db` giữ nguyên trạng thái cục bộ).

---

## 1. Cấu hình Docker Compose

Docker Compose cho PostgreSQL được đặt tại thư mục gốc của Monorepo: [../compose.yaml](../compose.yaml).

- **Image:** `postgres:18-alpine` (PostgreSQL `18.7`)
- **Volume:** `cookly_postgres_data:/var/lib/postgresql` (tuân thủ cấu trúc đường dẫn PostgreSQL 18)
- **Port:** Tùy biến qua `POSTGRES_PORT` trong `.env` (mặc định `5433:5432` để tránh xung đột nếu máy đã cài PostgreSQL cục bộ ở cổng `5432`)
- **Healthcheck:** `pg_isready -U ${POSTGRES_USER} -d ${POSTGRES_DB}`
- **Restart policy:** `unless-stopped`

---

## 2. Flyway SQL Migrations (`backend/src/main/resources/db/migration/`)

Flyway là nguồn quản lý schema chính (`spring.flyway.enabled=true`, `spring.jpa.hibernate.ddl-auto=validate`):

- `V1__init_user_and_auth_schema.sql`: `roles`, `users`, `user_roles`, `user_auth_identities`, `refresh_tokens`, `auth_verification_tokens` (+ seed roles `USER`, `ADMIN`).
- `V2__init_category_ingredient_tag_schema.sql`: `pg_trgm` extension, `categories`, `ingredients`, `tags`.
- `V3__init_recipe_core_schema.sql`: `recipes`, `recipe_tags`, `recipe_ingredients`, `cooking_steps`, `recipe_images`, `recipe_nutrition`.
- `V4__add_user_auth_version.sql`: bổ sung `users.auth_version` (tăng đơn điệu để vô hiệu hóa Access Token tức thời).
- `V5__init_rate_limit_schema.sql`: `rate_limit_buckets` (`NUMERIC(18,6)` Token Bucket + cooldown/cleanup indexes).
- `V6__init_media_assets_schema.sql`: `media_assets` (lease/staged/attached/outbox Cloudinary lifecycle).
- `V7__admin_moderation_and_recipe_archive.sql`: thêm `ARCHIVED`, `recipes.archived_at`, `recipes.version` và bảng `moderation_logs`.
- `V8__moderation_log_immutability.sql`: đổi `fk_moderation_logs_recipe` sang `ON DELETE RESTRICT` và thêm trigger `trg_moderation_logs_immutable` (`BEFORE UPDATE OR DELETE`).
- `V9__init_recipe_import_schema.sql`: `import_batches` & `import_batch_items` cho Bulk ZIP/Excel 4-sheet Import.
- `V10__remediate_recipe_import_r1.sql`: thêm `confirm_attempt_id` (fencing token), `PREVIEW_FAILED`, tách rạch ròi `(action, status)` và partial unique index `WHERE action <> 'ERROR' AND recipe_code IS NOT NULL`.
- `V11__add_user_admin_version.sql`: bổ sung `users.admin_version` cho Admin User Management optimistic concurrency (`409 USER_VERSION_CONFLICT`).

Toàn bộ thiết kế bảng, khóa ngoại, check constraint và index xem tại [../docs/DATABASE_SCHEMA.md](../docs/DATABASE_SCHEMA.md).
