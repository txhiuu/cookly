import { isTrustedUploadedImageUrl } from "@/features/media/media-api";
import {
  containsHtmlMarkup,
  generateTagSlugPreview,
} from "@/features/recipes/recipe-publish-schemas";
import type { RecipeDifficulty, RecipeImageType } from "@/features/recipes/types";
import type {
  AdminCookingStepPayload,
  AdminCreateRecipePayload,
  AdminRecipeDetailResponse,
  AdminRecipeImagePayload,
  AdminRecipeIngredientPayload,
  AdminRecipeNutritionPayload,
  AdminRecipeStatus,
  AdminUpdateRecipePayload,
} from "./types";

export const ADMIN_RECIPE_LIMITS = {
  recipeCodeMax: 64,
  titleMax: 200,
  slugMax: 220,
  summaryMax: 500,
  descriptionMax: 20_000,
  ingredientsMax: 100,
  ingredientNameMax: 150,
  groupNameMax: 100,
  unitMax: 40,
  prepNoteMax: 200,
  stepsMax: 100,
  stepTitleMax: 150,
  stepInstructionMax: 10_000,
  stepTipMax: 2000,
  imagesMax: 50,
  altTextMax: 255,
  tagsMax: 20,
  tagNameMax: 60,
  servingUnitMax: 50,
  maxQuantity: 9_999_999.999,
  maxNutritionDecimal: 999_999.99,
} as const;

const RECIPE_CODE_PATTERN = /^[A-Za-z0-9][A-Za-z0-9_-]*$/;
const SLUG_PATTERN = /^[a-z0-9]+(-[a-z0-9]+)*$/;

let localKeyCounter = 0;

export function createStableClientKey(prefix: string): string {
  localKeyCounter += 1;
  return `${prefix}-${localKeyCounter}`;
}

export interface AdminRecipeIngredientDraft {
  clientKey: string;
  ingredientId: string | null;
  ingredientCode: string | null;
  ingredientName: string;
  allowedUnits: string[];
  defaultUnit: string | null;
  groupName: string;
  quantity: string;
  unit: string;
  preparationNote: string;
  optional: boolean;
}

export interface AdminCookingStepDraft {
  clientKey: string;
  title: string;
  instruction: string;
  durationSeconds: string;
  tip: string;
}

export interface AdminRecipeImageDraft {
  clientKey: string;
  existingId: string | null;
  stagedAssetId: string | null;
  imageType: RecipeImageType;
  stepClientKey: string;
  cloudinaryPublicId: string;
  imageUrl: string;
  altText: string;
  primary: boolean;
  orphanedFromDeletedStep: boolean;
}

export interface AdminRecipeNutritionDraft {
  calories: string;
  proteinG: string;
  carbsG: string;
  fatG: string;
  fiberG: string;
  sugarG: string;
  sodiumMg: string;
  servingUnit: string;
}

export interface AdminRecipeFormDraft {
  recipeCode: string;
  title: string;
  slug: string;
  summary: string;
  description: string;
  categoryId: string;
  difficulty: RecipeDifficulty;
  prepTimeMinutes: string;
  cookTimeMinutes: string;
  servings: string;
  ingredients: AdminRecipeIngredientDraft[];
  cookingSteps: AdminCookingStepDraft[];
  images: AdminRecipeImageDraft[];
  hasNutrition: boolean;
  nutrition: AdminRecipeNutritionDraft;
  tags: string[];
  version: number;
  status: AdminRecipeStatus;
}

export function createEmptyAdminIngredientDraft(): AdminRecipeIngredientDraft {
  return {
    clientKey: createStableClientKey("ing"),
    ingredientId: null,
    ingredientCode: null,
    ingredientName: "",
    allowedUnits: [],
    defaultUnit: null,
    groupName: "",
    quantity: "",
    unit: "",
    preparationNote: "",
    optional: false,
  };
}

export function createEmptyAdminCookingStepDraft(): AdminCookingStepDraft {
  return {
    clientKey: createStableClientKey("step"),
    title: "",
    instruction: "",
    durationSeconds: "",
    tip: "",
  };
}

