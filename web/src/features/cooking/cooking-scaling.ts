import { formatIngredientMeasurement } from "@/features/recipes/recipe-detail-helpers";

/**
 * Builds deterministic positive serving options anchored around the recipe's base servings.
 */
export function buildServingsOptions(baseServings: number): number[] {
  const safeBase =
    typeof baseServings === "number" && Number.isFinite(baseServings) && baseServings >= 1
      ? Math.round(baseServings)
      : 1;

  const candidates = [
    Math.max(1, Math.round(safeBase * 0.5)),
    safeBase,
    Math.max(safeBase + 1, Math.round(safeBase * 1.5)),
    Math.max(safeBase + 2, safeBase * 2),
  ];

  return Array.from(new Set(candidates)).sort((a, b) => a - b);
}

/**
 * Scales numeric ingredient quantity proportionally while preserving `null` unquantified values (`OPD-07`).
 */
export function scaleIngredientQuantity(
  quantity: number | string | null | undefined,
  baseServings: number,
  targetServings: number,
): number | string | null {
  if (quantity === null || quantity === undefined) {
    return null;
  }
  const safeBase =
    typeof baseServings === "number" && Number.isFinite(baseServings) && baseServings > 0
      ? baseServings
      : 1;
  const safeTarget =
    typeof targetServings === "number" && Number.isFinite(targetServings) && targetServings > 0
      ? targetServings
      : safeBase;

  if (typeof quantity === "number") {
    if (!Number.isFinite(quantity) || quantity <= 0) {
      return null;
    }
    return Number(((quantity * safeTarget) / safeBase).toFixed(2));
  }

  if (typeof quantity === "string") {
    const trimmed = quantity.trim();
    if (!trimmed) {
      return null;
    }
    if (/^\d+(\.\d+)?$/.test(trimmed)) {
      const numeric = Number(trimmed);
      if (Number.isFinite(numeric) && numeric > 0) {
        return Number(((numeric * safeTarget) / safeBase).toFixed(2));
      }
    }
    return trimmed;
  }

  return null;
}

export function formatScaledIngredientMeasurement(
  quantity: number | string | null | undefined,
  unit: string | null | undefined,
  baseServings: number,
  targetServings: number,
): string | null {
  const scaled = scaleIngredientQuantity(quantity, baseServings, targetServings);
  return formatIngredientMeasurement(scaled, unit);
}
