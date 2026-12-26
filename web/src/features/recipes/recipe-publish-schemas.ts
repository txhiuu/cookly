import { z } from "zod";
import { isTrustedUploadedImageUrl } from "@/features/media/media-api";
import type { RecipeDifficulty } from "./types";
import type {
  CookingStepRequestPayload,
  CreateRecipeRequestPayload,
  RecipeImageRequestPayload,
  RecipeIngredientRequestPayload,
  RecipeNutritionRequestPayload,
} from "./recipe-publish-api";

export const RECIPE_LIMITS = {
  titleMax: 200,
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

export type PublishIntent = "DRAFT" | "SUBMIT_REVIEW";

// Matches NormalizationUtils.HTML_TAG_PATTERN in Backend.
const HTML_TAG_PATTERN = /<\s*\/?\s*[a-zA-Z!][^>]*>/;
const UUID_PATTERN =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

export function containsHtmlMarkup(value: string | null | undefined): boolean {
  if (!value) return false;
  return HTML_TAG_PATTERN.test(value);
}

/**
 * Mirrors Backend `NormalizationUtils.normalizeSearchText` for client duplicate free-text checks.
 */
export function normalizeVietnameseSearchKey(value: string): string {
  const replaced = value.replaceAll("đ", "d").replaceAll("Đ", "D");
  const decomposed = replaced.normalize("NFD").replace(/\p{M}+/gu, "");
  return decomposed
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, " ")
    .trim();
}

/**
 * Mirrors Backend `NormalizationUtils.generateSlug` for client `TAG_SLUG_CONFLICT` detection.
 */
export function generateTagSlugPreview(value: string): string {
  const replaced = value.replaceAll("đ", "d").replaceAll("Đ", "D");
  const decomposed = replaced.normalize("NFD").replace(/\p{M}+/gu, "");
  return decomposed
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
}

function validateOptionalNumericDecimal(
  raw: string,
  maxVal: number,
  maxDecimals: number,
  allowZero: boolean,
  label: string,
): number | null | string {
  const trimmed = raw.trim();
  if (!trimmed) {
    return null;
  }
  const normalized = trimmed.replace(",", ".");
  const regex = new RegExp(`^\\d+(\\.\\d{1,${maxDecimals}})?$`);
  if (!regex.test(normalized)) {
    return `${label} chỉ chấp nhận số dương tối đa ${maxDecimals} chữ số thập phân.`;
  }
  const num = Number(normalized);
  if (!Number.isFinite(num) || (allowZero ? num < 0 : num <= 0) || num > maxVal) {
    return allowZero
      ? `${label} phải nằm trong khoảng 0 đến ${maxVal}.`
      : `${label} phải lớn hơn 0 và không vượt quá ${maxVal}.`;
  }
  return num;
}

function validateRequiredInt(
  raw: string,
  minVal: number,
  label: string,
): number | string {
  const trimmed = raw.trim();
  if (!/^\d+$/.test(trimmed)) {
    return `${label} phải là số nguyên từ ${minVal} trở lên.`;
  }
  const num = Number.parseInt(trimmed, 10);
  if (!Number.isSafeInteger(num) || num < minVal) {
    return `${label} phải lớn hơn hoặc bằng ${minVal}.`;
  }
  return num;
}

function validateOptionalInt(raw: string, minVal: number, label: string): number | null | string {
  const trimmed = raw.trim();
  if (!trimmed) return null;
  return validateRequiredInt(trimmed, minVal, label);
}

export interface UploadedImageDraftItem {
  localId: string;
  assetId: string;
  publicId: string;
  imageUrl: string;
  altText: string;
  format: string;
  width: number;
  height: number;
  bytes: number;
  scope: "RECIPE_IMAGE";
}

