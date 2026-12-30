# DATABASE SCHEMA DESIGN – COOKLY

> **Cập nhật:** Batch 04 (`V1`–`V11` — đã triển khai và kiểm chứng đầy đủ trên `cookly_test` với Hibernate `ddl-auto=validate`).  
> **Phạm vi triển khai Flyway hiện tại (Batch 02 + Batch 04):** Đã triển khai 11 migration `V1`–`V11`: `V1` (User & Auth), `V2` (Category, Ingredient & Tag), `V3` (Recipe Core), `V4` (`users.auth_version`), `V5` (`rate_limit_buckets`), `V6` (`media_assets`), **`V7` (Recipe `ARCHIVED`, `archived_at`, `version` và `moderation_logs`)**, **`V8` (`fk_moderation_logs_recipe ON DELETE RESTRICT` + trigger bất biến `trg_moderation_logs_immutable`)**, **`V9` & `V10` (`import_batches`, `import_batch_items`, `confirm_attempt_id`, `PREVIEW_FAILED`, `action`/`status` separation & partial unique index)**, và **`V11` (`users.admin_version` cho Admin User Management concurrency)**.  
> **Phạm vi chưa triển khai:** Các bảng Engagement (`favorites`, `reviews`, `comments`, `community_*`), Planner (`meal_plans`, `shopping_*`), `notifications`, `moderation_reports` (Content Moderation Report của user ở Batch 05), và `user_devices` (Batch 08) sẽ được tạo migration tương ứng ở các Batch tiếp theo.

---

## 1. Quy ước thiết kế dữ liệu

- **Hệ quản trị:** PostgreSQL 18 (`postgres:18-alpine`).
- **Đặt tên:** `snake_case` cho toàn bộ tên bảng, cột, khóa, index và ràng buộc.
- **Tên bảng:** Danh từ số nhiều (`users`, `recipes`, `cooking_steps`...).
- **Khóa chính (Primary Key):** Sử dụng **`UUID`** (`UUID PRIMARY KEY DEFAULT gen_random_uuid()`) trên toàn bộ bảng thực thể (bảng nối N-N dùng khóa kép `UUID`), kết hợp khóa nghiệp vụ công khai duy nhất như `recipe_code` hoặc `slug` ở nơi cần tra cứu/import.
- **Thời gian:** Sử dụng **`TIMESTAMPTZ`** (chuẩn UTC).
- **Audit columns chuẩn:** `created_at` và `updated_at` (`TIMESTAMPTZ NOT NULL DEFAULT NOW()`) có mặt nhất quán trên các bảng thực thể và bảng thành phần công thức.
- **Định lượng:** Các số đo nguyên liệu và giá trị dinh dưỡng sử dụng **`NUMERIC`** (tránh sai số dấu phẩy động).
- **Trạng thái & Enum:** Lưu bằng **`VARCHAR`** kèm **`CHECK` constraint** rõ ràng ở tầng Database để tương thích Flyway/JPA và dễ mở rộng.
- **Soft Delete & Partial Unique Index:** Các thực thể chính (`users`, `categories`, `ingredients`, `recipes`) hỗ trợ `deleted_at TIMESTAMPTZ`. Với những trường cho phép tái sử dụng sau khi xóa mềm (như `categories.slug`, `categories.name`, `categories.code`, `recipes.slug`), **không đặt `UNIQUE` toàn cục** mà dùng **Partial Unique Index** (`WHERE deleted_at IS NULL`).
- **Ràng buộc khóa ngoại & `ON DELETE`:** Mọi FK đều chỉ định rõ hành vi `ON DELETE` (`CASCADE`, `RESTRICT`, hoặc `SET NULL`).
- **Extension tìm kiếm:** Sử dụng `pg_trgm` (`1.6`, đã kiểm chứng tương thích trên PostgreSQL `18.7`) cho các GIN trigram index tìm kiếm tiếng Việt gần đúng trên `recipes.title` và `ingredients.normalized_name`.

---

## 2. Sơ đồ quan hệ tổng thể (ERD)

```mermaid
erDiagram
    users ||--o{ user_roles : "assigned"
    roles ||--o{ user_roles : "grants"
    users ||--o{ user_auth_identities : "links"
    users ||--o{ refresh_tokens : "owns"
    refresh_tokens ||--o| refresh_tokens : "replaces"
    users ||--o{ auth_verification_tokens : "verifies"
    users ||--o{ recipes : "authors"
    users ||--o{ recipes : "reviews"
    users ||--o{ media_assets : "uploads"
    users ||--o{ moderation_logs : "moderates"
    users ||--o{ import_batches : "imports"

    categories ||--o{ recipes : "classifies"
    recipes ||--o| recipe_nutrition : "has"
    recipes ||--o{ recipe_ingredients : "contains"
    ingredients ||--o{ recipe_ingredients : "standardizes"
    recipes ||--o{ cooking_steps : "has"
    recipes ||--o{ recipe_images : "has"
    recipes ||--o{ moderation_logs : "audited_by"
    import_batches ||--o{ import_batch_items : "contains"
    recipes ||--o{ import_batch_items : "targeted_by"
    cooking_steps ||--o{ recipe_images : "illustrated_by"
    recipes ||--o{ recipe_tags : "tagged_with"
    tags ||--o{ recipe_tags : "labels"
```

