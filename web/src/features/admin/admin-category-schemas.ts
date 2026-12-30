import { z } from "zod";
import { containsHtmlMarkup } from "@/features/recipes/recipe-publish-schemas";
import type { AdminCategoryResponse, AdminCategoryUpsertPayload } from "./types";

export const CATEGORY_LIMITS = {
  codeMax: 50,
  nameMax: 100,
  slugMax: 120,
  descriptionMax: 2000,
  imageUrlMax: 2048,
  imagePublicIdMax: 255,
  searchKeywordMax: 100,
} as const;

export const CATEGORY_CODE_REGEX = /^[A-Za-z0-9][A-Za-z0-9_-]*$/;
export const CATEGORY_SLUG_REGEX = /^[a-z0-9]+(-[a-z0-9]+)*$/;

const MULTISPACE_REGEX = /[\s\u00A0]+/g;

export function collapseCategoryWhitespace(value: string): string {
  return value.trim().replace(MULTISPACE_REGEX, " ").trim();
}

/**
 * Mirrors Backend `NormalizationUtils.generateSlug` for preview purposes.
 * Server response `slug` remains authoritative after save.
 */
export function generateCategorySlugPreview(name: string): string {
  const replaced = name.replaceAll("đ", "d").replaceAll("Đ", "D");
  const decomposed = replaced.normalize("NFD").replace(/\p{M}+/gu, "");
  const raw = decomposed
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "");
  if (raw.length <= CATEGORY_LIMITS.slugMax) {
    return raw;
  }
  return raw.slice(0, CATEGORY_LIMITS.slugMax).replace(/-+$/g, "");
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

export const adminCategoryFormSchema = z.object({
  code: z
    .string()
    .transform((val) => val.trim())
    .refine((val) => val.length > 0, {
      message: "Mã danh mục không được để trống.",
    })
    .refine((val) => val.length <= CATEGORY_LIMITS.codeMax, {
      message: `Mã danh mục tối đa ${CATEGORY_LIMITS.codeMax} ký tự.`,
    })
    .refine((val) => CATEGORY_CODE_REGEX.test(val), {
      message:
        "Mã chỉ gồm chữ cái, chữ số, dấu gạch dưới (_) hoặc gạch ngang (-) và phải bắt đầu bằng chữ/số.",
    }),

  name: z
    .string()
    .transform((val) => collapseCategoryWhitespace(val))
    .refine((val) => val.length > 0, {
      message: "Tên danh mục không được để trống.",
    })
    .refine((val) => val.length <= CATEGORY_LIMITS.nameMax, {
      message: `Tên danh mục tối đa ${CATEGORY_LIMITS.nameMax} ký tự.`,
    })
    .refine((val) => !containsHtmlMarkup(val), {
      message: "Tên danh mục không được chứa mã HTML hoặc script.",
    }),

  slug: z
    .string()
    .transform((val) => val.trim().toLowerCase())
    .refine((val) => val.length <= CATEGORY_LIMITS.slugMax, {
      message: `Slug tối đa ${CATEGORY_LIMITS.slugMax} ký tự.`,
    })
    .refine((val) => val === "" || CATEGORY_SLUG_REGEX.test(val), {
      message: "Slug chỉ gồm chữ thường a-z, số 0-9 và dấu gạch ngang (-).",
    }),

  description: z
    .string()
    .refine((val) => val.trim().length <= CATEGORY_LIMITS.descriptionMax, {
      message: `Mô tả tối đa ${CATEGORY_LIMITS.descriptionMax} ký tự.`,
    })
    .refine((val) => !containsHtmlMarkup(val), {
      message: "Mô tả không được chứa mã HTML hoặc script.",
    }),

  sortOrder: z
    .string()
    .transform((val) => val.trim())
    .refine((val) => val === "" || /^\d+$/.test(val), {
      message: "Thứ tự sắp xếp phải là số nguyên không âm (0, 1, 2...).",
    })
    .refine(
      (val) => {
        if (val === "") return true;
        const parsed = Number.parseInt(val, 10);
        return Number.isSafeInteger(parsed) && parsed >= 0;
      },
      {
        message: "Thứ tự sắp xếp phải lớn hơn hoặc bằng 0.",
      },
    ),

  active: z.boolean(),

  imageUrl: z
    .string()
    .transform((val) => val.trim())
    .refine((val) => val.length <= CATEGORY_LIMITS.imageUrlMax, {
      message: `URL ảnh tối đa ${CATEGORY_LIMITS.imageUrlMax} ký tự.`,
    })
    .refine((val) => val === "" || isValidHttpOrHttpsUrl(val), {
      message: "URL ảnh phải sử dụng giao thức http:// hoặc https:// hợp lệ.",
    }),

  imagePublicId: z
    .string()
    .nullable()
    .refine(
      (val) => val === null || val.trim().length <= CATEGORY_LIMITS.imagePublicIdMax,
      {
        message: `Public ID ảnh tối đa ${CATEGORY_LIMITS.imagePublicIdMax} ký tự.`,
      },
    ),
});

export type AdminCategoryFormValues = z.input<typeof adminCategoryFormSchema>;

export function buildCategoryFormDefaults(
  category?: AdminCategoryResponse | null,
): AdminCategoryFormValues {
  if (!category) {
    return {
      code: "",
      name: "",
      slug: "",
      description: "",
      sortOrder: "0",
      active: true,
      imageUrl: "",
      imagePublicId: null,
    };
  }

  return {
    code: category.code,
    name: category.name,
    slug: category.slug ?? "",
    description: category.description ?? "",
    sortOrder: String(category.sortOrder ?? 0),
    active: Boolean(category.active),
    imageUrl: category.imageUrl ?? "",
    imagePublicId: category.imagePublicId ?? null,
  };
}

export function toCategoryUpsertPayload(
  values: z.output<typeof adminCategoryFormSchema>,
): AdminCategoryUpsertPayload {
  const trimmedDescription = values.description.trim();
  const trimmedSlug = values.slug.trim().toLowerCase();
  const trimmedImageUrl = values.imageUrl.trim();
  const trimmedPublicId = values.imagePublicId?.trim() ?? "";

  const parsedSort =
    values.sortOrder.trim() === "" ? 0 : Number.parseInt(values.sortOrder.trim(), 10);

  return {
    code: values.code.trim(),
    name: collapseCategoryWhitespace(values.name),
    slug: trimmedSlug ? trimmedSlug : null,
    description: trimmedDescription ? trimmedDescription : null,
    imageUrl: trimmedImageUrl ? trimmedImageUrl : null,
    imagePublicId: trimmedImageUrl && trimmedPublicId ? trimmedPublicId : null,
    sortOrder: Number.isSafeInteger(parsedSort) && parsedSort >= 0 ? parsedSort : 0,
    active: values.active,
  };
}
