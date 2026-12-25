-- =============================================================================
-- V2: Categories, Ingredients & Tags Schema
-- Cookly - Batch 02 / WP02
-- =============================================================================

-- Verified compatible with PostgreSQL 18.7 (pg_trgm 1.6)
CREATE EXTENSION IF NOT EXISTS pg_trgm;

CREATE TABLE categories (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(50) NOT NULL,
    name VARCHAR(100) NOT NULL,
    slug VARCHAR(120) NOT NULL,
    description TEXT,
    image_url TEXT,
    image_public_id VARCHAR(255),
    sort_order INTEGER NOT NULL DEFAULT 0,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_categories_code_not_blank CHECK (LENGTH(TRIM(code)) > 0),
    CONSTRAINT ck_categories_name_not_blank CHECK (LENGTH(TRIM(name)) > 0),
    CONSTRAINT ck_categories_slug_not_blank CHECK (LENGTH(TRIM(slug)) > 0),
    CONSTRAINT ck_categories_sort_order_non_neg CHECK (sort_order >= 0)
);

CREATE UNIQUE INDEX uq_categories_code_active
    ON categories (LOWER(code))
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX uq_categories_name_active
    ON categories (LOWER(name))
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX uq_categories_slug_active
    ON categories (LOWER(slug))
    WHERE deleted_at IS NULL;

CREATE INDEX idx_categories_active_sort
    ON categories (is_active, sort_order)
    WHERE deleted_at IS NULL;

CREATE TABLE ingredients (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    code VARCHAR(60) NOT NULL,
    name VARCHAR(120) NOT NULL,
    normalized_name VARCHAR(120) NOT NULL,
    ingredient_group VARCHAR(60) NOT NULL DEFAULT 'OTHER',
    default_unit VARCHAR(30) NOT NULL,
    allowed_units JSONB NOT NULL DEFAULT '[]'::jsonb,
    image_url TEXT,
    image_public_id VARCHAR(255),
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_ingredients_code_not_blank CHECK (LENGTH(TRIM(code)) > 0),
    CONSTRAINT ck_ingredients_name_not_blank CHECK (LENGTH(TRIM(name)) > 0),
    CONSTRAINT ck_ingredients_norm_name_not_blank CHECK (LENGTH(TRIM(normalized_name)) > 0),
    CONSTRAINT ck_ingredients_group_not_blank CHECK (LENGTH(TRIM(ingredient_group)) > 0),
    CONSTRAINT ck_ingredients_default_unit_not_blank CHECK (LENGTH(TRIM(default_unit)) > 0),
    CONSTRAINT ck_ingredients_allowed_units_array CHECK (jsonb_typeof(allowed_units) = 'array')
);

CREATE UNIQUE INDEX uq_ingredients_code_active
    ON ingredients (LOWER(code))
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX uq_ingredients_normalized_name_active
    ON ingredients (LOWER(normalized_name))
    WHERE deleted_at IS NULL;

CREATE INDEX idx_ingredients_group_active
    ON ingredients (ingredient_group, is_active)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_ingredients_normalized_name_trgm
    ON ingredients USING GIN (LOWER(normalized_name) gin_trgm_ops)
    WHERE deleted_at IS NULL;

CREATE TABLE tags (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(60) NOT NULL,
    slug VARCHAR(80) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT ck_tags_name_not_blank CHECK (LENGTH(TRIM(name)) > 0),
    CONSTRAINT ck_tags_slug_not_blank CHECK (LENGTH(TRIM(slug)) > 0)
);

CREATE UNIQUE INDEX uq_tags_name_lower
    ON tags (LOWER(name));

CREATE UNIQUE INDEX uq_tags_slug_lower
    ON tags (LOWER(slug));