---

## 3. Chi tiết các bảng triển khai ở Batch 02 – WP02 (`V1` – `V3`)

### 3.1. Nhóm Users & Authentication (`V1__init_user_and_auth_schema.sql`)

#### Bảng `users`
Lưu thông tin tài khoản người dùng dùng chung cho Website và Mobile App.
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `email` | `VARCHAR(255)` | `NOT NULL`, Unique Index không phân biệt hoa thường (`LOWER(email)`) |
| `username` | `VARCHAR(50)` | Nullable, `CHECK (username IS NULL OR LENGTH(TRIM(username)) >= 3)`, Partial Unique Index `LOWER(username) WHERE username IS NOT NULL` |
| `password_hash` | `VARCHAR(255)` | Nullable (BCrypt cho tài khoản LOCAL; cho phép NULL với tài khoản chỉ liên kết OAuth) |
| `full_name` | `VARCHAR(120)` | `NOT NULL` |
| `avatar_url` | `TEXT` | Nullable, URL ảnh Cloudinary |
| `avatar_public_id` | `VARCHAR(255)` | Nullable, Cloudinary `public_id` |
| `bio` | `TEXT` | Nullable |
| `status` | `VARCHAR(20)` | `NOT NULL DEFAULT 'ACTIVE'`, `CHECK (status IN ('ACTIVE', 'LOCKED', 'DISABLED'))` |
| `email_verified` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` |
| `email_verified_at` | `TIMESTAMPTZ` | Nullable |
| `last_login_at` | `TIMESTAMPTZ` | Nullable |
| `auth_version` | `BIGINT` | `NOT NULL DEFAULT 0`, `CHECK (auth_version >= 0)` *(bổ sung ở `V4__add_user_auth_version.sql` — tăng đơn điệu khi reset/change password hoặc khóa/đổi role tài khoản để vô hiệu hóa Access Token cũ tức thời)* |
| `admin_version` | `BIGINT` | `NOT NULL DEFAULT 0`, `CHECK (admin_version >= 0)` *(bổ sung ở `V11__add_user_admin_version.sql` — tăng đơn điệu khi Admin thay đổi `status` hoặc `roles` để chống stale concurrent admin overwrite `409 USER_VERSION_CONFLICT`)* |
| `deleted_at` | `TIMESTAMPTZ` | Nullable (soft delete) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `roles`
Lưu các vai trò hệ thống (`GUEST` là trạng thái chưa đăng nhập, không lưu trong DB).
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `name` | `VARCHAR(30)` | `NOT NULL`, `UNIQUE`, `CHECK (name IN ('USER', 'ADMIN'))` |
| `description` | `VARCHAR(255)` | Nullable |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

*(Seed mặc định trong `V1`: `USER` và `ADMIN`; không seed tài khoản Admin với mật khẩu mặc định).*

#### Bảng `user_roles`
Liên kết nhiều-nhiều giữa `users` và `roles`.
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `user_id` | `UUID` | PK & FK → `users(id) ON DELETE CASCADE` |
| `role_id` | `UUID` | PK & FK → `roles(id) ON DELETE RESTRICT` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `user_auth_identities`
Hỗ trợ một tài khoản người dùng liên kết nhiều phương thức xác thực (`LOCAL`, `GOOGLE`, ...).
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `user_id` | `UUID` | FK → `users(id) ON DELETE CASCADE`, `NOT NULL` |
| `provider` | `VARCHAR(30)` | `NOT NULL`, `CHECK (provider IN ('LOCAL', 'GOOGLE'))` |
| `provider_user_id` | `VARCHAR(255)` | `NOT NULL` (ví dụ Google `sub` hoặc định danh local) |
| `provider_email` | `VARCHAR(255)` | Nullable |
| `last_used_at` | `TIMESTAMPTZ` | Nullable |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

- Ràng buộc duy nhất: `UNIQUE (provider, provider_user_id)` và `UNIQUE (user_id, provider)`.

#### Bảng `refresh_tokens`
Quản lý vòng đời Refresh Token hỗ trợ Rotation, Reuse Detection theo `token_family_id` và chuỗi thay thế `replaced_by_token_id`.
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `user_id` | `UUID` | FK → `users(id) ON DELETE CASCADE`, `NOT NULL` |
| `token_hash` | `VARCHAR(255)` | `NOT NULL`, `UNIQUE` |
| `token_family_id` | `UUID` | `NOT NULL` (nhóm các token trong cùng chuỗi phiên đăng nhập) |
| `replaced_by_token_id` | `UUID` | Self-reference FK → `refresh_tokens(id) ON DELETE SET NULL`, nullable |
| `device_platform` | `VARCHAR(20)` | `NOT NULL DEFAULT 'WEB'`, `CHECK (device_platform IN ('WEB', 'IOS', 'ANDROID'))` |
| `user_agent` | `VARCHAR(500)` | Nullable |
| `ip_address` | `VARCHAR(45)` | Nullable |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` |
| `revoked_at` | `TIMESTAMPTZ` | Nullable |
| `revoked_reason` | `VARCHAR(100)` | Nullable |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `auth_verification_tokens`
Nền tảng lưu token băm dùng một lần cho xác minh email và quên/đặt lại mật khẩu.
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `user_id` | `UUID` | FK → `users(id) ON DELETE CASCADE`, `NOT NULL` |
| `token_hash` | `VARCHAR(255)` | `NOT NULL`, `UNIQUE` |
| `token_type` | `VARCHAR(30)` | `NOT NULL`, `CHECK (token_type IN ('EMAIL_VERIFICATION', 'PASSWORD_RESET'))` |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` |
| `used_at` | `TIMESTAMPTZ` | Nullable |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `rate_limit_buckets` (`V5__init_rate_limit_schema.sql`)
Lưu trạng thái **Token Bucket** phân tán cho nhiều backend instance; chỉ lưu khóa giả danh băm `HMAC-SHA256`, tuyệt đối không lưu IP, email, mật khẩu hay token nguyên bản.
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `bucket_key` | `VARCHAR(192)` | PK (`<policy_name>:<scope>:<hmac_sha256_hex>`) |
| `policy_name` | `VARCHAR(64)` | `NOT NULL`, `CHECK (LENGTH(TRIM(policy_name)) > 0)` |
| `policy_version` | `INTEGER` | `NOT NULL DEFAULT 1`, `CHECK (policy_version >= 1)` (reset an toàn khi đổi policy) |
| `capacity` | `NUMERIC(18,6)` | `NOT NULL`, `CHECK (capacity > 0)` |
| `refill_rate_per_second` | `NUMERIC(18,6)` | `NOT NULL`, `CHECK (refill_rate_per_second > 0)` |
| `tokens` | `NUMERIC(18,6)` | `NOT NULL`, `CHECK (tokens >= 0 AND tokens <= capacity)` |
| `last_refilled_at` | `TIMESTAMPTZ` | `NOT NULL` |
| `blocked_until` | `TIMESTAMPTZ` | Nullable (hạn cooldown hữu hạn nếu policy có cooldown) |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL`, `CHECK (expires_at >= created_at)` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