export function createEmptyNutritionDraft(): AdminRecipeNutritionDraft {
  return {
    calories: "",
    proteinG: "",
    carbsG: "",
    fatG: "",
    fiberG: "",
    sugarG: "",
    sodiumMg: "",
    servingUnit: "",
  };
}

export function buildAdminRecipeDraftFromDetail(
  detail?: AdminRecipeDetailResponse | null,
): AdminRecipeFormDraft {
  if (!detail) {
    return {
      recipeCode: "",
      title: "",
      slug: "",
      summary: "",
      description: "",
      categoryId: "",
      difficulty: "MEDIUM",
      prepTimeMinutes: "15",
      cookTimeMinutes: "30",
      servings: "2",
      ingredients: [createEmptyAdminIngredientDraft()],
      cookingSteps: [createEmptyAdminCookingStepDraft()],
      images: [],
      hasNutrition: false,
      nutrition: createEmptyNutritionDraft(),
      tags: [],
      version: 0,
      status: "DRAFT",
    };
  }

  const sortedIngredients = [...detail.ingredients]
    .sort((a, b) => a.sortOrder - b.sortOrder)
    .map((item) => ({
      clientKey: createStableClientKey("ing"),
      ingredientId: item.ingredientId ?? null,
      ingredientCode: null,
      ingredientName: item.ingredientName ?? "",
      allowedUnits: item.unit ? [item.unit] : [],
      defaultUnit: item.unit ?? null,
      groupName: item.groupName ?? "",
      quantity:
        item.quantity !== null && item.quantity !== undefined
          ? String(item.quantity)
          : "",
      unit: item.unit ?? "",
      preparationNote: item.preparationNote ?? "",
      optional: Boolean(item.optional),
    }));

  const sortedStepsRaw = [...detail.cookingSteps].sort(
    (a, b) => a.stepNumber - b.stepNumber,
  );
  const stepKeyByNumber = new Map<number, string>();
  const cookingSteps: AdminCookingStepDraft[] = sortedStepsRaw.map((step) => {
    const clientKey = createStableClientKey("step");
    stepKeyByNumber.set(step.stepNumber, clientKey);
    return {
      clientKey,
      title: step.title ?? "",
      instruction: step.instruction ?? "",
      durationSeconds:
        typeof step.durationSeconds === "number"
          ? String(step.durationSeconds)
          : "",
      tip: step.tip ?? "",
    };
  });

  const sortedImages: AdminRecipeImageDraft[] = [...detail.images]
    .sort((a, b) => a.sortOrder - b.sortOrder)
    .map((img) => {
      const mappedStepKey =
        img.imageType === "STEP" && typeof img.stepNumber === "number"
          ? (stepKeyByNumber.get(img.stepNumber) ?? "")
          : "";
      return {
        clientKey: createStableClientKey("img"),
        existingId: img.id ?? null,
        stagedAssetId: null,
        imageType: img.imageType,
        stepClientKey: mappedStepKey,
        cloudinaryPublicId: img.cloudinaryPublicId,
        imageUrl: img.imageUrl ?? "",
        altText: img.altText ?? "",
        primary: Boolean(img.primary),
        orphanedFromDeletedStep:
          img.imageType === "STEP" && !mappedStepKey,
      };
    });

  const n = detail.nutrition;
  const hasNutrition = Boolean(
    n &&
      (n.calories !== null ||
        n.proteinG !== null ||
        n.carbsG !== null ||
        n.fatG !== null ||
        n.fiberG !== null ||
        n.sugarG !== null ||
        n.sodiumMg !== null ||
        (n.servingUnit && n.servingUnit.trim().length > 0)),
  );

  return {
    recipeCode: detail.recipeCode ?? "",
    title: detail.title ?? "",
    slug: detail.slug ?? "",
    summary: detail.summary ?? "",
    description: detail.description ?? "",
    categoryId: detail.category?.id ?? "",
    difficulty: detail.difficulty ?? "MEDIUM",
    prepTimeMinutes: String(detail.prepTimeMinutes ?? 0),
    cookTimeMinutes: String(detail.cookTimeMinutes ?? 0),
    servings: String(detail.servings ?? 1),
    ingredients: sortedIngredients,
    cookingSteps,
    images: sortedImages,
    hasNutrition,
    nutrition: n
      ? {
          calories:
            n.calories !== null && n.calories !== undefined
              ? String(n.calories)
              : "",
          proteinG:
            n.proteinG !== null && n.proteinG !== undefined
              ? String(n.proteinG)
              : "",
          carbsG:
            n.carbsG !== null && n.carbsG !== undefined
              ? String(n.carbsG)
              : "",
          fatG:
            n.fatG !== null && n.fatG !== undefined ? String(n.fatG) : "",
          fiberG:
            n.fiberG !== null && n.fiberG !== undefined
              ? String(n.fiberG)
              : "",
          sugarG:
            n.sugarG !== null && n.sugarG !== undefined
              ? String(n.sugarG)
              : "",
          sodiumMg:
            n.sodiumMg !== null && n.sodiumMg !== undefined
              ? String(n.sodiumMg)
              : "",
          servingUnit: n.servingUnit ?? "",
        }
      : createEmptyNutritionDraft(),
    tags: detail.tags.map((tag) => tag.name),
    version: detail.version ?? 0,
    status: detail.status ?? "DRAFT",
  };
}

