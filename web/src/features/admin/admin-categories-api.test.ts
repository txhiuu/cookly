import { describe, expect, it } from "vitest";
import {
  buildAdminCategoriesQueryString,
  mapAdminCategoryError,
  sanitizeCategorySearchKeyword,
} from "./admin-categories-api";
import {
  adminCategoryFormSchema,
  generateCategorySlugPreview,
  toCategoryUpsertPayload,
} from "./admin-category-schemas";
import { ApiError } from "@/lib/errors";
import {
  MAX_MEDIA_FILE_SIZE_BYTES,
  uploadCategoryImageToStaging,
} from "@/features/media/media-api";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

function makeFakeImageFile(
  name: string,
  type: string,
  bytes: Uint8Array,
  sizeOverride?: number,
): File {
  const file = new File([bytes.slice().buffer], name, { type });
  if (typeof sizeOverride === "number") {
    Object.defineProperty(file, "size", { value: sizeOverride });
  }
  return file;
}

const PNG_MAGIC = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
const JPEG_MAGIC = new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10]);

describe("WP04-D2A Category API, Schemas & Media Contracts", () => {
  it("serializes list queries safely with whitespace trim, 100-char limit, active filter, and repeated whitelist sort without brackets", () => {
    const defaultQs = buildAdminCategoriesQueryString({});
    expect(defaultQs).toContain("page=0");
    expect(defaultQs).toContain("size=10");
    expect(defaultQs).toContain("sort=sortOrder%2Casc&sort=name%2Casc");
    expect(defaultQs).not.toContain("sort%5B");
    expect(defaultQs).not.toContain("active=");

    const filteredQs = buildAdminCategoriesQueryString({
      q: "   Món   nước   ",
      active: false,
      page: 2,
      size: 50,
      sort: "updatedAt,desc",
    });
    expect(filteredQs).toBe(
      "q=M%C3%B3n+n%C6%B0%E1%BB%9Bc&active=false&page=2&size=50&sort=updatedAt%2Cdesc",
    );

    // Invalid sort field falls back to default sort cleanly
    const unsafeSortQs = buildAdminCategoriesQueryString({
      sort: "maliciousField,desc",
    });
    expect(unsafeSortQs).toContain("sort=sortOrder%2Casc&sort=name%2Casc");
    expect(unsafeSortQs).not.toContain("maliciousField");

    // 100-char truncation on search keyword
    const longKeyword = "a".repeat(140);
    expect(sanitizeCategorySearchKeyword(longKeyword).length).toBe(100);
  });

  it("generates accurate Vietnamese kebab-case slug preview matching Backend NormalizationUtils", () => {
    expect(generateCategorySlugPreview("Phở Bò & Bún Chả Đặc Sản")).toBe(
      "pho-bo-bun-cha-dac-san",
    );
    expect(generateCategorySlugPreview("  Đồ uống   lạnh! 2026 ")).toBe(
      "do-uong-lanh-2026",
    );
  });

  it("validates Category form schema rules matching Backend CreateCategoryRequest/UpdateCategoryRequest", () => {
    // Valid minimal payload with omitted slug
    const validParsed = adminCategoryFormSchema.safeParse({
      code: " mon_nuoc-1 ",
      name: "  Món   nước truyền thống  ",
      slug: "",
      description: "Mô tả hợp lệ",
      sortOrder: "3",
      active: true,
      imageUrl: "",
      imagePublicId: null,
    });
    expect(validParsed.success).toBe(true);
    if (validParsed.success) {
      expect(toCategoryUpsertPayload(validParsed.data)).toEqual({
        code: "mon_nuoc-1",
        name: "Món nước truyền thống",
        slug: null,
        description: "Mô tả hợp lệ",
        imageUrl: null,
        imagePublicId: null,
        sortOrder: 3,
        active: true,
      });
    }

    // Rejects invalid code characters, HTML markup, negative sortOrder, > 2000 description
    const invalidParsed = adminCategoryFormSchema.safeParse({
      code: "_BAD CODE!",
      name: "<script>alert(1)</script>",
      slug: "Bad Slug",
      description: "x".repeat(2001),
      sortOrder: "-1",
      active: true,
      imageUrl: "javascript:alert(1)",
      imagePublicId: null,
    });
    expect(invalidParsed.success).toBe(false);
    if (!invalidParsed.success) {
      const fields = invalidParsed.error.issues.map((i) => i.path[0]);
      expect(fields).toContain("code");
      expect(fields).toContain("name");
      expect(fields).toContain("slug");
      expect(fields).toContain("description");
      expect(fields).toContain("sortOrder");
      expect(fields).toContain("imageUrl");
    }
  });

  it("maps 409 conflicts, 409 CATEGORY_IN_USE, bean validation fieldErrors, INVALID_TEXT_INPUT, and 401/403 cleanly", () => {
    const codeConflict = mapAdminCategoryError(
      buildAxiosHttpError({ headers: {} } as never, 409, {
        status: 409,
        errorCode: "CATEGORY_CODE_ALREADY_EXISTS",
        message: "Category code already exists",
      }),
    );
    expect(codeConflict.kind).toBe("CONFLICT");
    expect(codeConflict.fieldErrors.code).toBeTruthy();

    const nameConflict = mapAdminCategoryError(
      new ApiError({
        status: 409,
        errorCode: "CATEGORY_NAME_ALREADY_EXISTS",
        message: "Category name already exists",
      }),
    );
    expect(nameConflict.fieldErrors.name).toBeTruthy();

    const slugConflict = mapAdminCategoryError(
      new ApiError({
        status: 409,
        errorCode: "CATEGORY_SLUG_ALREADY_EXISTS",
        message: "Category slug already exists",
      }),
    );
    expect(slugConflict.fieldErrors.slug).toBeTruthy();

    const inUse = mapAdminCategoryError(
      new ApiError({
        status: 409,
        errorCode: "CATEGORY_IN_USE",
        message: "Category cannot be deleted while referenced by active recipes",
      }),
    );
    expect(inUse.kind).toBe("CATEGORY_IN_USE");

    const beanErrors = mapAdminCategoryError(
      new ApiError({
        status: 400,
        errorCode: "VALIDATION_ERROR",
        message: "Request validation failed",
        fieldErrors: [
          { field: "code", message: "Bad code" },
          { field: "sortOrder", message: "Must be >= 0" },
        ],
      }),
    );
    expect(beanErrors.fieldErrors).toEqual({
      code: "Bad code",
      sortOrder: "Must be >= 0",
    });

    const htmlErr = mapAdminCategoryError(
      new ApiError({
        status: 400,
        errorCode: "INVALID_TEXT_INPUT",
        message: "description must not contain HTML markup or script directives",
      }),
    );
    expect(htmlErr.fieldErrors.description).toBeTruthy();

    const forbidden = mapAdminCategoryError(
      new ApiError({ status: 403, errorCode: "FORBIDDEN", message: "Denied" }),
    );
    expect(forbidden.kind).toBe("FORBIDDEN");
  });

  it("uploads CATEGORY_IMAGE safely and enforces 5 MB size boundary and allowed raster types", async () => {
    const oversizedFile = makeFakeImageFile(
      "huge.png",
      "image/png",
      PNG_MAGIC,
      MAX_MEDIA_FILE_SIZE_BYTES + 1,
    );
    await expect(uploadCategoryImageToStaging(oversizedFile)).rejects.toMatchObject({
      errorCode: "CLIENT_MEDIA_VALIDATION_FAILED",
    });

    const svgFile = makeFakeImageFile(
      "icon.svg",
      "image/svg+xml",
      new TextEncoder().encode("<svg></svg>"),
    );
    await expect(uploadCategoryImageToStaging(svgFile)).rejects.toMatchObject({
      errorCode: "CLIENT_MEDIA_VALIDATION_FAILED",
    });

    let capturedScope: FormDataEntryValue | null = null;
    const restore = installMockAdapters((config) => {
      if (config.url === "/media/images" && config.method?.toLowerCase() === "post") {
        capturedScope = (config.data as FormData).get("scope");
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            assetId: "11111111-1111-4111-8111-111111111111",
            publicId: "cookly/dev/categories/cat_01",
            imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/cat_01.jpg",
            format: "jpg",
            width: 800,
            height: 600,
            bytes: MAX_MEDIA_FILE_SIZE_BYTES,
            scope: "CATEGORY_IMAGE",
            status: "STAGED",
            stagedExpiresAt: "2026-12-28T00:00:00Z",
          },
        });
      }
      throw new Error(`Unexpected call: ${config.url}`);
    });

    try {
      const boundaryValid = makeFakeImageFile(
        "exact-5mb.jpg",
        "image/jpeg",
        JPEG_MAGIC,
        MAX_MEDIA_FILE_SIZE_BYTES,
      );
      const result = await uploadCategoryImageToStaging(boundaryValid);
      expect(capturedScope).toBe("CATEGORY_IMAGE");
      expect(result.status).toBe("STAGED");
      expect(result.publicId).toBe("cookly/dev/categories/cat_01");
    } finally {
      restore();
    }
  });
});
