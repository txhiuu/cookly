import {
  MEAL_SLOTS,
  type MealSlot,
  type ShoppingListItemSourceRecipe,
} from "./types";

export const PLANNER_LIMITS = {
  planTitleMax: 150,
  entryServingsMin: 1,
  entryServingsMax: 50,
  entryNotesMax: 500,
  listNameMax: 150,
  itemNameMax: 150,
  itemGroupMax: 60,
  itemUnitMax: 40,
  itemQuantityMax: 999_999_999.999,
} as const;

export const MEAL_SLOT_LABELS: Record<MealSlot, string> = {
  BREAKFAST: "Bữa sáng",
  LUNCH: "Bữa trưa",
  DINNER: "Bữa tối",
};

export const INGREDIENT_GROUP_LABELS: Record<string, string> = {
  MEAT_SEAFOOD: "Thịt & Hải sản",
  VEGETABLE: "Rau củ",
  FRUIT: "Trái cây",
  SPICE: "Gia vị",
  HERB: "Rau thơm & Gia vị tươi",
  GRAIN: "Ngũ cốc, Bún & Mì",
  DAIRY: "Sữa & Chế phẩm sữa",
  OIL_SAUCE: "Dầu ăn & Nước chấm",
  EGG_TOFU: "Trứng & Đậu phụ",
  NUT_SEED: "Hạt & Đậu",
  BEVERAGE: "Đồ uống",
  OTHER: "Khác",
};

export const INGREDIENT_GROUP_OPTIONS: readonly {
  value: string;
  label: string;
}[] = Object.entries(INGREDIENT_GROUP_LABELS).map(([value, label]) => ({
  value,
  label,
}));

export function getMealSlotLabel(slot: string): string {
  if (MEAL_SLOTS.includes(slot as MealSlot)) {
    return MEAL_SLOT_LABELS[slot as MealSlot];
  }
  return slot;
}

export function getIngredientGroupLabel(groupKey: string | null | undefined): string {
  if (!groupKey || !groupKey.trim()) {
    return INGREDIENT_GROUP_LABELS.OTHER;
  }
  const normalized = groupKey.trim().toUpperCase();
  return INGREDIENT_GROUP_LABELS[normalized] ?? groupKey.trim();
}

export function formatUnavailableReasonVi(reason: string | null | undefined): string {
  switch (reason) {
    case "RECIPE_ARCHIVED":
      return "Công thức đã lưu trữ (ARCHIVED)";
    case "RECIPE_DELETED":
      return "Công thức đã xóa (DELETED)";
    case "RECIPE_NOT_PUBLISHED":
      return "Công thức không còn công khai";
    case "RECIPE_NOT_FOUND":
      return "Công thức không còn tồn tại";
    default:
      return reason ? `Không còn khả dụng (${reason})` : "Công thức không còn khả dụng";
  }
}

export function formatQuantityNumberVi(quantity: number): string {
  return new Intl.NumberFormat("vi-VN", {
    minimumFractionDigits: 0,
    maximumFractionDigits: 3,
  }).format(quantity);
}

/**
 * Formats shopping item quantity and unit strictly following OPD-07:
 * - Never coerces `null` to `0`
 * - Never performs mass <-> volume unit conversion on Web
 */
export function formatShoppingQuantityDisplay(
  quantity: number | null | undefined,
  unit: string | null | undefined,
): { hasQuantity: boolean; text: string } {
  const trimmedUnit = unit?.trim() || null;
  if (quantity === null || quantity === undefined || !Number.isFinite(quantity)) {
    return {
      hasQuantity: false,
      text: trimmedUnit
        ? `Chưa rõ định lượng (${trimmedUnit})`
        : "Chưa rõ định lượng (tùy lượng)",
    };
  }
  const qtyText = formatQuantityNumberVi(quantity);
  return {
    hasQuantity: true,
    text: trimmedUnit ? `${qtyText} ${trimmedUnit}` : qtyText,
  };
}

export function formatSourceRecipesSummary(
  sources: ShoppingListItemSourceRecipe[] | null | undefined,
): string | null {
  if (!sources || sources.length === 0) {
    return null;
  }
  return sources
    .map((src) => {
      const qtyValue =
        src.scaledQuantity !== undefined
          ? src.scaledQuantity
          : ((src as { quantity?: number | null }).quantity ?? null);
      const qtyInfo = formatShoppingQuantityDisplay(qtyValue, src.unit);
      return qtyInfo.hasQuantity
        ? `${src.recipeTitle} (${qtyInfo.text})`
        : `${src.recipeTitle} (chưa rõ định lượng)`;
    })
    .join(" · ");
}

export function generateShoppingIdempotencyKey(): string {
  if (
    typeof globalThis.crypto !== "undefined" &&
    typeof globalThis.crypto.randomUUID === "function"
  ) {
    return `cookly-shop-${globalThis.crypto.randomUUID()}`;
  }
  const randomSuffix = Math.random().toString(36).slice(2, 12);
  return `cookly-shop-${Date.now()}-${randomSuffix}`;
}

export function buildGeneratePayloadSignature(input: {
  mealPlanId: string;
  fromDate: string;
  toDate: string;
  name?: string | null;
}): string {
  const normalizedName = (input.name ?? "").trim().toLowerCase();
  return `${input.mealPlanId.trim()}|${input.fromDate.trim()}|${input.toDate.trim()}|${normalizedName}`;
}