export function moveArrayItem<T>(
  list: readonly T[],
  fromIndex: number,
  direction: "up" | "down",
): T[] {
  const toIndex = direction === "up" ? fromIndex - 1 : fromIndex + 1;
  if (
    fromIndex < 0 ||
    fromIndex >= list.length ||
    toIndex < 0 ||
    toIndex >= list.length
  ) {
    return [...list];
  }
  const next = [...list];
  [next[fromIndex], next[toIndex]] = [next[toIndex], next[fromIndex]];
  return next;
}

/**
 * Re-synchronizes stepClientKey -> stepNumber integrity after step or image edits.
 * Never drops uploaded images automatically; orphaned STEP images remain visible
 * with `orphanedFromDeletedStep = true` until reassigned or changed to COVER/GALLERY.
 */
export function syncAdminRecipeStepsAndImages(
  steps: readonly AdminCookingStepDraft[],
  images: readonly AdminRecipeImageDraft[],
): AdminRecipeImageDraft[] {
  const validKeys = new Set(steps.map((s) => s.clientKey));
  return images.map((img) => {
    if (img.imageType !== "STEP") {
      return {
        ...img,
        stepClientKey: "",
        orphanedFromDeletedStep: false,
      };
    }
    const stillValid = Boolean(img.stepClientKey && validKeys.has(img.stepClientKey));
    return {
      ...img,
      stepClientKey: stillValid ? img.stepClientKey : "",
      orphanedFromDeletedStep: !stillValid,
    };
  });
}

/**
 * Removes a cooking step while preserving all images that referenced that step,
 * detaching `stepClientKey` and flagging them as needing user reassignment or type change.
 */
export function removeCookingStepFromDraft(
  steps: readonly AdminCookingStepDraft[],
  images: readonly AdminRecipeImageDraft[],
  removeIndex: number,
): {
  cookingSteps: AdminCookingStepDraft[];
  images: AdminRecipeImageDraft[];
  affectedImageCount: number;
} {
  const removed = steps[removeIndex];
  const nextSteps = steps.filter((_, idx) => idx !== removeIndex);
  if (!removed) {
    return {
      cookingSteps: nextSteps,
      images: [...images],
      affectedImageCount: 0,
    };
  }

  let affectedImageCount = 0;
  const nextImages = images.map((img) => {
    if (img.imageType === "STEP" && img.stepClientKey === removed.clientKey) {
      affectedImageCount += 1;
      return {
        ...img,
        stepClientKey: "",
        orphanedFromDeletedStep: true,
      };
    }
    return img;
  });

  return {
    cookingSteps: nextSteps,
    images: nextImages,
    affectedImageCount,
  };
}

/**
 * Mirrors Backend `RecipeMapper.resolveCoverImageUrl`:
 * 1. `primary === true` (first in sort order)
 * 2. First `imageType === "COVER"`
 * 3. First image in `sortOrder`
 */
export function resolveEffectiveCoverClientKey(
  images: readonly AdminRecipeImageDraft[],
): string | null {
  const primary = images.find((img) => img.primary);
  if (primary) {
    return primary.clientKey;
  }
  const cover = images.find((img) => img.imageType === "COVER");
  if (cover) {
    return cover.clientKey;
  }
  return images[0]?.clientKey ?? null;
}

