-- WP05-5.2A: Unified ingredient_terms registry (CANONICAL + ALIAS) & Smart Search SQL pushdown indexes
-- Preserves V1-V16 untouched.

CREATE TABLE ingredient_terms (
    id              UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    ingredient_id   UUID         NOT NULL,
    term_type       VARCHAR(20)  NOT NULL,
    display_term    VARCHAR(120) NOT NULL,
    normalized_term VARCHAR(120) NOT NULL,
    deleted_at      TIMESTAMPTZ,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_ingredient_terms_ingredient
        FOREIGN KEY (ingredient_id) REFERENCES ingredients(id) ON DELETE CASCADE,
    CONSTRAINT ck_ingredient_terms_type
        CHECK (term_type IN ('CANONICAL', 'ALIAS')),
    CONSTRAINT ck_ingredient_terms_display_not_blank
        CHECK (LENGTH(TRIM(display_term)) > 0),
    CONSTRAINT ck_ingredient_terms_norm_not_blank
        CHECK (LENGTH(TRIM(normalized_term)) > 0)
);

-- Single global B-Tree uniqueness guard preventing any two non-deleted ingredients
-- from sharing an active canonical or alias normalized term.
CREATE UNIQUE INDEX uq_ingredient_terms_norm_active
    ON ingredient_terms (LOWER(normalized_term))
    WHERE deleted_at IS NULL;

-- Guarantees each active/non-deleted ingredient maintains at most one active CANONICAL term row.
CREATE UNIQUE INDEX uq_ingredient_terms_one_canonical
    ON ingredient_terms (ingredient_id)
    WHERE term_type = 'CANONICAL' AND deleted_at IS NULL;

CREATE INDEX idx_ingredient_terms_ingredient
    ON ingredient_terms (ingredient_id)
    WHERE deleted_at IS NULL;

-- Wired directly to GET /api/v1/ingredients & GET /api/v1/admin/ingredients trigram autocomplete
-- so users typing an alias (e.g. "Thơm") can locate the canonical ingredient ("Dứa").
-- Smart Search (POST /api/v1/recipes/search/smart-ingredients) uses B-Tree exact lookup only.
CREATE INDEX idx_ingredient_terms_norm_trgm
    ON ingredient_terms USING GIN (LOWER(normalized_term) gin_trgm_ops)
    WHERE deleted_at IS NULL;

-- Backfill CANONICAL terms for all existing non-deleted master ingredients.
INSERT INTO ingredient_terms (ingredient_id, term_type, display_term, normalized_term)
SELECT i.id, 'CANONICAL', i.name, LOWER(i.normalized_name)
FROM ingredients i
WHERE i.deleted_at IS NULL
  AND LENGTH(TRIM(i.name)) > 0
  AND LENGTH(TRIM(i.normalized_name)) > 0
ON CONFLICT DO NOTHING;

-- Immutable Vietnamese + ASCII search key helper aligned with NormalizationUtils.normalizeSearchText
-- for B-Tree indexed fallback matching on unlinked recipe_ingredients.ingredient_name lines.
CREATE OR REPLACE FUNCTION cookly_normalize_search_text(raw_text TEXT)
RETURNS TEXT
LANGUAGE SQL
IMMUTABLE
STRICT
AS $$
    SELECT NULLIF(
        BTRIM(
            REGEXP_REPLACE(
                LOWER(
                    TRANSLATE(
                        NORMALIZE(raw_text, NFC),
                        'áàảãạăắằẳẵặâấầẩẫậđéèẻẽẹêếềểễệíìỉĩịóòỏõọôốồổỗộơớờởỡợúùủũụưứừửữựýỳỷỹỵäöüñçÁÀẢÃẠĂẮẰẲẴẶÂẤẦẨẪẬĐÉÈẺẼẸÊẾỀỂỄỆÍÌỈĨỊÓÒỎÕỌÔỐỒỔỖỘƠỚỜỞỠỢÚÙỦŨỤƯỨỪỬỮỰÝỲỶỸỴÄÖÜÑÇ',
                        'aaaaaaaaaaaaaaaaadeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyaouncaaaaaaaaaaaaaaaaadeeeeeeeeeeeiiiiiooooooooooooooooouuuuuuuuuuuyyyyyaounc'
                    )
                ),
                '[^a-z0-9]+',
                ' ',
                'g'
            )
        ),
        ''
    );
$$;

-- Composite index for PostgreSQL required-ingredient SQL aggregation & scoring.
CREATE INDEX idx_recipe_ingredients_recipe_req
    ON recipe_ingredients (recipe_id, is_optional, ingredient_id);

-- Functional B-Tree index for normalized fallback text matching on required ingredient lines.
CREATE INDEX idx_recipe_ingredients_req_norm_name
    ON recipe_ingredients (cookly_normalize_search_text(ingredient_name), recipe_id)
    WHERE is_optional = FALSE;