- Indexes dọn dẹp đã kích hoạt ở `WP04-E2.4`: `idx_rate_limit_buckets_expires_at (expires_at)` phục vụ bounded batch cleanup (`ctid + ORDER BY expires_at ASC LIMIT :batchSize FOR UPDATE SKIP LOCKED`) dưới PostgreSQL `pg_try_advisory_xact_lock`, cùng `idx_rate_limit_buckets_policy_expires (policy_name, expires_at)`; bảng cũng lưu trạng thái cửa sổ triệt tiêu cảnh báo phân tán (`ALERT_*`).

---

### 3.2. Nhóm Categories, Ingredients & Tags (`V2__init_category_ingredient_tag_schema.sql`)

*(Kích hoạt `CREATE EXTENSION IF NOT EXISTS pg_trgm;` để phục vụ tìm kiếm tiếng Việt gần đúng).*

#### Bảng `categories`
Danh mục món ăn phẳng (không phân cấp `parent_id`, đã ánh xạ & kiểm chứng `ddl-auto=validate` tại `WP05-A`), hỗ trợ xóa mềm và Partial Unique Index (`ADR-028`).
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `code` | `VARCHAR(50)` | `NOT NULL`, Partial Unique Index `LOWER(code) WHERE deleted_at IS NULL` |
| `name` | `VARCHAR(100)` | `NOT NULL`, Partial Unique Index `LOWER(name) WHERE deleted_at IS NULL` |
| `slug` | `VARCHAR(120)` | `NOT NULL`, Partial Unique Index `LOWER(slug) WHERE deleted_at IS NULL` |
| `description` | `TEXT` | Nullable |
| `image_url` | `TEXT` | Nullable |
| `image_public_id` | `VARCHAR(255)` | Nullable |
| `sort_order` | `INTEGER` | `NOT NULL DEFAULT 0`, `CHECK (sort_order >= 0)` |
| `is_active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` |
| `deleted_at` | `TIMESTAMPTZ` | Nullable (soft delete) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `ingredients`
Từ điển nguyên liệu chuẩn hóa và đơn vị đo hợp lệ (tách biệt hoàn toàn `recipe_ingredients`, không sử dụng cột `slug` riêng mà dùng `code` + `normalized_name` hỗ trợ `pg_trgm` và `allowed_units` JSONB array luôn chứa `default_unit` tại `WP05-A` / `ADR-028`).
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `code` | `VARCHAR(60)` | `NOT NULL`, Partial Unique Index `LOWER(code) WHERE deleted_at IS NULL` |
| `name` | `VARCHAR(120)` | `NOT NULL` |
| `normalized_name` | `VARCHAR(120)` | `NOT NULL`, Partial Unique Index `LOWER(normalized_name) WHERE deleted_at IS NULL` |
| `ingredient_group` | `VARCHAR(60)` | `NOT NULL DEFAULT 'OTHER'` (`MEAT_SEAFOOD`, `VEGETABLE`, `SPICE`, `GRAIN`, `DAIRY`, `OTHER`...) |
| `default_unit` | `VARCHAR(30)` | `NOT NULL` |
| `allowed_units` | `JSONB` | `NOT NULL DEFAULT '[]'::jsonb`, `CHECK (jsonb_typeof(allowed_units) = 'array')` |
| `image_url` | `TEXT` | Nullable |
| `image_public_id` | `VARCHAR(255)` | Nullable |
| `is_active` | `BOOLEAN` | `NOT NULL DEFAULT TRUE` |
| `deleted_at` | `TIMESTAMPTZ` | Nullable (soft delete) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `tags` *(Triển khai entity/nghiệp vụ ở `WP06 – Recipe Core`)*
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `name` | `VARCHAR(60)` | `NOT NULL`, Unique Index `LOWER(name)` |
| `slug` | `VARCHAR(80)` | `NOT NULL`, Unique Index `LOWER(slug)` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