function parseStrictNonNegativeInt(
  raw: string,
  minValue: number,
  label: string,
): number | string {
  const trimmed = raw.trim();
  if (!/^\d+$/.test(trimmed)) {
    return `${label} phải là số nguyên từ ${minValue} trở lên.`;
  }
  const num = Number.parseInt(trimmed, 10);
  if (!Number.isSafeInteger(num) || num < minValue) {
    return `${label} phải lớn hơn hoặc bằng ${minValue}.`;
  }
  return num;
}

function parseOptionalInt(
  raw: string,
  minValue: number,
  label: string,
): number | null | string {
  if (!raw.trim()) {
    return null;
  }
  return parseStrictNonNegativeInt(raw, minValue, label);
}

function parseOptionalDecimal(
  raw: string,
  maxValue: number,
  maxDecimals: number,
  allowZero: boolean,
  label: string,
): number | null | string {
  const trimmed = raw.trim();
  if (!trimmed) {
    return null;
  }
  const normalized = trimmed.replace(",", ".");
  const pattern = new RegExp(`^\\d+(\\.\\d{1,${maxDecimals}})?$`);
  if (!pattern.test(normalized)) {
    return `${label} chỉ chấp nhận số hợp lệ với tối đa ${maxDecimals} chữ số thập phân.`;
  }
  const parsed = Number(normalized);
  if (
    !Number.isFinite(parsed) ||
    (allowZero ? parsed < 0 : parsed <= 0) ||
    parsed > maxValue
  ) {
    return allowZero
      ? `${label} phải trong khoảng 0 đến ${maxValue}.`
      : `${label} phải lớn hơn 0 và không vượt quá ${maxValue}.`;
  }
  return parsed;
}

/**
 * Validates the entire Admin Recipe Form draft against Backend DTO invariants,
 * including orphan STEP image blocking, primary image uniqueness, step bounds,
 * and PUBLISHED / PENDING_REVIEW completeness invariants.
 */
