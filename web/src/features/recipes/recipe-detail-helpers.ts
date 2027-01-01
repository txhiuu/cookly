import type {
  CookingStepResponse,
  RecipeImageResponse,
  RecipeIngredientResponse,
  RecipeNutritionResponse,
} from "./types";

export const MAX_RECIPE_SLUG_LENGTH = 220;

const CANONICAL_SLUG_PATTERN = /^[a-zA-Z0-9]+(?:-[a-zA-Z0-9]+)*$/;
const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;
const SAFE_CLOUDINARY_HOSTS = new Set(["res.cloudinary.com"]);

export type RecipeSlugValidationResult =
  | { ok: true; normalized: string; isUuid: boolean }
  | { ok: false; errorMessage: string };

/**
 * Validates route param `[slug]` matching `RecipePublicController#getRecipeDetail`:
 * supports canonical slugs (`^[a-zA-Z0-9]+(-[a-zA-Z0-9]+)*$`) or UUIDs up to 220 chars.
 */
export function validateRecipeSlugOrId(
  rawValue: unknown,
): RecipeSlugValidationResult {
  if (typeof rawValue !== "string") {
    return {
      ok: false,
      errorMessage: "Đường dẫn công thức không hợp lệ.",
    };
  }

  // Reject unencoded spaces, percent tokens, slashes, dots, or control chars before reaching Backend.
  if (
    !rawValue ||
    rawValue !== rawValue.trim() ||
    rawValue.length > MAX_RECIPE_SLUG_LENGTH ||
    /[%\s/\\<>'"`?&#.]/.test(rawValue)
  ) {
    return {
      ok: false,
      errorMessage: "Đường dẫn công thức không hợp lệ.",
    };
  }

  if (UUID_PATTERN.test(rawValue)) {
    return {
      ok: true,
      normalized: rawValue.toLowerCase(),
      isUuid: true,
    };
  }

  if (CANONICAL_SLUG_PATTERN.test(rawValue)) {
    return {
      ok: true,
      normalized: rawValue.toLowerCase(),
      isUuid: false,
    };
  }

  return {
    ok: false,
    errorMessage: "Đường dẫn công thức không hợp lệ.",
  };
}

/**
 * Checks whether a recipe DTO slug is safe for public link navigation (`/recipes/[slug]`).
 */
export function isValidPublicRecipeSlug(rawSlug: unknown): rawSlug is string {
  if (typeof rawSlug !== "string") {
    return false;
  }
  const trimmed = rawSlug.trim();
  return (
    trimmed.length > 0 &&
    trimmed.length <= MAX_RECIPE_SLUG_LENGTH &&
    (CANONICAL_SLUG_PATTERN.test(trimmed) || UUID_PATTERN.test(trimmed))
  );
}

/**
 * Builds `/recipes/[slug]` href strictly from validated slugs; returns `null` if invalid.
 */
export function buildRecipeDetailHref(
  rawSlug: string | null | undefined,
): string | null {
  if (!isValidPublicRecipeSlug(rawSlug)) {
    return null;
  }
  return `/recipes/${encodeURIComponent(rawSlug.trim().toLowerCase())}`;
}

/**
 * Builds `/recipes/[slug]/cooking` href strictly from validated slugs; returns `null` if invalid.
 */
export function buildRecipeCookingModeHref(
  rawSlug: string | null | undefined,
): string | null {
  const detailHref = buildRecipeDetailHref(rawSlug);
  return detailHref ? `${detailHref}/cooking` : null;
}

export function buildRecipeDetailApiPath(slugOrId: string): string {
  const validation = validateRecipeSlugOrId(slugOrId);
  if (!validation.ok) {
    throw new Error("Invalid recipe identifier for API path");
  }
  return `/recipes/${encodeURIComponent(validation.normalized)}`;
}

/**
 * Formats an allowed Cloudinary HTTPS URL or safe root-relative local asset URL; rejects unsafe schemes.
 */
export function sanitizePublicMediaUrl(
  rawUrl: string | null | undefined,
): string | null {
  if (typeof rawUrl !== "string") {
    return null;
  }
  const trimmed = rawUrl.trim();
  if (!trimmed) {
    return null;
  }
  if (trimmed.startsWith("/") && !trimmed.startsWith("//")) {
    return trimmed;
  }
  try {
    const parsed = new URL(trimmed);
    if (
      parsed.protocol === "https:" &&
      SAFE_CLOUDINARY_HOSTS.has(parsed.hostname)
    ) {
      return parsed.toString();
    }
    return null;
  } catch {
    return null;
  }
}

/**
 * Formats `BigDecimal` JSON numeric (or numeric/text fallback) quantities without trailing zeroes or NaN leaks.
 */
export function formatIngredientQuantity(
  quantity: number | string | null | undefined,
): string | null {
  if (quantity === null || quantity === undefined) {
    return null;
  }
  if (typeof quantity === "number") {
    if (!Number.isFinite(quantity) || quantity <= 0) {
      return null;
    }
    return Number(quantity.toFixed(3)).toString();
  }
  if (typeof quantity === "string") {
    const trimmed = quantity.trim();
    if (!trimmed) {
      return null;
    }
    const numeric = Number(trimmed);
    if (/^-?\d+(\.\d+)?$/.test(trimmed) && Number.isFinite(numeric)) {
      if (numeric <= 0) {
        return null;
      }
      return Number(numeric.toFixed(3)).toString();
    }
    return trimmed;
  }
  return null;
}

export function formatIngredientMeasurement(
  quantity: number | string | null | undefined,
  unit: string | null | undefined,
): string | null {
  const formattedQty = formatIngredientQuantity(quantity);
  const trimmedUnit = typeof unit === "string" ? unit.trim() : "";

  if (formattedQty && trimmedUnit) {
    return `${formattedQty} ${trimmedUnit}`;
  }
  if (formattedQty) {
    return formattedQty;
  }
  if (trimmedUnit) {
    return trimmedUnit;
  }
  return null;
}

export function formatNumericMetric(
  value: number | string | null | undefined,
): string | null {
  if (value === null || value === undefined) {
    return null;
  }
  if (typeof value === "number") {
    if (!Number.isFinite(value) || value < 0) {
      return null;
    }
    return Number(value.toFixed(2)).toString();
  }
  if (typeof value === "string") {
    const trimmed = value.trim();
    if (!trimmed) {
      return null;
    }
    const numeric = Number(trimmed);
    if (!Number.isFinite(numeric) || numeric < 0) {
      return null;
    }
    return Number(numeric.toFixed(2)).toString();
  }
  return null;
}

/**
 * Formats cooking step `durationSeconds` purely for informational display when explicitly supplied by Backend.
 */
export function formatStepDuration(
  seconds: number | null | undefined,
): string | null {
  if (
    typeof seconds !== "number" ||
    !Number.isFinite(seconds) ||
    seconds <= 0
  ) {
    return null;
  }

  const wholeSeconds = Math.floor(seconds);
  if (wholeSeconds < 60) {
    return `${wholeSeconds} giây`;
  }

  const minutes = Math.floor(wholeSeconds / 60);
  const remainderSeconds = wholeSeconds % 60;
  if (remainderSeconds === 0) {
    return `${minutes} phút`;
  }
  return `${minutes} phút ${remainderSeconds} giây`;
}

export interface IngredientGroupSection {
  groupName: string | null;
  items: RecipeIngredientResponse[];
}

/**
 * Groups sorted ingredients by consecutive or first-seen `groupName` while preserving exact Backend order.
 */
export function groupIngredientsPreservingOrder(
  ingredients: readonly RecipeIngredientResponse[],
): IngredientGroupSection[] {
  const sections: IngredientGroupSection[] = [];
  const indexByGroup = new Map<string, number>();

  for (const item of ingredients) {
    const trimmedGroup = item.groupName?.trim() ? item.groupName.trim() : null;
    const key = trimmedGroup ?? "__UNGROUPED__";
    const existingIndex = indexByGroup.get(key);
    if (existingIndex === undefined) {
      indexByGroup.set(key, sections.length);
      sections.push({
        groupName: trimmedGroup,
        items: [item],
      });
    } else {
      sections[existingIndex].items.push(item);
    }
  }

  return sections;
}

/**
 * Resolves Hero image matching Backend `RecipeMapper#resolveCoverImageUrl` priority
 * (`primary` -> `COVER` -> first safe image) and extracts separate non-STEP gallery images.
 */
export function resolveRecipeMedia(images: readonly RecipeImageResponse[]): {
  heroImage: RecipeImageResponse | null;
  galleryImages: RecipeImageResponse[];
} {
  const safeImages = [...images]
    .filter((img) => Boolean(sanitizePublicMediaUrl(img.imageUrl)))
    .sort((a, b) => a.sortOrder - b.sortOrder);

  const heroImage =
    safeImages.find((img) => img.primary) ??
    safeImages.find((img) => img.imageType === "COVER") ??
    safeImages[0] ??
    null;

  const galleryImages = safeImages.filter(
    (img) =>
      img.imageType !== "STEP" &&
      img.id !== heroImage?.id &&
      img.imageUrl !== heroImage?.imageUrl,
  );

  return { heroImage, galleryImages };
}

/**
 * Resolves `STEP` images belonging to a given cooking step cleanly by `cookingStepId` or `stepNumber`.
 */
export function getStepImages(
  step: CookingStepResponse,
  images: readonly RecipeImageResponse[],
): RecipeImageResponse[] {
  return [...images]
    .filter((img) => {
      if (img.imageType !== "STEP") {
        return false;
      }
      if (!sanitizePublicMediaUrl(img.imageUrl)) {
        return false;
      }
      if (img.cookingStepId) {
        return img.cookingStepId === step.id;
      }
      return img.stepNumber === step.stepNumber;
    })
    .sort((a, b) => a.sortOrder - b.sortOrder);
}

export function hasRenderableNutrition(
  nutrition: RecipeNutritionResponse | null | undefined,
): nutrition is RecipeNutritionResponse {
  if (!nutrition) {
    return false;
  }
  return [
    nutrition.calories,
    nutrition.proteinG,
    nutrition.carbsG,
    nutrition.fatG,
    nutrition.fiberG,
    nutrition.sugarG,
    nutrition.sodiumMg,
  ].some((val) => formatNumericMetric(val) !== null);
}