export interface IngredientFormRow {
  localId: string;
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

export interface CookingStepFormRow {
  localId: string;
  title: string;
  instruction: string;
  durationMinutes: string;
  tip: string;
  stepImage: UploadedImageDraftItem | null;
}

export interface NutritionFormValues {
  calories: string;
  proteinG: string;
  carbsG: string;
  fatG: string;
  fiberG: string;
  sugarG: string;
  sodiumMg: string;
  servingUnit: string;
}

export interface RecipePublishFormValues {
  title: string;
  summary: string;
  description: string;
  categoryId: string;
  difficulty: RecipeDifficulty;
  servings: string;
  prepTimeMinutes: string;
  cookTimeMinutes: string;
  ingredients: IngredientFormRow[];
  cookingSteps: CookingStepFormRow[];
  coverImage: UploadedImageDraftItem | null;
  galleryImages: UploadedImageDraftItem[];
  tags: string[];
  nutrition: NutritionFormValues;
}

const uploadedImageSchema = z.object({
  localId: z.string(),
  assetId: z.string().regex(UUID_PATTERN, "Mã tài sản ảnh không hợp lệ."),
  publicId: z.string().min(1),
  imageUrl: z
    .string()
    .url("Đường dẫn ảnh không hợp lệ.")
    .refine(
      (val) => isTrustedUploadedImageUrl(val),
      "Chỉ chấp nhận URL ảnh Cloudinary HTTPS hợp lệ.",
    ),
  altText: z
    .string()
    .max(RECIPE_LIMITS.altTextMax, "Mô tả ảnh tối đa 255 ký tự.")
    .refine((val) => !containsHtmlMarkup(val), "Mô tả ảnh không được chứa thẻ HTML."),
  format: z.string(),
  width: z.number(),
  height: z.number(),
  bytes: z.number(),
  scope: z.literal("RECIPE_IMAGE"),
});

const ingredientRowSchema = z
  .object({
    localId: z.string(),
    ingredientId: z.string().nullable(),
    ingredientCode: z.string().nullable(),
    ingredientName: z
      .string()
      .max(RECIPE_LIMITS.ingredientNameMax, "Tên nguyên liệu tối đa 150 ký tự.")
      .refine((v) => !containsHtmlMarkup(v), "Tên nguyên liệu không được chứa thẻ HTML."),
    allowedUnits: z.array(z.string()),
    defaultUnit: z.string().nullable(),
    groupName: z
      .string()
      .max(RECIPE_LIMITS.groupNameMax, "Tên nhóm tối đa 100 ký tự.")
      .refine((v) => !containsHtmlMarkup(v), "Tên nhóm không được chứa thẻ HTML."),
    quantity: z.string(),
    unit: z
      .string()
      .max(RECIPE_LIMITS.unitMax, "Đơn vị tối đa 40 ký tự.")
      .refine((v) => !containsHtmlMarkup(v), "Đơn vị không được chứa thẻ HTML."),
    preparationNote: z
      .string()
      .max(RECIPE_LIMITS.prepNoteMax, "Ghi chú sơ chế tối đa 200 ký tự.")
      .refine((v) => !containsHtmlMarkup(v), "Ghi chú sơ chế không được chứa thẻ HTML."),
    optional: z.boolean(),
  })
  .superRefine((row, ctx) => {
    if (!row.ingredientId && !row.ingredientName.trim()) {
      ctx.addIssue({
        code: "custom",
        path: ["ingredientName"],
        message: "Chọn nguyên liệu chuẩn hoặc nhập tên nguyên liệu.",
      });
    }

    const qtyRes = validateOptionalNumericDecimal(
      row.quantity,
      RECIPE_LIMITS.maxQuantity,
      3,
      false,
      "Định lượng",
    );
    if (typeof qtyRes === "string") {
      ctx.addIssue({ code: "custom", path: ["quantity"], message: qtyRes });
    }

    const unitTrimmed = row.unit.trim();
    if (row.ingredientId && unitTrimmed) {
      const candidates = new Set(
        [row.defaultUnit, ...row.allowedUnits]
          .filter((u): u is string => Boolean(u && u.trim()))
          .map((u) => u.trim().toLowerCase()),
      );
      if (candidates.size > 0 && !candidates.has(unitTrimmed.toLowerCase())) {
        ctx.addIssue({
          code: "custom",
          path: ["unit"],
          message: "Đơn vị chưa nằm trong danh sách cho phép của nguyên liệu này.",
        });
      }
    }
  });

const cookingStepRowSchema = z
  .object({
    localId: z.string(),
    title: z
      .string()
      .max(RECIPE_LIMITS.stepTitleMax, "Tiêu đề bước tối đa 150 ký tự.")
      .refine((v) => !containsHtmlMarkup(v), "Tiêu đề bước không được chứa thẻ HTML."),
    instruction: z
      .string()
      .max(RECIPE_LIMITS.stepInstructionMax, "Hướng dẫn bước tối đa 10.000 ký tự.")
      .refine((v) => v.trim().length > 0, "Vui lòng nhập hướng dẫn thực hiện.")
      .refine((v) => !containsHtmlMarkup(v), "Hướng dẫn bước không được chứa thẻ HTML."),
    durationMinutes: z.string(),
    tip: z
      .string()
      .max(RECIPE_LIMITS.stepTipMax, "Mẹo nhỏ tối đa 2.000 ký tự.")
      .refine((v) => !containsHtmlMarkup(v), "Mẹo nhỏ không được chứa thẻ HTML."),
    stepImage: uploadedImageSchema.nullable(),
  })
  .superRefine((step, ctx) => {
    const durRes = validateOptionalInt(step.durationMinutes, 0, "Thời gian bước");
    if (typeof durRes === "string") {
      ctx.addIssue({ code: "custom", path: ["durationMinutes"], message: durRes });
    }
  });

const nutritionSchema = z
  .object({
    calories: z.string(),
    proteinG: z.string(),
    carbsG: z.string(),
    fatG: z.string(),
    fiberG: z.string(),
    sugarG: z.string(),
    sodiumMg: z.string(),
    servingUnit: z
      .string()
      .max(RECIPE_LIMITS.servingUnitMax, "Đơn vị khẩu phần tối đa 50 ký tự.")
      .refine((v) => !containsHtmlMarkup(v), "Đơn vị khẩu phần không được chứa thẻ HTML."),
  })
  .superRefine((nut, ctx) => {
    const calRes = validateOptionalInt(nut.calories, 0, "Năng lượng (kcal)");
    if (typeof calRes === "string") {
      ctx.addIssue({ code: "custom", path: ["calories"], message: calRes });
    }

    const decimalFields = [
      ["proteinG", "Chất đạm (g)"],
      ["carbsG", "Tinh bột (g)"],
      ["fatG", "Chất béo (g)"],
      ["fiberG", "Chất xơ (g)"],
      ["sugarG", "Đường (g)"],
      ["sodiumMg", "Natri (mg)"],
    ] as const;

    for (const [key, label] of decimalFields) {
      const res = validateOptionalNumericDecimal(
        nut[key],
        RECIPE_LIMITS.maxNutritionDecimal,
        2,
        true,
        label,
      );
      if (typeof res === "string") {
        ctx.addIssue({ code: "custom", path: [key], message: res });
      }
    }
  });

export function createRecipePublishSchema(intent: PublishIntent) {
  return z
    .object({
      title: z
        .string()
        .refine((v) => v.trim().length > 0, "Vui lòng nhập tên món ăn.")
        .refine(
          (v) => v.trim().length <= RECIPE_LIMITS.titleMax,
          `Tên món ăn tối đa ${RECIPE_LIMITS.titleMax} ký tự.`,
        )
        .refine((v) => !containsHtmlMarkup(v), "Tên món ăn không được chứa thẻ HTML."),
      summary: z
        .string()
        .refine(
          (v) => v.trim().length <= RECIPE_LIMITS.summaryMax,
          `Tóm tắt ngắn tối đa ${RECIPE_LIMITS.summaryMax} ký tự.`,
        )
        .refine((v) => !containsHtmlMarkup(v), "Tóm tắt không được chứa thẻ HTML."),
      description: z
        .string()
        .refine(
          (v) => v.trim().length <= RECIPE_LIMITS.descriptionMax,
          `Mô tả câu chuyện tối đa ${RECIPE_LIMITS.descriptionMax} ký tự.`,
        )
        .refine((v) => !containsHtmlMarkup(v), "Mô tả không được chứa thẻ HTML."),
      categoryId: z
        .string()
        .refine((v) => UUID_PATTERN.test(v.trim()), "Vui lòng chọn danh mục món ăn hợp lệ."),
      difficulty: z.enum(["EASY", "MEDIUM", "HARD"]),
      servings: z.string(),
      prepTimeMinutes: z.string(),
      cookTimeMinutes: z.string(),
      ingredients: z
        .array(ingredientRowSchema)
        .max(RECIPE_LIMITS.ingredientsMax, `Tối đa ${RECIPE_LIMITS.ingredientsMax} nguyên liệu.`),
      cookingSteps: z
        .array(cookingStepRowSchema)
        .max(RECIPE_LIMITS.stepsMax, `Tối đa ${RECIPE_LIMITS.stepsMax} bước nấu.`),
      coverImage: uploadedImageSchema.nullable(),
      galleryImages: z.array(uploadedImageSchema),
      tags: z
        .array(
          z
            .string()
            .refine((v) => v.trim().length > 0, "Thẻ không được để trống.")
            .refine(
              (v) => v.trim().length <= RECIPE_LIMITS.tagNameMax,
              `Mỗi thẻ tối đa ${RECIPE_LIMITS.tagNameMax} ký tự.`,
            )
            .refine((v) => !containsHtmlMarkup(v), "Thẻ không được chứa thẻ HTML."),
        )
        .max(RECIPE_LIMITS.tagsMax, `Tối đa ${RECIPE_LIMITS.tagsMax} thẻ.`),
      nutrition: nutritionSchema,
    })
    .superRefine((data, ctx) => {
      const servingsRes = validateRequiredInt(data.servings, 1, "Khẩu phần");
      if (typeof servingsRes === "string") {
        ctx.addIssue({ code: "custom", path: ["servings"], message: servingsRes });
      }
      const prepRes = validateRequiredInt(data.prepTimeMinutes, 0, "Thời gian chuẩn bị");
      if (typeof prepRes === "string") {
        ctx.addIssue({ code: "custom", path: ["prepTimeMinutes"], message: prepRes });
      }
      const cookRes = validateRequiredInt(data.cookTimeMinutes, 0, "Thời gian nấu");
      if (typeof cookRes === "string") {
        ctx.addIssue({ code: "custom", path: ["cookTimeMinutes"], message: cookRes });
      }

      if (intent === "SUBMIT_REVIEW") {
        if (data.ingredients.length < 1) {
          ctx.addIssue({
            code: "custom",
            path: ["ingredients"],
            message: "Cần ít nhất 1 nguyên liệu để gửi công thức đi duyệt.",
          });
        }
        if (data.cookingSteps.length < 1) {
          ctx.addIssue({
            code: "custom",
            path: ["cookingSteps"],
            message: "Cần ít nhất 1 bước nấu để gửi công thức đi duyệt.",
          });
        }
      }

      // Duplicate catalog ID & normalized free-text ingredient guard (matches RecipeServiceImpl).
      const seenCatalogIds = new Set<string>();
      const seenFreeNames = new Set<string>();
      data.ingredients.forEach((row, index) => {
        if (row.ingredientId) {
          if (seenCatalogIds.has(row.ingredientId)) {
            ctx.addIssue({
              code: "custom",
              path: ["ingredients", index, "ingredientName"],
              message: "Nguyên liệu chuẩn này đã có trong danh sách.",
            });
          } else {
            seenCatalogIds.add(row.ingredientId);
          }
        } else {
          const normalizedKey = normalizeVietnameseSearchKey(row.ingredientName);
          if (normalizedKey) {
            if (seenFreeNames.has(normalizedKey)) {
              ctx.addIssue({
                code: "custom",
                path: ["ingredients", index, "ingredientName"],
                message: "Tên nguyên liệu này đã bị trùng trong công thức.",
              });
            } else {
              seenFreeNames.add(normalizedKey);
            }
          }
        }
      });

      const stepImgCount = data.cookingSteps.filter((s) => s.stepImage !== null).length;
      const totalImages =
        (data.coverImage ? 1 : 0) + data.galleryImages.length + stepImgCount;
      if (totalImages > RECIPE_LIMITS.imagesMax) {
        ctx.addIssue({
          code: "custom",
          path: ["galleryImages"],
          message: `Tổng số ảnh toàn công thức không được vượt quá ${RECIPE_LIMITS.imagesMax}.`,
        });
      }

      // Tag slug collision guard (matches TagServiceImpl TAG_SLUG_CONFLICT).
      const slugOwners = new Map<string, string>();
      for (const rawTag of data.tags) {
        const cleaned = rawTag.trim().replace(/\s+/g, " ");
        const slug = generateTagSlugPreview(cleaned);
        const lower = cleaned.toLowerCase();
        if (!slug) {
          ctx.addIssue({
            code: "custom",
            path: ["tags"],
            message: `Thẻ "${cleaned}" không tạo được đường dẫn hợp lệ.`,
          });
          break;
        }
        const existingLower = slugOwners.get(slug);
        if (existingLower && existingLower !== lower) {
          ctx.addIssue({
            code: "custom",
            path: ["tags"],
            message: `Thẻ "${cleaned}" bị trùng slug với một thẻ khác.`,
          });
          break;
        }
        slugOwners.set(slug, lower);
      }
    });
}

function buildNutritionPayload(
  nut: NutritionFormValues,
): RecipeNutritionRequestPayload | null {
  const calories = nut.calories.trim() ? Number.parseInt(nut.calories.trim(), 10) : null;
  const parseDec = (s: string) =>
    s.trim() ? Number(s.trim().replace(",", ".")) : null;
  const proteinG = parseDec(nut.proteinG);
  const carbsG = parseDec(nut.carbsG);
  const fatG = parseDec(nut.fatG);
  const fiberG = parseDec(nut.fiberG);
  const sugarG = parseDec(nut.sugarG);
  const sodiumMg = parseDec(nut.sodiumMg);
  const servingUnit = nut.servingUnit.trim() || null;

  if (
    calories === null &&
    proteinG === null &&
    carbsG === null &&
    fatG === null &&
    fiberG === null &&
    sugarG === null &&
    sodiumMg === null &&
    servingUnit === null
  ) {
    return null;
  }

  return {
    calories,
    proteinG,
    carbsG,
    fatG,
    fiberG,
    sugarG,
    sodiumMg,
    servingUnit,
  };
}

/**
 * Maps validated WP03-G form state deterministically into Backend `CreateRecipeRequest`.
 */
export function buildCreateRecipeRequestPayload(
  values: RecipePublishFormValues,
): CreateRecipeRequestPayload {
  const ingredients: RecipeIngredientRequestPayload[] = values.ingredients.map(
    (row, index) => {
      const qtyTrimmed = row.quantity.trim();
      const quantity = qtyTrimmed
        ? Number(qtyTrimmed.replace(",", "."))
        : null;
      return {
        ingredientId: row.ingredientId ?? null,
        ingredientName: row.ingredientName.trim() || null,
        groupName: row.groupName.trim() || null,
        quantity,
        unit: row.unit.trim() || null,
        preparationNote: row.preparationNote.trim() || null,
        optional: row.optional,
        sortOrder: index,
      };
    },
  );

  const cookingSteps: CookingStepRequestPayload[] = values.cookingSteps.map(
    (step, index) => {
      const durTrimmed = step.durationMinutes.trim();
      const durationSeconds = durTrimmed
        ? Number.parseInt(durTrimmed, 10) * 60
        : null;
      return {
        stepNumber: index + 1,
        title: step.title.trim() || null,
        instruction: step.instruction.trim(),
        durationSeconds,
        tip: step.tip.trim() || null,
      };
    },
  );

  const images: RecipeImageRequestPayload[] = [];
  let sortOrder = 0;

  if (values.coverImage) {
    images.push({
      imageType: "COVER",
      stepNumber: null,
      cloudinaryPublicId: values.coverImage.publicId,
      imageUrl: values.coverImage.imageUrl,
      altText: values.coverImage.altText.trim() || null,
      primary: true,
      sortOrder: sortOrder++,
    });
  }

  for (const img of values.galleryImages) {
    images.push({
      imageType: "GALLERY",
      stepNumber: null,
      cloudinaryPublicId: img.publicId,
      imageUrl: img.imageUrl,
      altText: img.altText.trim() || null,
      primary: false,
      sortOrder: sortOrder++,
    });
  }

  values.cookingSteps.forEach((step, index) => {
    if (step.stepImage) {
      images.push({
        imageType: "STEP",
        stepNumber: index + 1,
        cloudinaryPublicId: step.stepImage.publicId,
        imageUrl: step.stepImage.imageUrl,
        altText: step.stepImage.altText.trim() || null,
        primary: false,
        sortOrder: sortOrder++,
      });
    }
  });

  const dedupedTags: string[] = [];
  const seenTagLower = new Set<string>();
  for (const tag of values.tags) {
    const cleaned = tag.trim().replace(/\s+/g, " ");
    if (!cleaned) continue;
    const lower = cleaned.toLowerCase();
    if (!seenTagLower.has(lower)) {
      seenTagLower.add(lower);
      dedupedTags.push(cleaned);
    }
  }

  return {
    title: values.title.trim(),
    summary: values.summary.trim() || null,
    description: values.description.trim() || null,
    categoryId: values.categoryId.trim(),
    difficulty: values.difficulty,
    prepTimeMinutes: Number.parseInt(values.prepTimeMinutes.trim(), 10),
    cookTimeMinutes: Number.parseInt(values.cookTimeMinutes.trim(), 10),
    servings: Number.parseInt(values.servings.trim(), 10),
    ingredients,
    cookingSteps,
    images,
    nutrition: buildNutritionPayload(values.nutrition),
    tags: dedupedTags,
  };
}