---

### 3.3. Nhóm Recipe Core (`V3__init_recipe_core_schema.sql`)

#### Bảng `recipes`
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `recipe_code` | `VARCHAR(64)` | `NOT NULL`, `UNIQUE` — Khóa định danh nghiệp vụ duy nhất |
| `title` | `VARCHAR(200)` | `NOT NULL` |
| `slug` | `VARCHAR(220)` | `NOT NULL`, Partial Unique Index `LOWER(slug) WHERE deleted_at IS NULL` |
| `summary` | `VARCHAR(500)` | Nullable |
| `description` | `TEXT` | Nullable |
| `category_id` | `UUID` | FK → `categories(id) ON DELETE RESTRICT`, `NOT NULL` |
| `author_id` | `UUID` | FK → `users(id) ON DELETE RESTRICT`, `NOT NULL` |
| `difficulty` | `VARCHAR(20)` | `NOT NULL`, `CHECK (difficulty IN ('EASY', 'MEDIUM', 'HARD'))` |
| `prep_time_minutes` | `INTEGER` | `NOT NULL`, `CHECK (prep_time_minutes >= 0)` |
| `cook_time_minutes` | `INTEGER` | `NOT NULL`, `CHECK (cook_time_minutes >= 0)` |
| `servings` | `INTEGER` | `NOT NULL`, `CHECK (servings > 0)` |
| `status` | `VARCHAR(25)` | `NOT NULL DEFAULT 'DRAFT'`, `CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED', 'ARCHIVED'))` *(bổ sung `'ARCHIVED'` ở `V7`)* |
| `source_type` | `VARCHAR(25)` | `NOT NULL DEFAULT 'MANUAL'`, `CHECK (source_type IN ('MANUAL', 'IMPORT', 'USER_SUBMISSION'))` |
| `reviewed_by` | `UUID` | FK → `users(id) ON DELETE SET NULL`, nullable |
| `reviewed_at` | `TIMESTAMPTZ` | Nullable |
| `rejection_reason` | `TEXT` | Nullable |
| `published_at` | `TIMESTAMPTZ` | Nullable |
| `archived_at` | `TIMESTAMPTZ` | Nullable *(bổ sung ở `V7` — ghi thời điểm chuyển `PUBLISHED` → `ARCHIVED`)* |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0`, `CHECK (version >= 0)` *(bổ sung ở `V7` — `@Version` optimistic locking & đầu vào tính strong `ETag`)* |
| `deleted_at` | `TIMESTAMPTZ` | Nullable (soft delete) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `recipe_tags`
- `recipe_id UUID` (FK → `recipes(id) ON DELETE CASCADE`), `tag_id UUID` (FK → `tags(id) ON DELETE CASCADE`), PK `(recipe_id, tag_id)`.

#### Bảng `recipe_ingredients`
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `recipe_id` | `UUID` | FK → `recipes(id) ON DELETE CASCADE`, `NOT NULL` |
| `ingredient_id` | `UUID` | FK → `ingredients(id) ON DELETE RESTRICT`, nullable |
| `ingredient_name` | `VARCHAR(150)` | `NOT NULL` |
| `group_name` | `VARCHAR(100)` | Nullable |
| `quantity` | `NUMERIC(10,3)` | Nullable, `CHECK (quantity IS NULL OR quantity > 0)` |
| `unit` | `VARCHAR(40)` | Nullable |
| `preparation_note` | `VARCHAR(200)` | Nullable |
| `is_optional` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` |
| `sort_order` | `INTEGER` | `NOT NULL`, `CHECK (sort_order >= 0)` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `cooking_steps`
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `recipe_id` | `UUID` | FK → `recipes(id) ON DELETE CASCADE`, `NOT NULL` |
| `step_number` | `INTEGER` | `NOT NULL`, `CHECK (step_number >= 1)`, `UNIQUE (recipe_id, step_number)` |
| `title` | `VARCHAR(150)` | Nullable |
| `instruction` | `TEXT` | `NOT NULL` |
| `duration_seconds` | `INTEGER` | Nullable, `CHECK (duration_seconds IS NULL OR duration_seconds >= 0)` |
| `tip` | `TEXT` | Nullable |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

