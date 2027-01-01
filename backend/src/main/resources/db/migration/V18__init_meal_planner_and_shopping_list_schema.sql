-- ============================================================================
-- Cookly Database Schema — V18: ISO Meal Planner & Shopping List
-- Phase / WP: Batch 05 / WP05-5.3A
-- Decisions : OPD-06, OPD-07, ADR-041, ADR-042
-- Note      : Preserves V1-V17 completely untouched.
--             Uses DATE (LocalDate) for plan_date and separates Request
--             Idempotency (shopping_list_idempotency_records) from Explicit
--             Regeneration (STALE_FROM_PLAN + source_recipes_json).
-- ============================================================================

CREATE TABLE meal_plans (
    id         UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID         NOT NULL,
    title      VARCHAR(150) NOT NULL,
    is_default BOOLEAN      NOT NULL DEFAULT FALSE,
    start_date DATE         NULL,
    end_date   DATE         NULL,
    version    BIGINT       NOT NULL DEFAULT 0,
    deleted_at TIMESTAMPTZ  NULL,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_meal_plans_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT ck_meal_plans_title_not_blank
        CHECK (LENGTH(TRIM(title)) > 0),
    CONSTRAINT ck_meal_plans_date_range
        CHECK (start_date IS NULL OR end_date IS NULL OR start_date <= end_date),
    CONSTRAINT ck_meal_plans_version_non_neg
        CHECK (version >= 0)
);

CREATE UNIQUE INDEX uq_meal_plans_user_default
    ON meal_plans (user_id)
    WHERE is_default = TRUE AND deleted_at IS NULL;

CREATE INDEX idx_meal_plans_user_active
    ON meal_plans (user_id, created_at DESC, id ASC)
    WHERE deleted_at IS NULL;

CREATE TABLE meal_plan_entries (
    id                    UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    meal_plan_id          UUID         NOT NULL,
    plan_date             DATE         NOT NULL,
    meal_slot             VARCHAR(20)  NOT NULL,
    recipe_id             UUID         NOT NULL,
    recipe_title_snapshot VARCHAR(200) NOT NULL,
    servings              INTEGER      NOT NULL DEFAULT 1,
    notes                 VARCHAR(500) NULL,
    version               BIGINT       NOT NULL DEFAULT 0,
    created_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at            TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_meal_plan_entries_plan
        FOREIGN KEY (meal_plan_id) REFERENCES meal_plans (id) ON DELETE CASCADE,
    CONSTRAINT fk_meal_plan_entries_recipe
        FOREIGN KEY (recipe_id) REFERENCES recipes (id) ON DELETE RESTRICT,
    CONSTRAINT uq_meal_plan_entries_plan_date_slot
        UNIQUE (meal_plan_id, plan_date, meal_slot),
    CONSTRAINT ck_meal_plan_entries_slot
        CHECK (meal_slot IN ('BREAKFAST', 'LUNCH', 'DINNER')),
    CONSTRAINT ck_meal_plan_entries_title_snapshot_not_blank
        CHECK (LENGTH(TRIM(recipe_title_snapshot)) > 0),
    CONSTRAINT ck_meal_plan_entries_servings
        CHECK (servings BETWEEN 1 AND 50),
    CONSTRAINT ck_meal_plan_entries_notes_not_blank
        CHECK (notes IS NULL OR LENGTH(TRIM(notes)) > 0),
    CONSTRAINT ck_meal_plan_entries_version_non_neg
        CHECK (version >= 0)
);

CREATE INDEX idx_meal_plan_entries_plan_date
    ON meal_plan_entries (meal_plan_id, plan_date ASC, meal_slot ASC);

CREATE INDEX idx_meal_plan_entries_recipe
    ON meal_plan_entries (recipe_id);

CREATE TABLE shopping_lists (
    id             UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id        UUID         NOT NULL,
    meal_plan_id   UUID         NULL,
    name           VARCHAR(150) NOT NULL,
    plan_from_date DATE         NULL,
    plan_to_date   DATE         NULL,
    version        BIGINT       NOT NULL DEFAULT 0,
    deleted_at     TIMESTAMPTZ  NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at     TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_shopping_lists_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_shopping_lists_meal_plan
        FOREIGN KEY (meal_plan_id) REFERENCES meal_plans (id) ON DELETE SET NULL,
    CONSTRAINT ck_shopping_lists_name_not_blank
        CHECK (LENGTH(TRIM(name)) > 0),
    CONSTRAINT ck_shopping_lists_plan_dates
        CHECK (
            (plan_from_date IS NULL AND plan_to_date IS NULL)
            OR (plan_from_date IS NOT NULL AND plan_to_date IS NOT NULL AND plan_from_date <= plan_to_date)
        ),
    CONSTRAINT ck_shopping_lists_version_non_neg
        CHECK (version >= 0)
);

CREATE INDEX idx_shopping_lists_user_active
    ON shopping_lists (user_id, created_at DESC, id DESC)
    WHERE deleted_at IS NULL;

