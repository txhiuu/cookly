import { z } from "zod";
import { containsHtmlMarkup } from "@/features/recipes/recipe-publish-schemas";
import type {
  AdminIngredientResponse,
  AdminIngredientUpsertPayload,
} from "./types";

export const INGREDIENT_LIMITS = {
  codeMax: 60,
  nameMax: 120,
  groupMax: 60,
  unitMax: 30,
  allowedUnitsMax: 30,
  aliasesMax: 30,
  aliasMin: 2,
  aliasMax: 120,
  imageUrlMax: 2048,
  imagePublicIdMax: 255,
  searchKeywordMin: 2,
  searchKeywordMax: 100,
} as const;

export const INGREDIENT_CODE_REGEX = /^[A-Za-z0-9][A-Za-z0-9_-]*$/;
export const INGREDIENT_GROUP_REGEX = /^(|[A-Za-z0-9][A-Za-z0-9_-]*)$/;

const MULTISPACE_REGEX = /[\s\u00A0]+/g;

export function collapseIngredientWhitespace(value: string): string {
  return value.trim().replace(MULTISPACE_REGEX, " ").trim();
}

/**
 * Mirrors Backend `NormalizationUtils.normalizeSearchText` for preview & query bounds checks.
 * Server response `normalizedName` remains authoritative after save.
 */
export function deriveNormalizedNamePreview(name: string): string {
  const replaced = name.replaceAll("đ", "d").replaceAll("Đ", "D");
  const decomposed = replaced.normalize("NFD").replace(/\p{M}+/gu, "");
  return decomposed
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, " ")
    .trim();
}

export type IngredientSearchEvaluation =
  | { status: "empty"; query: "" }
  | { status: "too_short"; query: null; hintMessage: string }
  | { status: "too_long"; query: null; errorMessage: string }
  | { status: "valid"; query: string };

/**
 * Mirrors Backend `IngredientServiceImpl#validateAndPrepareKeyword` (2..100 collapsed chars,
 * and normalized alphanumeric text length >= 2 when present).
 */
export function evaluateIngredientSearchInput(
  rawSearch: string | undefined,
): IngredientSearchEvaluation {
  if (!rawSearch) {
    return { status: "empty", query: "" };
  }
  const collapsed = collapseIngredientWhitespace(rawSearch);
  if (!collapsed) {
    return { status: "empty", query: "" };
  }
  if (collapsed.length > INGREDIENT_LIMITS.searchKeywordMax) {
    return {
      status: "too_long",
      query: null,
      errorMessage: `Từ khóa tìm kiếm tối đa ${INGREDIENT_LIMITS.searchKeywordMax} ký tự.`,
    };
  }
  const normalized = deriveNormalizedNamePreview(collapsed);
  if (
    collapsed.length < INGREDIENT_LIMITS.searchKeywordMin ||
    (normalized.length > 0 &&
      normalized.length < INGREDIENT_LIMITS.searchKeywordMin)
  ) {
    return {
      status: "too_short",
      query: null,
      hintMessage:
        "Nhập từ 2 ký tự trở lên để tìm theo tên (có dấu / không dấu) hoặc mã nguyên liệu.",
    };
  }
  return { status: "valid", query: collapsed };
}

/**
 * Exact Backend condition for PostgreSQL `pg_trgm` relevance ordering:
 * Backend runs `searchByKeywordTrgm` (`normalizeUnsortedPageable`) whenever non-blank `q`
 * is active AND `active !== false` (`all` or `active`).
 * When `active === false`, Backend delegates to `IngredientSpecifications` + normal `sort`.
 */
export function isIngredientPgTrgmMode(
  validQuery: string,
  activeFilter: boolean | null | undefined,
): boolean {
  return (
    evaluateIngredientSearchInput(validQuery).status === "valid" &&
    activeFilter !== false
  );
}

function isValidHttpOrHttpsUrl(rawUrl: string): boolean {
  try {
    const parsed = new URL(rawUrl);
    return (
      (parsed.protocol === "http:" || parsed.protocol === "https:") &&
      Boolean(parsed.hostname)
    );
  } catch {
    return false;
  }
}

export function validateSingleUnitText(rawUnit: string): {
  valid: boolean;
  normalized: string;
  errorMessage?: string;
} {
  const normalized = collapseIngredientWhitespace(rawUnit);
  if (!normalized) {
    return {
      valid: false,
      normalized: "",
      errorMessage: "Đơn vị tính không được để trống.",
    };
  }
  if (normalized.length > INGREDIENT_LIMITS.unitMax) {
    return {
      valid: false,
      normalized,
      errorMessage: `Mỗi đơn vị tối đa ${INGREDIENT_LIMITS.unitMax} ký tự.`,
    };
  }
  if (containsHtmlMarkup(normalized)) {
    return {
      valid: false,
      normalized,
      errorMessage: "Đơn vị tính không được chứa mã HTML hoặc script.",
    };
  }
  return { valid: true, normalized };
}