- Ràng buộc bổ sung: `UNIQUE (id, recipe_id)` để bảng `recipe_images` tham chiếu chính xác bước nấu thuộc cùng công thức.

#### Bảng `recipe_images`
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `recipe_id` | `UUID` | FK → `recipes(id) ON DELETE CASCADE`, `NOT NULL` |
| `image_type` | `VARCHAR(20)` | `NOT NULL`, `CHECK (image_type IN ('COVER', 'GALLERY', 'STEP'))` |
| `cooking_step_id` | `UUID` | Nullable; composite FK `(cooking_step_id, recipe_id)` → `cooking_steps(id, recipe_id) ON DELETE CASCADE` |
| `cloudinary_public_id` | `VARCHAR(255)` | `NOT NULL` |
| `image_url` | `TEXT` | `NOT NULL` |
| `alt_text` | `VARCHAR(255)` | Nullable |
| `is_primary` | `BOOLEAN` | `NOT NULL DEFAULT FALSE` |
| `sort_order` | `INTEGER` | `NOT NULL DEFAULT 0`, `CHECK (sort_order >= 0)` |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

- Ràng buộc tính nhất quán loại ảnh & bước nấu:
  `CHECK ((image_type = 'STEP' AND cooking_step_id IS NOT NULL) OR (image_type IN ('COVER', 'GALLERY') AND cooking_step_id IS NULL))`
- Partial Unique Index: `uq_recipe_images_primary_per_recipe` trên `(recipe_id) WHERE is_primary = TRUE`.

#### Bảng `recipe_nutrition`
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `recipe_id` | `UUID` | PK & FK → `recipes(id) ON DELETE CASCADE` |
| `calories` | `INTEGER` | Nullable, `CHECK (calories IS NULL OR calories >= 0)` |
| `protein_g` | `NUMERIC(8,2)` | Nullable, `CHECK (protein_g IS NULL OR protein_g >= 0)` |
| `carbs_g` | `NUMERIC(8,2)` | Nullable, `CHECK (carbs_g IS NULL OR carbs_g >= 0)` |
| `fat_g` | `NUMERIC(8,2)` | Nullable, `CHECK (fat_g IS NULL OR fat_g >= 0)` |
| `fiber_g` | `NUMERIC(8,2)` | Nullable, `CHECK (fiber_g IS NULL OR fiber_g >= 0)` |
| `sugar_g` | `NUMERIC(8,2)` | Nullable, `CHECK (sugar_g IS NULL OR sugar_g >= 0)` |
| `sodium_mg` | `NUMERIC(8,2)` | Nullable, `CHECK (sodium_mg IS NULL OR sodium_mg >= 0)` |
| `serving_unit` | `VARCHAR(50)` | Nullable (ví dụ: `1 phần`) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

---

### 3.4. Nhóm Media Assets & Cloudinary Lifecycle (`V6__init_media_assets_schema.sql`)

*(Triển khai cấu trúc ở `WP07-B` và vận hành đầy đủ ở `WP07-C`–`WP07-D`: quản lý vòng đời tài nguyên ảnh server-side trên PostgreSQL theo mô hình lease/staged/attached/outbox, kết hợp khóa dòng `FOR UPDATE SKIP LOCKED`, 3 advisory lock offsets `UPLOAD_PENDING`/`STAGED`/`DELETE_PENDING` và JSON `MediaMismatchRecoveryDetails` [`schemaVersion=1`, `<= 4096` ký tự] trong `last_error` mà không tạo phụ thuộc vòng `user` ↔ `media` hay cần migration `V7`, xem `ADR-031`).*

