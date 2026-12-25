-- =============================================================================
-- V3: Recipe Core Schema
-- Cookly - Batch 02 / WP02
-- =============================================================================

CREATE TABLE recipes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_code VARCHAR(64) NOT NULL,
    title VARCHAR(200) NOT NULL,
    slug VARCHAR(220) NOT NULL,
    summary VARCHAR(500),
    description TEXT,
    category_id UUID NOT NULL,
    author_id UUID NOT NULL,
    difficulty VARCHAR(20) NOT NULL,
    prep_time_minutes INTEGER NOT NULL,
    cook_time_minutes INTEGER NOT NULL,
    servings INTEGER NOT NULL,
    status VARCHAR(25) NOT NULL DEFAULT 'DRAFT',
    source_type VARCHAR(25) NOT NULL DEFAULT 'MANUAL',
    reviewed_by UUID,
    reviewed_at TIMESTAMPTZ,
    rejection_reason TEXT,
    published_at TIMESTAMPTZ,
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_recipes_recipe_code UNIQUE (recipe_code),
    CONSTRAINT fk_recipes_category FOREIGN KEY (category_id) REFERENCES categories (id) ON DELETE RESTRICT,
    CONSTRAINT fk_recipes_author FOREIGN KEY (author_id) REFERENCES users (id) ON DELETE RESTRICT,
    CONSTRAINT fk_recipes_reviewed_by FOREIGN KEY (reviewed_by) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT ck_recipes_code_not_blank CHECK (LENGTH(TRIM(recipe_code)) > 0),
    CONSTRAINT ck_recipes_title_not_blank CHECK (LENGTH(TRIM(title)) > 0),
    CONSTRAINT ck_recipes_slug_not_blank CHECK (LENGTH(TRIM(slug)) > 0),
    CONSTRAINT ck_recipes_difficulty CHECK (difficulty IN ('EASY', 'MEDIUM', 'HARD')),
    CONSTRAINT ck_recipes_prep_time_non_neg CHECK (prep_time_minutes >= 0),
    CONSTRAINT ck_recipes_cook_time_non_neg CHECK (cook_time_minutes >= 0),
    CONSTRAINT ck_recipes_servings_positive CHECK (servings > 0),
    CONSTRAINT ck_recipes_status CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'PUBLISHED', 'REJECTED')),
    CONSTRAINT ck_recipes_source_type CHECK (source_type IN ('MANUAL', 'IMPORT', 'USER_SUBMISSION'))
);

CREATE UNIQUE INDEX uq_recipes_slug_active
    ON recipes (LOWER(slug))
    WHERE deleted_at IS NULL;

CREATE INDEX idx_recipes_public_catalog
    ON recipes (category_id, published_at DESC)
    WHERE status = 'PUBLISHED' AND deleted_at IS NULL;