/**
 * Keeps `defaultUnit` first (matching `IngredientServiceImpl#normalizeAllowedUnits`),
 * deduplicates case-insensitively without dropping unrelated existing units,
 * and caps at `INGREDIENT_LIMITS.allowedUnitsMax`.
 */
export function normalizeAndOrderAllowedUnits(
  rawDefaultUnit: string,
  rawAllowedUnits: readonly string[] = [],
): string[] {
  const deduplicated = new Map<string, string>();
  const cleanDefault = collapseIngredientWhitespace(rawDefaultUnit);
  if (cleanDefault) {
    deduplicated.set(cleanDefault.toLowerCase(), cleanDefault);
  }

  for (const item of rawAllowedUnits) {
    const cleanItem = collapseIngredientWhitespace(item);
    if (!cleanItem) continue;
    const key = cleanItem.toLowerCase();
    if (!deduplicated.has(key)) {
      deduplicated.set(key, cleanItem);
    }
    if (deduplicated.size >= INGREDIENT_LIMITS.allowedUnitsMax) {
      break;
    }
  }

  return Array.from(deduplicated.values());
}

export function tryAddAllowedUnit(
  rawCandidate: string,
  currentAllowedUnits: readonly string[],
  rawDefaultUnit: string,
): { ok: true; units: string[] } | { ok: false; errorMessage: string } {
  const check = validateSingleUnitText(rawCandidate);
  if (!check.valid) {
    return {
      ok: false,
      errorMessage: check.errorMessage ?? "Đơn vị tính không hợp lệ.",
    };
  }

  const orderedExisting = normalizeAndOrderAllowedUnits(
    rawDefaultUnit,
    currentAllowedUnits,
  );
  const candidateLower = check.normalized.toLowerCase();
  if (orderedExisting.some((item) => item.toLowerCase() === candidateLower)) {
    return {
      ok: false,
      errorMessage: `Đơn vị "${check.normalized}" đã tồn tại (không phân biệt chữ hoa/thường).`,
    };
  }

  if (orderedExisting.length >= INGREDIENT_LIMITS.allowedUnitsMax) {
    return {
      ok: false,
      errorMessage: `Tối đa ${INGREDIENT_LIMITS.allowedUnitsMax} đơn vị cho phép.`,
    };
  }

  return {
    ok: true,
    units: [...orderedExisting, check.normalized],
  };
}

export function validateSingleAliasText(rawAlias: string): {
  valid: boolean;
  normalizedDisplay: string;
  normalizedSearchKey: string;
  errorMessage?: string;
} {
  const normalizedDisplay = collapseIngredientWhitespace(rawAlias);
  if (!normalizedDisplay) {
    return {
      valid: false,
      normalizedDisplay: "",
      normalizedSearchKey: "",
      errorMessage: "Tên đồng nghĩa không được để trống.",
    };
  }
  if (
    normalizedDisplay.length < INGREDIENT_LIMITS.aliasMin ||
    normalizedDisplay.length > INGREDIENT_LIMITS.aliasMax
  ) {
    return {
      valid: false,
      normalizedDisplay,
      normalizedSearchKey: "",
      errorMessage: `Mỗi tên đồng nghĩa phải từ ${INGREDIENT_LIMITS.aliasMin} đến ${INGREDIENT_LIMITS.aliasMax} ký tự.`,
    };
  }
  if (containsHtmlMarkup(normalizedDisplay)) {
    return {
      valid: false,
      normalizedDisplay,
      normalizedSearchKey: "",
      errorMessage: "Tên đồng nghĩa không được chứa mã HTML hoặc script.",
    };
  }
  const normalizedSearchKey = deriveNormalizedNamePreview(normalizedDisplay);
  if (
    !normalizedSearchKey ||
    normalizedSearchKey.length > INGREDIENT_LIMITS.aliasMax
  ) {
    return {
      valid: false,
      normalizedDisplay,
      normalizedSearchKey: "",
      errorMessage:
        "Tên đồng nghĩa phải chứa chữ cái hoặc chữ số hợp lệ trong phạm vi 120 ký tự.",
    };
  }
  return { valid: true, normalizedDisplay, normalizedSearchKey };
}

/**
 * Deduplicates ingredient aliases by Backend normalized key while dropping entries matching own canonical name.
 */