export function validateAdminRecipeDraft(
  draft: AdminRecipeFormDraft,
  mode: "create" | "edit",
): Record<string, string> {
  const errors: Record<string, string> = {};

  if (mode === "create") {
    const codeTrimmed = draft.recipeCode.trim();
    if (codeTrimmed) {
      if (codeTrimmed.length > ADMIN_RECIPE_LIMITS.recipeCodeMax) {
        errors.recipeCode = "Mã công thức tối đa 64 ký tự.";
      } else if (!RECIPE_CODE_PATTERN.test(codeTrimmed)) {
        errors.recipeCode =
          "Mã công thức chỉ gồm chữ cái không dấu, chữ số, dấu gạch dưới (_) và gạch nối (-).";
      }
    }
  }

  const titleTrimmed = draft.title.trim();
  if (!titleTrimmed) {
    errors.title = "Tên công thức không được để trống.";
  } else if (titleTrimmed.length > ADMIN_RECIPE_LIMITS.titleMax) {
    errors.title = "Tên công thức tối đa 200 ký tự.";
  } else if (containsHtmlMarkup(titleTrimmed)) {
    errors.title = "Tên công thức không được chứa thẻ HTML.";
  }

  const slugTrimmed = draft.slug.trim();
  if (slugTrimmed) {
    if (slugTrimmed.length > ADMIN_RECIPE_LIMITS.slugMax) {
      errors.slug = "Slug tối đa 220 ký tự.";
    } else if (!SLUG_PATTERN.test(slugTrimmed)) {
      errors.slug = "Slug phải là định dạng kebab-case chữ thường và số (vd: pho-bo-ha-noi).";
    }
  }

  if (draft.summary.length > ADMIN_RECIPE_LIMITS.summaryMax) {
    errors.summary = "Tóm tắt tối đa 500 ký tự.";
  } else if (containsHtmlMarkup(draft.summary)) {
    errors.summary = "Tóm tắt không được chứa thẻ HTML.";
  }

  if (draft.description.length > ADMIN_RECIPE_LIMITS.descriptionMax) {
    errors.description = "Mô tả chi tiết tối đa 20.000 ký tự.";
  } else if (containsHtmlMarkup(draft.description)) {
    errors.description = "Mô tả chi tiết không được chứa thẻ HTML.";
  }

  if (!draft.categoryId.trim()) {
    errors.categoryId = "Vui lòng chọn danh mục món ăn.";
  }

  const prep = parseStrictNonNegativeInt(
    draft.prepTimeMinutes,
    0,
    "Thời gian sơ chế",
  );
  if (typeof prep === "string") {
    errors.prepTimeMinutes = prep;
  }

  const cook = parseStrictNonNegativeInt(
    draft.cookTimeMinutes,
    0,
    "Thời gian nấu",
  );
  if (typeof cook === "string") {
    errors.cookTimeMinutes = cook;
  }

  const servings = parseStrictNonNegativeInt(
    draft.servings,
    1,
    "Khẩu phần",
  );
  if (typeof servings === "string") {
    errors.servings = servings;
  }

  if (draft.ingredients.length > ADMIN_RECIPE_LIMITS.ingredientsMax) {
    errors.ingredients = "Tối đa 100 dòng nguyên liệu trong một công thức.";
  }

  const seenIngredientKeys = new Set<string>();
  draft.ingredients.forEach((row, idx) => {
    const trimmedName = row.ingredientName.trim();
    if (!row.ingredientId && !trimmedName) {
      errors[`ingredients.${idx}.ingredientName`] =
        "Chọn nguyên liệu từ danh mục chuẩn hoặc nhập tên nguyên liệu.";
    } else if (trimmedName.length > ADMIN_RECIPE_LIMITS.ingredientNameMax) {
      errors[`ingredients.${idx}.ingredientName`] =
        "Tên nguyên liệu tối đa 150 ký tự.";
    } else if (containsHtmlMarkup(trimmedName)) {
      errors[`ingredients.${idx}.ingredientName`] =
        "Tên nguyên liệu không được chứa thẻ HTML.";
    }

    const dedupKey = row.ingredientId
      ? `id:${row.ingredientId}`
      : trimmedName
        ? `name:${trimmedName.toLowerCase()}`
        : "";
    if (dedupKey) {
      if (seenIngredientKeys.has(dedupKey)) {
        errors[`ingredients.${idx}.ingredientName`] =
          "Nguyên liệu bị trùng lặp trong cùng công thức.";
      }
      seenIngredientKeys.add(dedupKey);
    }

    if (row.groupName.length > ADMIN_RECIPE_LIMITS.groupNameMax) {
      errors[`ingredients.${idx}.groupName`] = "Tên nhóm tối đa 100 ký tự.";
    } else if (containsHtmlMarkup(row.groupName)) {
      errors[`ingredients.${idx}.groupName`] =
        "Tên nhóm không được chứa thẻ HTML.";
    }

    const qty = parseOptionalDecimal(
      row.quantity,
      ADMIN_RECIPE_LIMITS.maxQuantity,
      3,
      false,
      "Định lượng",
    );
    if (typeof qty === "string") {
      errors[`ingredients.${idx}.quantity`] = qty;
    }

    if (row.unit.length > ADMIN_RECIPE_LIMITS.unitMax) {
      errors[`ingredients.${idx}.unit`] = "Đơn vị tối đa 40 ký tự.";
    } else if (containsHtmlMarkup(row.unit)) {
      errors[`ingredients.${idx}.unit`] = "Đơn vị không được chứa thẻ HTML.";
    }

    const unitTrimmed = row.unit.trim();
    if (row.ingredientId && unitTrimmed) {
      const allowedSet = new Set(
        [row.defaultUnit, ...row.allowedUnits]
          .filter((u): u is string => Boolean(u && u.trim()))
          .map((u) => u.trim().toLowerCase()),
      );
      if (allowedSet.size > 0 && !allowedSet.has(unitTrimmed.toLowerCase())) {
        errors[`ingredients.${idx}.unit`] =
          "Đơn vị chưa nằm trong danh sách cho phép của nguyên liệu này.";
      }
    }

    if (row.preparationNote.length > ADMIN_RECIPE_LIMITS.prepNoteMax) {
      errors[`ingredients.${idx}.preparationNote`] =
        "Ghi chú sơ chế tối đa 200 ký tự.";
    } else if (containsHtmlMarkup(row.preparationNote)) {
      errors[`ingredients.${idx}.preparationNote`] =
        "Ghi chú sơ chế không được chứa thẻ HTML.";
    }
  });

  if (draft.cookingSteps.length > ADMIN_RECIPE_LIMITS.stepsMax) {
    errors.cookingSteps = "Tối đa 100 bước nấu trong một công thức.";
  }

  draft.cookingSteps.forEach((step, idx) => {
    if (step.title.length > ADMIN_RECIPE_LIMITS.stepTitleMax) {
      errors[`cookingSteps.${idx}.title`] = "Tiêu đề bước tối đa 150 ký tự.";
    } else if (containsHtmlMarkup(step.title)) {
      errors[`cookingSteps.${idx}.title`] =
        "Tiêu đề bước không được chứa thẻ HTML.";
    }

    if (!step.instruction.trim()) {
      errors[`cookingSteps.${idx}.instruction`] =
        `Bước ${idx + 1}: hướng dẫn thực hiện không được để trống.`;
    } else if (step.instruction.length > ADMIN_RECIPE_LIMITS.stepInstructionMax) {
      errors[`cookingSteps.${idx}.instruction`] =
        "Hướng dẫn bước tối đa 10.000 ký tự.";
    } else if (containsHtmlMarkup(step.instruction)) {
      errors[`cookingSteps.${idx}.instruction`] =
        "Hướng dẫn bước không được chứa thẻ HTML.";
    }

    const duration = parseOptionalInt(
      step.durationSeconds,
      0,
      "Thời lượng (giây)",
    );
    if (typeof duration === "string") {
      errors[`cookingSteps.${idx}.durationSeconds`] = duration;
    }

    if (step.tip.length > ADMIN_RECIPE_LIMITS.stepTipMax) {
      errors[`cookingSteps.${idx}.tip`] = "Mẹo bước tối đa 2.000 ký tự.";
    } else if (containsHtmlMarkup(step.tip)) {
      errors[`cookingSteps.${idx}.tip`] = "Mẹo bước không được chứa thẻ HTML.";
    }
  });

  if (draft.images.length > ADMIN_RECIPE_LIMITS.imagesMax) {
    errors.images = "Tối đa 50 hình ảnh cho một công thức.";
  }

  const validStepKeys = new Set(draft.cookingSteps.map((s) => s.clientKey));
  let primaryCount = 0;

  draft.images.forEach((img, idx) => {
    if (!img.cloudinaryPublicId.trim() || !isTrustedUploadedImageUrl(img.imageUrl)) {
      errors[`images.${idx}.imageUrl`] =
        "Ảnh phải được tải lên hợp lệ qua máy chủ Cloudinary của Cookly.";
    }
    if (img.altText.length > ADMIN_RECIPE_LIMITS.altTextMax) {
      errors[`images.${idx}.altText`] = "Mô tả ảnh tối đa 255 ký tự.";
    } else if (containsHtmlMarkup(img.altText)) {
      errors[`images.${idx}.altText`] = "Mô tả ảnh không được chứa thẻ HTML.";
    }
    if (img.primary) {
      primaryCount += 1;
    }
    if (img.imageType === "STEP") {
      if (!img.stepClientKey || !validStepKeys.has(img.stepClientKey)) {
        errors[`images.${idx}.stepClientKey`] =
          `Ảnh ${idx + 1} (STEP) chưa liên kết với bước nấu hợp lệ; hãy chọn lại bước nấu hoặc đổi loại ảnh.`;
      }
    }
  });

  if (primaryCount > 1) {
    errors.imagesPrimary =
      "Chỉ được phép chọn tối đa 1 ảnh chính (primary) trên toàn công thức.";
  }

  if (draft.hasNutrition) {
    const cal = parseOptionalInt(draft.nutrition.calories, 0, "Calories (kcal)");
    if (typeof cal === "string") {
      errors["nutrition.calories"] = cal;
    }
    const decimals = [
      ["proteinG", "Chất đạm (g)"],
      ["carbsG", "Tinh bột (g)"],
      ["fatG", "Chất béo (g)"],
      ["fiberG", "Chất xơ (g)"],
      ["sugarG", "Đường (g)"],
      ["sodiumMg", "Natri (mg)"],
    ] as const;
    for (const [key, label] of decimals) {
      const parsed = parseOptionalDecimal(
        draft.nutrition[key],
        ADMIN_RECIPE_LIMITS.maxNutritionDecimal,
        2,
        true,
        label,
      );
      if (typeof parsed === "string") {
        errors[`nutrition.${key}`] = parsed;
      }
    }
    if (draft.nutrition.servingUnit.length > ADMIN_RECIPE_LIMITS.servingUnitMax) {
      errors["nutrition.servingUnit"] = "Đơn vị khẩu phần tối đa 50 ký tự.";
    } else if (containsHtmlMarkup(draft.nutrition.servingUnit)) {
      errors["nutrition.servingUnit"] =
        "Đơn vị khẩu phần không được chứa thẻ HTML.";
    }
  }

  if (draft.tags.length > ADMIN_RECIPE_LIMITS.tagsMax) {
    errors.tags = "Mỗi công thức tối đa 20 thẻ.";
  } else {
    const seenSlugs = new Set<string>();
    for (const tag of draft.tags) {
      const trimmed = tag.trim();
      if (!trimmed || trimmed.length > ADMIN_RECIPE_LIMITS.tagNameMax) {
        errors.tags = "Mỗi thẻ phải từ 1 đến 60 ký tự.";
        break;
      }
      if (containsHtmlMarkup(trimmed)) {
        errors.tags = "Thẻ không được chứa thẻ HTML.";
        break;
      }
      const slug = generateTagSlugPreview(trimmed);
      if (slug && seenSlugs.has(slug)) {
        errors.tags = `Thẻ "${trimmed}" bị trùng slug với một thẻ khác.`;
        break;
      }
      if (slug) {
        seenSlugs.add(slug);
      }
    }
  }

  if (
    mode === "edit" &&
    (draft.status === "PUBLISHED" || draft.status === "PENDING_REVIEW") &&
    (draft.ingredients.length === 0 || draft.cookingSteps.length === 0)
  ) {
    errors.completeness =
      "Công thức đang ở trạng thái Đã xuất bản hoặc Chờ duyệt bắt buộc có ít nhất 1 nguyên liệu và 1 bước nấu (422 RECIPE_INCOMPLETE).";
  }

  return errors;
}