#### Bảng `media_assets`
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `public_id` | `VARCHAR(255)` | `NOT NULL`, `UNIQUE (uq_media_assets_public_id)`, `CHECK (LENGTH(TRIM(public_id)) > 0)` |
| `secure_url` | `TEXT` | Nullable khi `UPLOAD_PENDING`; `CHECK (secure_url IS NULL OR (LENGTH(TRIM(secure_url)) > 0 AND LOWER(secure_url) LIKE 'https://%'))` |
| `asset_scope` | `VARCHAR(30)` | `NOT NULL`, `CHECK (asset_scope IN ('RECIPE_IMAGE', 'CATEGORY_IMAGE', 'INGREDIENT_IMAGE'))` |
| `resource_type` | `VARCHAR(20)` | `NOT NULL DEFAULT 'image'`, `CHECK (resource_type IN ('image'))` |
| `format` | `VARCHAR(20)` | Nullable khi `UPLOAD_PENDING`; `CHECK (format IS NULL OR LENGTH(TRIM(format)) > 0)` |
| `width` | `INTEGER` | Nullable; `CHECK (width IS NULL OR width > 0)` |
| `height` | `INTEGER` | Nullable; `CHECK (height IS NULL OR height > 0)` |
| `bytes` | `BIGINT` | Nullable; `CHECK (bytes IS NULL OR bytes > 0)` |
| `uploaded_by` | `UUID` | `NOT NULL`, FK → `users(id) ON DELETE RESTRICT (fk_media_assets_uploaded_by)` |
| `status` | `VARCHAR(25)` | `NOT NULL`, `CHECK (status IN ('UPLOAD_PENDING', 'STAGED', 'ATTACHED', 'DELETE_PENDING', 'DELETED', 'DELETE_FAILED'))` |
| `upload_lease_expires_at` | `TIMESTAMPTZ` | Nullable; bắt buộc `NOT NULL` khi `status = 'UPLOAD_PENDING'` (`ck_media_assets_upload_pending_lease`) |
| `staged_expires_at` | `TIMESTAMPTZ` | Nullable; bắt buộc `NOT NULL` khi `status = 'STAGED'` (`ck_media_assets_staged_expiry`) |
| `attached_at` | `TIMESTAMPTZ` | Nullable |
| `delete_attempts` | `INTEGER` | `NOT NULL DEFAULT 0`, `CHECK (delete_attempts >= 0)` |
| `next_delete_attempt_at` | `TIMESTAMPTZ` | Nullable |
| `last_error` | `TEXT` | Nullable |
| `deleted_at` | `TIMESTAMPTZ` | Nullable |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |
| `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

- Ràng buộc tính đầy đủ metadata: `ck_media_assets_staged_attached_metadata` yêu cầu `secure_url`, `format`, `width`, `height`, `bytes` phải khác `NULL` khi `status IN ('STAGED', 'ATTACHED')`.

---

### 3.5. Nhóm Admin Governance & Bulk Recipe Import (`V7` – `V11`)

#### Bảng `moderation_logs` (`V7__admin_moderation_and_recipe_archive.sql` & `V8__moderation_log_immutability.sql`)
Bảng nhật ký kiểm duyệt & vòng đời công thức theo cơ chế **append-only bất biến ở tầng cơ sở dữ liệu**:
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `recipe_id` | `UUID` | `NOT NULL`, FK → `recipes(id) ON DELETE RESTRICT` *(gia cố tại `V8` thay cho `ON DELETE CASCADE` để ngăn mất lịch sử kiểm duyệt)* |
| `actor_id` | `UUID` | `NOT NULL`, FK → `users(id) ON DELETE RESTRICT` |
| `action` | `VARCHAR(30)` | `NOT NULL`, `CHECK (action IN ('CREATE', 'SUBMIT_REVIEW', 'EDIT', 'PUBLISH', 'REJECT', 'ARCHIVE', 'UNARCHIVE', 'RESTORE', 'SOFT_DELETE', 'IMPORT_CREATE', 'IMPORT_UPDATE'))` |
| `from_status` | `VARCHAR(25)` | Nullable, `CHECK` trạng thái hợp lệ (`DRAFT`, `PENDING_REVIEW`, `PUBLISHED`, `REJECTED`, `ARCHIVED`) |
| `to_status` | `VARCHAR(25)` | `NOT NULL`, `CHECK` trạng thái hợp lệ (`DRAFT`, `PENDING_REVIEW`, `PUBLISHED`, `REJECTED`, `ARCHIVED`) |
| `reason` | `TEXT` | Nullable (bắt buộc khi `REJECT`; tùy chọn giải trình ở các action khác) |
| `created_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