export function normalizeIngredientAliases(
  rawAliases: readonly string[] = [],
  rawCanonicalName = "",
): string[] {
  const ownNorm = deriveNormalizedNamePreview(
    collapseIngredientWhitespace(rawCanonicalName),
  );
  const dedup = new Map<string, string>();
  for (const item of rawAliases) {
    const check = validateSingleAliasText(item);
    if (!check.valid) continue;
    if (ownNorm && check.normalizedSearchKey === ownNorm) continue;
    if (!dedup.has(check.normalizedSearchKey)) {
      dedup.set(check.normalizedSearchKey, check.normalizedDisplay);
    }
    if (dedup.size >= INGREDIENT_LIMITS.aliasesMax) {
      break;
    }
  }
  return Array.from(dedup.values());
}

export function tryAddIngredientAlias(
  rawCandidate: string,
  currentAliases: readonly string[],
  rawCanonicalName: string,
): { ok: true; aliases: string[] } | { ok: false; errorMessage: string } {
  const check = validateSingleAliasText(rawCandidate);
  if (!check.valid) {
    return {
      ok: false,
      errorMessage: check.errorMessage ?? "Tên đồng nghĩa không hợp lệ.",
    };
  }

  const ownNorm = deriveNormalizedNamePreview(
    collapseIngredientWhitespace(rawCanonicalName),
  );
  if (ownNorm && check.normalizedSearchKey === ownNorm) {
    return {
      ok: false,
      errorMessage: `Tên đồng nghĩa "${check.normalizedDisplay}" trùng với tên chính của nguyên liệu sau chuẩn hóa.`,
    };
  }

  const existing = normalizeIngredientAliases(currentAliases, rawCanonicalName);
  if (
    existing.some(
      (item) => deriveNormalizedNamePreview(item) === check.normalizedSearchKey,
    )
  ) {
    return {
      ok: false,
      errorMessage: `Tên đồng nghĩa "${check.normalizedDisplay}" đã có trong danh sách (trùng sau chuẩn hóa "${check.normalizedSearchKey}").`,
    };
  }

  if (existing.length >= INGREDIENT_LIMITS.aliasesMax) {
    return {
      ok: false,
      errorMessage: `Tối đa ${INGREDIENT_LIMITS.aliasesMax} tên đồng nghĩa.`,
    };
  }

  return {
    ok: true,
    aliases: [...existing, check.normalizedDisplay],
  };
}

export const adminIngredientFormSchema = z.object({
  code: z
    .string()
    .transform((val) => val.trim())
    .refine((val) => val.length > 0, {
      message: "Mã nguyên liệu không được để trống.",
    })
    .refine((val) => val.length <= INGREDIENT_LIMITS.codeMax, {
      message: `Mã nguyên liệu tối đa ${INGREDIENT_LIMITS.codeMax} ký tự.`,
    })
    .refine((val) => INGREDIENT_CODE_REGEX.test(val), {
      message:
        "Mã chỉ gồm chữ cái, chữ số, dấu gạch dưới (_) hoặc gạch ngang (-) và phải bắt đầu bằng chữ/số.",
    }),

  name: z
    .string()
    .transform((val) => collapseIngredientWhitespace(val))
    .refine((val) => val.length > 0, {
      message: "Tên nguyên liệu không được để trống.",
    })
    .refine((val) => val.length <= INGREDIENT_LIMITS.nameMax, {
      message: `Tên nguyên liệu tối đa ${INGREDIENT_LIMITS.nameMax} ký tự.`,
    })
    .refine((val) => !containsHtmlMarkup(val), {
      message: "Tên nguyên liệu không được chứa mã HTML hoặc script.",
    })
    .refine(
      (val) => {
        const normalized = deriveNormalizedNamePreview(val);
        return (
          normalized.length > 0 &&
          normalized.length <= INGREDIENT_LIMITS.nameMax
        );
      },
      {
        message:
          "Tên nguyên liệu phải chứa ít nhất 1 ký tự chữ hoặc số hợp lệ trong phạm vi 120 ký tự.",
      },
    ),

  ingredientGroup: z
    .string()
    .transform((val) => val.trim())
    .refine((val) => val.length <= INGREDIENT_LIMITS.groupMax, {
      message: `Nhóm nguyên liệu tối đa ${INGREDIENT_LIMITS.groupMax} ký tự.`,
    })
    .refine((val) => INGREDIENT_GROUP_REGEX.test(val), {
      message:
        "Nhóm nguyên liệu chỉ gồm chữ cái, chữ số, gạch dưới (_) hoặc gạch ngang (-).",
    }),

  defaultUnit: z
    .string()
    .transform((val) => collapseIngredientWhitespace(val))
    .refine((val) => val.length > 0, {
      message: "Đơn vị mặc định không được để trống.",
    })
    .refine((val) => val.length <= INGREDIENT_LIMITS.unitMax, {
      message: `Đơn vị mặc định tối đa ${INGREDIENT_LIMITS.unitMax} ký tự.`,
    })
    .refine((val) => !containsHtmlMarkup(val), {
      message: "Đơn vị mặc định không được chứa mã HTML hoặc script.",
    }),

  allowedUnits: z
    .array(z.string())
    .refine(
      (units) => units.length <= INGREDIENT_LIMITS.allowedUnitsMax,
      {
        message: `Danh sách đơn vị cho phép tối đa ${INGREDIENT_LIMITS.allowedUnitsMax} phần tử.`,
      },
    )
    .refine(
      (units) =>
        units.every((item) => validateSingleUnitText(item).valid),
      {
        message: `Mỗi đơn vị cho phép không được rỗng, tối đa ${INGREDIENT_LIMITS.unitMax} ký tự và không chứa HTML.`,
      },
    ),

  active: z.boolean(),

  aliases: z
    .array(z.string())
    .default([])
    .refine((aliases) => aliases.length <= INGREDIENT_LIMITS.aliasesMax, {
      message: `Danh sách tên đồng nghĩa tối đa ${INGREDIENT_LIMITS.aliasesMax} mục.`,
    })
    .refine(
      (aliases) => aliases.every((item) => validateSingleAliasText(item).valid),
      {
        message: `Mỗi tên đồng nghĩa phải từ ${INGREDIENT_LIMITS.aliasMin} đến ${INGREDIENT_LIMITS.aliasMax} ký tự chữ/số và không chứa HTML.`,
      },
    ),

  imageUrl: z
    .string()
    .transform((val) => val.trim())
    .refine((val) => val.length <= INGREDIENT_LIMITS.imageUrlMax, {
      message: `URL ảnh tối đa ${INGREDIENT_LIMITS.imageUrlMax} ký tự.`,
    })
    .refine((val) => val === "" || isValidHttpOrHttpsUrl(val), {
      message: "URL ảnh phải sử dụng giao thức http:// hoặc https:// hợp lệ.",
    }),

  imagePublicId: z
    .string()
    .nullable()
    .refine(
      (val) =>
        val === null || val.trim().length <= INGREDIENT_LIMITS.imagePublicIdMax,
      {
        message: `Public ID ảnh tối đa ${INGREDIENT_LIMITS.imagePublicIdMax} ký tự.`,
      },
    ),
});