function emptyToNull(raw: string): string | null {
  const trimmed = raw.trim();
  return trimmed ? trimmed : null;
}

function parseIntOrZero(raw: string, fallback: number): number {
  const trimmed = raw.trim();
  if (!/^\d+$/.test(trimmed)) return fallback;
  const parsed = Number.parseInt(trimmed, 10);
  return Number.isSafeInteger(parsed) ? parsed : fallback;
}

function buildIngredientsPayload(
  ingredients: readonly AdminRecipeIngredientDraft[],
): AdminRecipeIngredientPayload[] {
  return ingredients.map((row, index) => {
    const parsedQty = parseOptionalDecimal(
      row.quantity,
      ADMIN_RECIPE_LIMITS.maxQuantity,
      3,
      false,
      "Định lượng",
    );
    return {
      ingredientId: row.ingredientId || null,
      ingredientName: emptyToNull(row.ingredientName),
      groupName: emptyToNull(row.groupName),
      quantity: typeof parsedQty === "number" ? parsedQty : null,
      unit: emptyToNull(row.unit),
      preparationNote: emptyToNull(row.preparationNote),
      optional: Boolean(row.optional),
      sortOrder: index,
    };
  });
}

function buildCookingStepsPayload(
  cookingSteps: readonly AdminCookingStepDraft[],
): {
  steps: AdminCookingStepPayload[];
  stepNumberByClientKey: Map<string, number>;
} {
  const stepNumberByClientKey = new Map<string, number>();
  const steps = cookingSteps.map((step, index) => {
    const stepNumber = index + 1;
    stepNumberByClientKey.set(step.clientKey, stepNumber);
    const parsedDur = parseOptionalInt(step.durationSeconds, 0, "Thời lượng");
    return {
      stepNumber,
      title: emptyToNull(step.title),
      instruction: step.instruction.trim(),
      durationSeconds: typeof parsedDur === "number" ? parsedDur : null,
      tip: emptyToNull(step.tip),
    };
  });
  return { steps, stepNumberByClientKey };
}