- **Bảo vệ bất biến ở PostgreSQL (`V8`):** Trigger `trg_moderation_logs_immutable` (`BEFORE UPDATE OR DELETE FOR EACH ROW`) gọi `prevent_moderation_log_mutation()` ném `SQLSTATE '55000'`, đảm bảo không tiến trình nào được sửa/xóa bản ghi lịch sử kiểm duyệt.

#### Bảng `import_batches` (`V9__init_recipe_import_schema.sql` & `V10__remediate_recipe_import_r1.sql`)
Quản lý phiên Preview & Confirm gói ZIP + Excel 4 sheet (`cookly_recipes_import.zip`):
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `uploaded_by` | `UUID` | `NOT NULL`, FK → `users(id) ON DELETE RESTRICT` |
| `confirmed_by` | `UUID` | Nullable, FK → `users(id) ON DELETE RESTRICT` |
| `original_filename` | `VARCHAR(255)` | `NOT NULL`, non-blank |
| `archive_sha256` | `VARCHAR(64)` | `NOT NULL`, regex `^[0-9a-f]{64}$` |
| `archive_size_bytes` | `BIGINT` | `NOT NULL`, `> 0` |
| `staging_archive_key` | `VARCHAR(255)` | Nullable (bắt buộc `NOT NULL` khi `status = 'PREVIEWED'`; xóa sau khi hoàn tất/hủy/hết hạn) |
| `status` | `VARCHAR(25)` | `NOT NULL`, `CHECK (status IN ('PREVIEWED', 'PREVIEW_FAILED', 'CONFIRMING', 'COMPLETED', 'FAILED', 'CANCELLED', 'EXPIRED'))` *(mở rộng `PREVIEW_FAILED` tại `V10`)* |
| `total_recipes`, `valid_count`, `warning_count`, `error_count` | `INTEGER` | `NOT NULL DEFAULT 0`, `>= 0` |
| `can_confirm` | `BOOLEAN` | `NOT NULL DEFAULT FALSE`, `CHECK ((can_confirm = FALSE) OR (error_count = 0 AND total_recipes > 0))` và `CHECK ((can_confirm = FALSE) OR (status = 'PREVIEWED'))` |
| `confirm_lease_expires_at` | `TIMESTAMPTZ` | Nullable; bắt buộc cùng `confirm_attempt_id` (`UUID` fencing token tại `V10`) khi `status = 'CONFIRMING'` |
| `expires_at` | `TIMESTAMPTZ` | `NOT NULL` (TTL phiên Preview, mặc định 24h) |
| `confirmed_at`, `completed_at`, `cancelled_at` | `TIMESTAMPTZ` | Nullable timestamps các pha Confirm / Cancel |
| `errors_json`, `result_json` | `JSONB` | Nullable (lỗi toàn cục cấp archive/cấu trúc và snapshot kết quả idempotent khi replay Confirm) |
| `failure_reason` | `VARCHAR(500)` | Nullable |
| `version` | `BIGINT` | `NOT NULL DEFAULT 0`, `CHECK (version >= 0)` |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

#### Bảng `import_batch_items` (`V9` & `V10`)
Chi tiết từng dòng công thức trong `Recipes` sheet của một đợt import:
| Cột | Kiểu dữ liệu | Ràng buộc & Mô tả |
| :--- | :--- | :--- |
| `id` | `UUID` | PK, `DEFAULT gen_random_uuid()` |
| `batch_id` | `UUID` | `NOT NULL`, FK → `import_batches(id) ON DELETE CASCADE`, `UNIQUE (batch_id, row_number)` (`row_number >= 2`) |
| `recipe_code` | `VARCHAR(64)` | Nullable, non-blank if non-null; Partial Unique Index `uq_import_batch_items_active_code` trên `(batch_id, recipe_code) WHERE action <> 'ERROR' AND recipe_code IS NOT NULL` (`V10`) |
| `title` | `VARCHAR(200)` | Nullable |
| `action` | `VARCHAR(20)` | `NOT NULL`, `CHECK (action IN ('CREATE', 'UPDATE', 'ERROR'))` (`V10`) |
| `status` | `VARCHAR(20)` | `NOT NULL`, `CHECK (status IN ('VALID', 'INVALID', 'APPLIED', 'FAILED'))` (`V10`), ràng buộc nhất quán `(action, status)` `ck_import_batch_items_action_status_consistency` |
| `target_recipe_id`, `target_recipe_version`, `target_status` | `UUID`, `BIGINT`, `VARCHAR(25)` | Thông tin recipe đích khi `UPDATE` hoặc status đích khi `CREATE` (`DRAFT` / `PENDING_REVIEW`) |
| `normalized_payload_json`, `uploaded_media_json`, `errors_json`, `warnings_json` | `JSONB` | Payload đã chuẩn hóa cho Confirm, danh sách media đã upload để cleanup rollback, và chẩn đoán chi tiết từng cell |
| `created_at`, `updated_at` | `TIMESTAMPTZ` | `NOT NULL DEFAULT NOW()` |