CREATE INDEX idx_shopping_lists_meal_plan
    ON shopping_lists (meal_plan_id)
    WHERE meal_plan_id IS NOT NULL AND deleted_at IS NULL;

CREATE TABLE shopping_list_items (
    id                        UUID          PRIMARY KEY DEFAULT gen_random_uuid(),
    shopping_list_id          UUID          NOT NULL,
    ingredient_id             UUID          NULL,
    ingredient_name           VARCHAR(150)  NOT NULL,
    normalized_ingredient_key VARCHAR(150)  NOT NULL,
    ingredient_group          VARCHAR(60)   NOT NULL DEFAULT 'OTHER',
    quantity                  NUMERIC(12,3) NULL,
    unit                      VARCHAR(40)   NULL,
    canonical_unit_key        VARCHAR(80)   NOT NULL,
    item_source               VARCHAR(20)   NOT NULL,
    source_status             VARCHAR(25)   NOT NULL DEFAULT 'ACTIVE',
    is_checked                BOOLEAN       NOT NULL DEFAULT FALSE,
    source_recipes_json       JSONB         NULL,
    sort_order                INTEGER       NOT NULL DEFAULT 0,
    version                   BIGINT        NOT NULL DEFAULT 0,
    created_at                TIMESTAMPTZ   NOT NULL DEFAULT NOW(),
    updated_at                TIMESTAMPTZ   NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_shopping_list_items_list
        FOREIGN KEY (shopping_list_id) REFERENCES shopping_lists (id) ON DELETE CASCADE,
    CONSTRAINT fk_shopping_list_items_ingredient
        FOREIGN KEY (ingredient_id) REFERENCES ingredients (id) ON DELETE SET NULL,
    CONSTRAINT ck_shopping_list_items_name_not_blank
        CHECK (LENGTH(TRIM(ingredient_name)) > 0),
    CONSTRAINT ck_shopping_list_items_norm_key_not_blank
        CHECK (LENGTH(TRIM(normalized_ingredient_key)) > 0),
    CONSTRAINT ck_shopping_list_items_group_not_blank
        CHECK (LENGTH(TRIM(ingredient_group)) > 0),
    CONSTRAINT ck_shopping_list_items_quantity_positive
        CHECK (quantity IS NULL OR quantity > 0),
    CONSTRAINT ck_shopping_list_items_unit_not_blank
        CHECK (unit IS NULL OR LENGTH(TRIM(unit)) > 0),
    CONSTRAINT ck_shopping_list_items_unit_key_not_blank
        CHECK (LENGTH(TRIM(canonical_unit_key)) > 0),
    CONSTRAINT ck_shopping_list_items_source
        CHECK (item_source IN ('GENERATED', 'MANUAL')),
    CONSTRAINT ck_shopping_list_items_source_status
        CHECK (source_status IN ('ACTIVE', 'STALE_FROM_PLAN')),
    CONSTRAINT ck_shopping_list_items_stale_only_generated
        CHECK (source_status = 'ACTIVE' OR item_source = 'GENERATED'),
    CONSTRAINT ck_shopping_list_items_source_recipes_array
        CHECK (source_recipes_json IS NULL OR jsonb_typeof(source_recipes_json) = 'array'),
    CONSTRAINT ck_shopping_list_items_sort_order_non_neg
        CHECK (sort_order >= 0),
    CONSTRAINT ck_shopping_list_items_version_non_neg
        CHECK (version >= 0)
);

CREATE INDEX idx_shopping_list_items_list_sort
    ON shopping_list_items (shopping_list_id, ingredient_group, sort_order, created_at, id);

CREATE UNIQUE INDEX uq_shopping_list_items_generated_key
    ON shopping_list_items (shopping_list_id, normalized_ingredient_key, canonical_unit_key)
    WHERE item_source = 'GENERATED';

CREATE TABLE shopping_list_idempotency_records (
    id                   UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id              UUID         NOT NULL,
    idempotency_key      VARCHAR(100) NOT NULL,
    request_payload_hash VARCHAR(64)  NOT NULL,
    shopping_list_id     UUID         NOT NULL,
    expires_at           TIMESTAMPTZ  NOT NULL,
    created_at           TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_shopping_list_idempotency_user
        FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    CONSTRAINT fk_shopping_list_idempotency_list
        FOREIGN KEY (shopping_list_id) REFERENCES shopping_lists (id) ON DELETE CASCADE,
    CONSTRAINT uq_shopping_list_idempotency_user_key
        UNIQUE (user_id, idempotency_key),
    CONSTRAINT ck_shopping_list_idempotency_key_not_blank
        CHECK (LENGTH(TRIM(idempotency_key)) > 0),
    CONSTRAINT ck_shopping_list_idempotency_hash_hex
        CHECK (request_payload_hash ~ '^[0-9a-f]{64}$')
);

CREATE INDEX idx_shopping_list_idempotency_expires
    ON shopping_list_idempotency_records (expires_at);