export type AdminIngredientFormValues = z.input<typeof adminIngredientFormSchema>;

export function buildIngredientFormDefaults(
  ingredient?: AdminIngredientResponse | null,
): AdminIngredientFormValues {
  if (!ingredient) {
    return {
      code: "",
      name: "",
      ingredientGroup: "OTHER",
      defaultUnit: "",
      allowedUnits: [],
      active: true,
      imageUrl: "",
      imagePublicId: null,
    };
  }

  return {
    code: ingredient.code,
    name: ingredient.name,
    ingredientGroup: ingredient.ingredientGroup || "OTHER",
    defaultUnit: ingredient.defaultUnit,
    allowedUnits: normalizeAndOrderAllowedUnits(
      ingredient.defaultUnit,
      ingredient.allowedUnits,
    ),
    active: ingredient.active,
    aliases: normalizeIngredientAliases(
      ingredient.aliases ?? [],
      ingredient.name,
    ),
    imageUrl: ingredient.imageUrl ?? "",
    imagePublicId: ingredient.imagePublicId ?? null,
  };
}

export function toIngredientUpsertPayload(
  rawValues: AdminIngredientFormValues,
): AdminIngredientUpsertPayload {
  const parsed = adminIngredientFormSchema.parse(rawValues);
  const orderedUnits = normalizeAndOrderAllowedUnits(
    parsed.defaultUnit,
    parsed.allowedUnits,
  );
  if (orderedUnits.length > INGREDIENT_LIMITS.allowedUnitsMax) {
    throw new Error(
      `Danh sách đơn vị cho phép tối đa ${INGREDIENT_LIMITS.allowedUnitsMax} phần tử.`,
    );
  }
  const normalizedAliases = normalizeIngredientAliases(
    parsed.aliases ?? [],
    parsed.name,
  );

  return {
    code: parsed.code,
    name: parsed.name,
    ingredientGroup: parsed.ingredientGroup || "OTHER",
    defaultUnit: parsed.defaultUnit,
    allowedUnits: orderedUnits,
    imageUrl: parsed.imageUrl ? parsed.imageUrl : null,
    imagePublicId: parsed.imagePublicId?.trim()
      ? parsed.imagePublicId.trim()
      : null,
    active: parsed.active,
    aliases: normalizedAliases,
  };
}