CREATE INDEX idx_recipes_status_created
    ON recipes (status, created_at DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_recipes_author_status
    ON recipes (author_id, status)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_recipes_difficulty_cook_time
    ON recipes (difficulty, cook_time_minutes)
    WHERE status = 'PUBLISHED' AND deleted_at IS NULL;

CREATE INDEX idx_recipes_title_trgm
    ON recipes USING GIN (LOWER(title) gin_trgm_ops)
    WHERE deleted_at IS NULL;

CREATE TABLE recipe_tags (
    recipe_id UUID NOT NULL,
    tag_id UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT pk_recipe_tags PRIMARY KEY (recipe_id, tag_id),
    CONSTRAINT fk_recipe_tags_recipe FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT fk_recipe_tags_tag FOREIGN KEY (tag_id) REFERENCES tags (id) ON DELETE CASCADE
);

CREATE INDEX idx_recipe_tags_tag_id
    ON recipe_tags (tag_id);

CREATE TABLE recipe_ingredients (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_id UUID NOT NULL,
    ingredient_id UUID,
    ingredient_name VARCHAR(150) NOT NULL,
    group_name VARCHAR(100),
    quantity NUMERIC(10, 3),
    unit VARCHAR(40),
    preparation_note VARCHAR(200),
    is_optional BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_recipe_ingredients_recipe FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT fk_recipe_ingredients_ingredient FOREIGN KEY (ingredient_id) REFERENCES ingredients (id) ON DELETE RESTRICT,
    CONSTRAINT ck_recipe_ingredients_name_not_blank CHECK (LENGTH(TRIM(ingredient_name)) > 0),
    CONSTRAINT ck_recipe_ingredients_quantity_positive CHECK (quantity IS NULL OR quantity > 0),
    CONSTRAINT ck_recipe_ingredients_sort_order_non_neg CHECK (sort_order >= 0)
);

CREATE INDEX idx_recipe_ingredients_recipe_sort
    ON recipe_ingredients (recipe_id, sort_order);

CREATE INDEX idx_recipe_ingredients_ingredient_recipe
    ON recipe_ingredients (ingredient_id, recipe_id)
    WHERE ingredient_id IS NOT NULL;

CREATE TABLE cooking_steps (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_id UUID NOT NULL,
    step_number INTEGER NOT NULL,
    title VARCHAR(150),
    instruction TEXT NOT NULL,
    duration_seconds INTEGER,
    tip TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_cooking_steps_recipe FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT uq_cooking_steps_recipe_number UNIQUE (recipe_id, step_number),
    CONSTRAINT uq_cooking_steps_id_recipe UNIQUE (id, recipe_id),
    CONSTRAINT ck_cooking_steps_number_positive CHECK (step_number >= 1),
    CONSTRAINT ck_cooking_steps_instruction_not_blank CHECK (LENGTH(TRIM(instruction)) > 0),
    CONSTRAINT ck_cooking_steps_duration_non_neg CHECK (duration_seconds IS NULL OR duration_seconds >= 0)
);

CREATE TABLE recipe_images (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    recipe_id UUID NOT NULL,
    image_type VARCHAR(20) NOT NULL,
    cooking_step_id UUID,
    cloudinary_public_id VARCHAR(255) NOT NULL,
    image_url TEXT NOT NULL,
    alt_text VARCHAR(255),
    is_primary BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_recipe_images_recipe FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT fk_recipe_images_cooking_step FOREIGN KEY (cooking_step_id, recipe_id) REFERENCES cooking_steps (id, recipe_id) ON DELETE CASCADE,
    CONSTRAINT ck_recipe_images_type CHECK (image_type IN ('COVER', 'GALLERY', 'STEP')),
    CONSTRAINT ck_recipe_images_step_link CHECK (
        (image_type = 'STEP' AND cooking_step_id IS NOT NULL)
        OR (image_type IN ('COVER', 'GALLERY') AND cooking_step_id IS NULL)
    ),
    CONSTRAINT ck_recipe_images_public_id_not_blank CHECK (LENGTH(TRIM(cloudinary_public_id)) > 0),
    CONSTRAINT ck_recipe_images_url_not_blank CHECK (LENGTH(TRIM(image_url)) > 0),
    CONSTRAINT ck_recipe_images_sort_order_non_neg CHECK (sort_order >= 0)
);

CREATE UNIQUE INDEX uq_recipe_images_primary_per_recipe
    ON recipe_images (recipe_id)
    WHERE is_primary = TRUE;

CREATE INDEX idx_recipe_images_recipe_sort
    ON recipe_images (recipe_id, sort_order);

CREATE INDEX idx_recipe_images_cooking_step
    ON recipe_images (cooking_step_id)
    WHERE cooking_step_id IS NOT NULL;

CREATE TABLE recipe_nutrition (
    recipe_id UUID PRIMARY KEY,
    calories INTEGER,
    protein_g NUMERIC(8, 2),
    carbs_g NUMERIC(8, 2),
    fat_g NUMERIC(8, 2),
    fiber_g NUMERIC(8, 2),
    sugar_g NUMERIC(8, 2),
    sodium_mg NUMERIC(8, 2),
    serving_unit VARCHAR(50),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_recipe_nutrition_recipe FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE CASCADE,
    CONSTRAINT ck_recipe_nutrition_calories_non_neg CHECK (calories IS NULL OR calories >= 0),
    CONSTRAINT ck_recipe_nutrition_protein_non_neg CHECK (protein_g IS NULL OR protein_g >= 0),
    CONSTRAINT ck_recipe_nutrition_carbs_non_neg CHECK (carbs_g IS NULL OR carbs_g >= 0),
    CONSTRAINT ck_recipe_nutrition_fat_non_neg CHECK (fat_g IS NULL OR fat_g >= 0),
    CONSTRAINT ck_recipe_nutrition_fiber_non_neg CHECK (fiber_g IS NULL OR fiber_g >= 0),
    CONSTRAINT ck_recipe_nutrition_sugar_non_neg CHECK (sugar_g IS NULL OR sugar_g >= 0),
    CONSTRAINT ck_recipe_nutrition_sodium_non_neg CHECK (sodium_mg IS NULL OR sodium_mg >= 0)
);