function buildImagesPayload(
  images: readonly AdminRecipeImageDraft[],
  stepNumberByClientKey: Map<string, number>,
): AdminRecipeImagePayload[] {
  return images.map((img, index) => {
    const mappedStepNumber =
      img.imageType === "STEP"
        ? (stepNumberByClientKey.get(img.stepClientKey) ?? null)
        : null;
    return {
      imageType: img.imageType,
      stepNumber: mappedStepNumber,
      cloudinaryPublicId: img.cloudinaryPublicId.trim(),
      imageUrl: img.imageUrl.trim(),
      altText: emptyToNull(img.altText),
      primary: Boolean(img.primary),
      sortOrder: index,
    };
  });
}

function buildNutritionPayload(
  hasNutrition: boolean,
  nutrition: AdminRecipeNutritionDraft,
): AdminRecipeNutritionPayload | null {
  if (!hasNutrition) {
    return null;
  }
  const parsedCal = parseOptionalInt(nutrition.calories, 0, "Calories");
  const parseNutDec = (raw: string): number | null => {
    const res = parseOptionalDecimal(
      raw,
      ADMIN_RECIPE_LIMITS.maxNutritionDecimal,
      2,
      true,
      "Nutrition",
    );
    return typeof res === "number" ? res : null;
  };
  return {
    calories: typeof parsedCal === "number" ? parsedCal : null,
    proteinG: parseNutDec(nutrition.proteinG),
    carbsG: parseNutDec(nutrition.carbsG),
    fatG: parseNutDec(nutrition.fatG),
    fiberG: parseNutDec(nutrition.fiberG),
    sugarG: parseNutDec(nutrition.sugarG),
    sodiumMg: parseNutDec(nutrition.sodiumMg),
    servingUnit: emptyToNull(nutrition.servingUnit),
  };
}