---

## 4. Thiết kế dự kiến cho các Batch tiếp theo (Chưa triển khai migration)

*(Toàn bộ các bảng dưới đây sử dụng khóa `UUID` đồng nhất với `users.id`, `recipes.id`, `ingredients.id` khi triển khai ở Batch 05 và Batch 08)*:

- **Batch 05 (Web Advanced Features & Content Moderation Reports):** `moderation_reports`, `favorites`, `reviews`, `comments`, `community_posts`, `community_post_likes`, `community_post_comments`, `meal_plans`, `shopping_lists`, `shopping_list_items`, `notifications` (cũng có thể bổ sung các cột thống kê `average_rating`, `review_count`, `favorite_count` trên `recipes` qua migration riêng).
- **Batch 08 (Mobile Push Notifications):** `user_devices` (lưu `expo_push_token`).

---

## 5. Chiến lược Index & Tìm kiếm (đã triển khai trong `V1` – `V11`)

1. **Auth & Users (`V1`, `V4`, `V11`):**
   - Case-insensitive unique index trên `users(LOWER(email))`.
   - Case-insensitive partial unique index trên `users(LOWER(username)) WHERE username IS NOT NULL`.
   - Indexes trên `refresh_tokens(user_id)`, `refresh_tokens(token_family_id)`, `refresh_tokens(expires_at)` và `auth_verification_tokens(user_id, token_type)`.
2. **Categories & Ingredients (`V2`):**
   - Partial unique indexes (`WHERE deleted_at IS NULL`) cho `categories(LOWER(slug))`, `categories(LOWER(name))`, `categories(LOWER(code))`, `ingredients(LOWER(code))`, `ingredients(LOWER(normalized_name))`.
   - GIN trigram index (`pg_trgm`) trên `ingredients(LOWER(normalized_name) gin_trgm_ops)` hỗ trợ autocomplete và tìm kiếm nguyên liệu gần đúng.
3. **Recipe Core, Moderation Logs & Discovery (`V3`, `V7`, `V8`):**
   - Partial unique index `recipes(LOWER(slug)) WHERE deleted_at IS NULL` + `UNIQUE(recipe_code)`.
   - Partial composite index `recipes(category_id, published_at DESC) WHERE status = 'PUBLISHED' AND deleted_at IS NULL`.
   - Partial indexes quản trị vòng đời: `idx_recipes_deleted_at` (`WHERE deleted_at IS NOT NULL`) và `idx_recipes_archived_at` (`archived_at DESC WHERE status = 'ARCHIVED' AND deleted_at IS NULL`).
   - Indexes cho lọc và quản trị: `recipes(status, created_at DESC)`, `recipes(author_id, status)`, `recipes(difficulty, cook_time_minutes)`.
   - GIN trigram index (`pg_trgm`) trên `recipes(LOWER(title) gin_trgm_ops) WHERE deleted_at IS NULL`.
   - Index kép `recipe_ingredients(ingredient_id, recipe_id)` phục vụ Smart Ingredient Search.
   - Index lịch sử kiểm duyệt: `idx_moderation_logs_recipe_created (recipe_id, created_at DESC, id DESC)`, `idx_moderation_logs_actor_created (actor_id, created_at DESC)`.
4. **Media Assets (`V6`):**
   - Partial indexes dọn dẹp & retry outbox: `idx_media_assets_upload_pending_lease (status, upload_lease_expires_at) WHERE status = 'UPLOAD_PENDING'`, `idx_media_assets_staged_expires (status, staged_expires_at) WHERE status = 'STAGED'`, `idx_media_assets_delete_pending_retry (status, next_delete_attempt_at) WHERE status = 'DELETE_PENDING'`.
   - Index truy vấn theo chủ sở hữu & trạng thái: `idx_media_assets_uploaded_by_status (uploaded_by, status)`.
5. **Bulk Recipe Import (`V9`, `V10`):**
   - `idx_import_batches_status_created (status, created_at DESC, id ASC)`, `idx_import_batches_uploaded_by_created (uploaded_by, created_at DESC, id ASC)`.
   - Partial indexes dọn dẹp & lease recovery: `idx_import_batches_expires_active (expires_at) WHERE staging_archive_key IS NOT NULL`, `idx_import_batches_expires_preview (expires_at) WHERE status IN ('PREVIEWED', 'PREVIEW_FAILED')`, `idx_import_batches_confirming_lease (confirm_lease_expires_at) WHERE status = 'CONFIRMING'`.
   - Partial unique index item hợp lệ: `uq_import_batch_items_active_code (batch_id, recipe_code) WHERE action <> 'ERROR' AND recipe_code IS NOT NULL`.
