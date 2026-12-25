# Cookly Database & Local Infrastructure (`database/`)

> **Trạng thái:** `COMPLETED` cho phạm vi **Batch 01 – Step 2** (Docker PostgreSQL 18) và **Batch 02 – WP02** (Flyway migrations `V1`–`V3` đã áp dụng & kiểm chứng trên `cookly_db`).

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

Toàn bộ thiết kế bảng, khóa ngoại, check constraint và index xem tại [../docs/DATABASE_SCHEMA.md](../docs/DATABASE_SCHEMA.md).