export function buildAdminCreateRecipePayload(
  draft: AdminRecipeFormDraft,
): AdminCreateRecipePayload {
  const { steps, stepNumberByClientKey } = buildCookingStepsPayload(
    draft.cookingSteps,
  );
  return {
    recipeCode: emptyToNull(draft.recipeCode),
    title: draft.title.trim(),
    slug: emptyToNull(draft.slug),
    summary: emptyToNull(draft.summary),
    description: emptyToNull(draft.description),
    categoryId: draft.categoryId.trim(),
    difficulty: draft.difficulty,
    prepTimeMinutes: parseIntOrZero(draft.prepTimeMinutes, 0),
    cookTimeMinutes: parseIntOrZero(draft.cookTimeMinutes, 0),
    servings: Math.max(1, parseIntOrZero(draft.servings, 1)),
    ingredients: buildIngredientsPayload(draft.ingredients),
    cookingSteps: steps,
    images: buildImagesPayload(draft.images, stepNumberByClientKey),
    nutrition: buildNutritionPayload(draft.hasNutrition, draft.nutrition),
    tags: draft.tags.map((t) => t.trim()).filter(Boolean),
  };
}

export function buildAdminUpdateRecipePayload(
  draft: AdminRecipeFormDraft,
): AdminUpdateRecipePayload {
  const { steps, stepNumberByClientKey } = buildCookingStepsPayload(
    draft.cookingSteps,
  );
  return {
    title: draft.title.trim(),
    slug: emptyToNull(draft.slug),
    summary: emptyToNull(draft.summary),
    description: emptyToNull(draft.description),
    categoryId: draft.categoryId.trim(),
    difficulty: draft.difficulty,
    prepTimeMinutes: parseIntOrZero(draft.prepTimeMinutes, 0),
    cookTimeMinutes: parseIntOrZero(draft.cookTimeMinutes, 0),
    servings: Math.max(1, parseIntOrZero(draft.servings, 1)),
    ingredients: buildIngredientsPayload(draft.ingredients),
    cookingSteps: steps,
    images: buildImagesPayload(draft.images, stepNumberByClientKey),
    nutrition: buildNutritionPayload(draft.hasNutrition, draft.nutrition),
    tags: draft.tags.map((t) => t.trim()).filter(Boolean),
    version: draft.version,
  };
}
