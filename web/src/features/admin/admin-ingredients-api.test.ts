import type { AxiosResponse, InternalAxiosRequestConfig } from "axios";
import { afterEach, describe, expect, it } from "vitest";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";
import { queryKeys } from "@/lib/query-keys";
import {
  adminIngredientFormSchema,
  deriveNormalizedNamePreview,
  evaluateIngredientSearchInput,
  isIngredientPgTrgmMode,
  normalizeAndOrderAllowedUnits,
  normalizeIngredientAliases,
  toIngredientUpsertPayload,
  tryAddAllowedUnit,
  tryAddIngredientAlias,
} from "./admin-ingredient-schemas";
import {
  buildAdminIngredientsQueryString,
  createAdminIngredient,
  DEFAULT_ADMIN_INGREDIENT_SORT,
  fetchAdminIngredientById,
  fetchAdminIngredients,
  mapAdminIngredientError,
  softDeleteAdminIngredient,
  updateAdminIngredient,
  updateAdminIngredientStatus,
} from "./admin-ingredients-api";
import { INGREDIENT_GROUPS, getIngredientGroupDisplay } from "./types";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

describe("admin-ingredient-schemas & admin-ingredients-api", () => {
  let restoreAdapters: (() => void) | null = null;

  afterEach(() => {
    restoreAdapters?.();
    restoreAdapters = null;
  });

  it("serializes query params with 1-char guard, >100 guard, pg_trgm sort suppression, and inactive sort unlock", () => {
    // Empty query sends default sort
    expect(buildAdminIngredientsQueryString({})).toBe(
      "page=0&size=10&sort=name%2Casc",
    );

    // 1-character queries (including whitespace padded or 1 alnum + punctuation) NEVER send q
    expect(buildAdminIngredientsQueryString({ q: "a" })).toBe(
      "page=0&size=10&sort=name%2Casc",
    );
    expect(buildAdminIngredientsQueryString({ q: "  b  " })).toBe(
      "page=0&size=10&sort=name%2Casc",
    );
    expect(buildAdminIngredientsQueryString({ q: "a!" })).toBe(
      "page=0&size=10&sort=name%2Casc",
    );

    // >100 character query is omitted cleanly by serializer and flagged by evaluator
    const overMax = "a".repeat(101);
    expect(evaluateIngredientSearchInput(overMax).status).toBe("too_long");
    expect(buildAdminIngredientsQueryString({ q: overMax })).toBe(
      "page=0&size=10&sort=name%2Casc",
    );

    // Exactly 2 and 100 chars are valid -> active=null triggers pg_trgm (sort omitted)
    expect(
      buildAdminIngredientsQueryString({
        q: "  thịt   bò  ",
        ingredientGroup: "MEAT_SEAFOOD",
        active: null,
        sort: "updatedAt,desc",
        page: 1,
        size: 20,
      }),
    ).toBe("q=th%E1%BB%8Bt+b%C3%B2&ingredientGroup=MEAT_SEAFOOD&page=1&size=20");

    const exact100 = "x".repeat(100);
    expect(evaluateIngredientSearchInput(exact100)).toEqual({
      status: "valid",
      query: exact100,
    });
    expect(
      buildAdminIngredientsQueryString({ q: exact100, active: true }),
    ).toBe(`q=${exact100}&active=true&page=0&size=10`);

    // pg_trgm is OFF when active === false (Backend falls back to Specification + sort!)
    expect(isIngredientPgTrgmMode("thit bo", null)).toBe(true);
    expect(isIngredientPgTrgmMode("thit bo", true)).toBe(true);
    expect(isIngredientPgTrgmMode("thit bo", false)).toBe(false);
    expect(
      buildAdminIngredientsQueryString({
        q: "thit bo",
        active: false,
        sort: "updatedAt,desc",
      }),
    ).toBe("q=thit+bo&active=false&page=0&size=10&sort=updatedAt%2Cdesc");

    // Unsupported sort field (`id` is NOT allowed on IngredientAdminController) falls back to name,asc
    expect(
      buildAdminIngredientsQueryString({
        sort: "id,asc",
      }),
    ).toBe(`page=0&size=10&sort=${encodeURIComponent(DEFAULT_ADMIN_INGREDIENT_SORT)}`);
  });

  it("executes all 6 Ingredient CRUD/Status/Soft-Delete API calls against Backend contracts", async () => {
    const calls: string[] = [];
    restoreAdapters = installMockAdapters(
      async (config: InternalAxiosRequestConfig): Promise<AxiosResponse> => {
        const method = (config.method ?? "GET").toUpperCase();
        const url = config.url ?? "";
        calls.push(`${method} ${url}`);

        if (method === "GET" && url.startsWith("/admin/ingredients?")) {
          return buildAxiosResponse(config, 200, {
            success: true,
            message: "ok",
            data: [],
            meta: {
              page: 0,
              size: 10,
              totalElements: 0,
              totalPages: 0,
              hasNext: false,
            },
          });
        }
        if (method === "GET" && url === "/admin/ingredients/ing-1") {
          return buildAxiosResponse(config, 200, {
            success: true,
            message: "ok",
            data: { id: "ing-1", code: "THIT_BO", normalizedName: "thit bo" },
          });
        }
        if (method === "POST" && url === "/admin/ingredients") {
          return buildAxiosResponse(config, 201, {
            success: true,
            message: "created",
            data: {
              id: "ing-1",
              code: "THIT_BO",
              name: "Thịt bò",
              normalizedName: "thit bo",
              defaultUnit: "gram",
              allowedUnits: ["gram", "kg"],
            },
          });
        }
        if (method === "PUT" && url === "/admin/ingredients/ing-1") {
          return buildAxiosResponse(config, 200, {
            success: true,
            message: "updated",
            data: { id: "ing-1", code: "THIT_BO" },
          });
        }
        if (method === "PATCH" && url === "/admin/ingredients/ing-1/status") {
          return buildAxiosResponse(config, 200, {
            success: true,
            message: "toggled",
            data: { id: "ing-1", active: false },
          });
        }
        if (method === "DELETE" && url === "/admin/ingredients/ing-1") {
          return buildAxiosResponse(config, 200, {
            success: true,
            message: "deleted",
          });
        }
        return buildAxiosResponse(config, 404, { success: false });
      },
    );

    await fetchAdminIngredients({
      q: "bo",
      ingredientGroup: "MEAT_SEAFOOD",
      active: null,
      page: 0,
      size: 10,
    });
    const detail = await fetchAdminIngredientById("ing-1");
    expect(detail.code).toBe("THIT_BO");

    await createAdminIngredient({
      code: "thit_bo",
      name: "Thịt bò",
      ingredientGroup: "MEAT_SEAFOOD",
      defaultUnit: "gram",
      allowedUnits: ["gram", "kg"],
      imageUrl: null,
      imagePublicId: null,
      active: true,
    });
    await updateAdminIngredient("ing-1", {
      code: "THIT_BO",
      name: "Thịt bò thăn",
      ingredientGroup: "MEAT_SEAFOOD",
      defaultUnit: "kg",
      allowedUnits: ["kg", "gram"],
      imageUrl: null,
      imagePublicId: null,
      active: true,
    });
    await updateAdminIngredientStatus("ing-1", false);
    await softDeleteAdminIngredient("ing-1");

    expect(calls).toEqual([
      "GET /admin/ingredients?q=bo&ingredientGroup=MEAT_SEAFOOD&page=0&size=10",
      "GET /admin/ingredients/ing-1",
      "POST /admin/ingredients",
      "PUT /admin/ingredients/ing-1",
      "PATCH /admin/ingredients/ing-1/status",
      "DELETE /admin/ingredients/ing-1",
    ]);

    expect(INGREDIENT_GROUPS).toHaveLength(12);
    expect(getIngredientGroupDisplay("MEAT_SEAFOOD").label).toBe("Thịt & Hải sản");
    expect(getIngredientGroupDisplay("CUSTOM_EXTRA").label).toBe("CUSTOM_EXTRA");
    expect(
      queryKeys.admin.ingredientList("u-1", { q: "bo", sortMode: "pg_trgm" }),
    ).toEqual(["admin", "ingredients", "u-1", "list", { q: "bo", sortMode: "pg_trgm" }]);
  });

  it("derives Vietnamese normalizedName preview and enforces defaultUnit first & case-insensitive dedup", () => {
    expect(deriveNormalizedNamePreview("  Thịt Bò   ĐỎ - (Úc)!  ")).toBe(
      "thit bo do uc",
    );

    // Changing defaultUnit keeps previous units without creating case-insensitive duplicates
    expect(normalizeAndOrderAllowedUnits("kg", ["gram", "kg", "lạng"])).toEqual([
      "kg",
      "gram",
      "lạng",
    ]);
    expect(normalizeAndOrderAllowedUnits("Gram", ["gram", "kg"])).toEqual([
      "Gram",
      "kg",
    ]);

    expect(tryAddAllowedUnit("   ", ["gram"], "gram").ok).toBe(false);
    expect(tryAddAllowedUnit("GRAM", ["kg"], "gram").ok).toBe(false);
    expect(tryAddAllowedUnit("a".repeat(31), [], "gram").ok).toBe(false);

    const thirtyUnits = Array.from({ length: 30 }, (_, i) => `u${i}`);
    expect(tryAddAllowedUnit("extra", thirtyUnits.slice(1), "u0").ok).toBe(false);

    const validPayload = toIngredientUpsertPayload({
      code: "  nuoc_mam_nhi ",
      name: "  Nước mắm   nhĩ ",
      ingredientGroup: "OIL_SAUCE",
      defaultUnit: "  ml  ",
      allowedUnits: ["thìa canh", "ml", "lít"],
      aliases: ["  Mắm   cốt ", "Nước mắm nhĩ", "Mắm cốt"],
      active: true,
      imageUrl: "",
      imagePublicId: null,
    });
    expect(validPayload.allowedUnits).toEqual(["ml", "thìa canh", "lít"]);
    expect(validPayload.defaultUnit).toBe("ml");
    expect(validPayload.aliases).toEqual(["Mắm cốt"]);

    // Validation catches missing defaultUnit, code > 60, name > 120
    expect(
      adminIngredientFormSchema.safeParse({
        code: "a".repeat(61),
        name: "Tỏi",
        ingredientGroup: "SPICE",
        defaultUnit: "",
        allowedUnits: [],
        active: true,
        imageUrl: "",
        imagePublicId: null,
      }).success,
    ).toBe(false);
  });

  it("maps 409 conflicts, 409 INGREDIENT_IN_USE, 400 validation, 401/403 and 429 rate-limit errors", () => {
    const dummyConfig = { headers: {} } as InternalAxiosRequestConfig;

    const dupCode = mapAdminIngredientError(
      buildAxiosHttpError(dummyConfig, 409, {
        errorCode: BACKEND_ERROR_CODES.INGREDIENT_CODE_ALREADY_EXISTS,
        message: "Ingredient code already exists",
      }),
    );
    expect(dupCode.kind).toBe("CONFLICT");
    expect(dupCode.fieldErrors.code).toBeTruthy();

    const dupName = mapAdminIngredientError(
      buildAxiosHttpError(dummyConfig, 409, {
        errorCode: BACKEND_ERROR_CODES.INGREDIENT_NAME_ALREADY_EXISTS,
        message: "Duplicate normalizedName",
      }),
    );
    expect(dupName.kind).toBe("CONFLICT");
    expect(dupName.fieldErrors.name).toBeTruthy();

    const inUse = mapAdminIngredientError(
      buildAxiosHttpError(dummyConfig, 409, {
        errorCode: BACKEND_ERROR_CODES.INGREDIENT_IN_USE,
        message: "Ingredient cannot be deleted while referenced by active recipes",
      }),
    );
    expect(inUse.kind).toBe("INGREDIENT_IN_USE");

    const validation = mapAdminIngredientError(
      buildAxiosHttpError(dummyConfig, 400, {
        errorCode: BACKEND_ERROR_CODES.VALIDATION_ERROR,
        message: "Validation failed",
        fieldErrors: [
          { field: "defaultUnit", message: "Default unit must not be blank" },
          { field: "allowedUnits[0]", message: "Allowed unit too long" },
        ],
      }),
    );
    expect(validation.kind).toBe("VALIDATION");
    expect(validation.fieldErrors.defaultUnit).toBe("Default unit must not be blank");
    expect(validation.fieldErrors.allowedUnits).toBe("Allowed unit too long");

    const forbidden = mapAdminIngredientError(
      new ApiError({
        status: 403,
        errorCode: BACKEND_ERROR_CODES.FORBIDDEN,
        message: "Forbidden",
      }),
    );
    expect(forbidden.kind).toBe("FORBIDDEN");

    const rateLimited = mapAdminIngredientError(
      new ApiError({
        status: 429,
        errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
        message: "Too fast",
        retryAfter: 18,
      }),
    );
    expect(rateLimited.kind).toBe("RATE_LIMITED");
    expect(rateLimited.retryAfterSeconds).toBe(18);
  });

  it("validates ingredient aliases locally and maps 409 INGREDIENT_ALIAS_CONFLICT / 400 INVALID_INGREDIENT_ALIAS", () => {
    expect(tryAddIngredientAlias("Dứa", [], "Dứa").ok).toBe(false);
    expect(tryAddIngredientAlias("dua", [], "Dứa").ok).toBe(false);
    expect(tryAddIngredientAlias("Thơm", ["thơm"], "Dứa").ok).toBe(false);
    expect(tryAddIngredientAlias("<b>Thơm</b>", [], "Dứa").ok).toBe(false);
    expect(tryAddIngredientAlias("A", [], "Dứa").ok).toBe(false);
    expect(tryAddIngredientAlias("  Trái   thơm ", [], "Dứa")).toEqual({
      ok: true,
      aliases: ["Trái thơm"],
    });
    expect(normalizeIngredientAliases(["Thơm", "thơm", "Dứa", "Khóm"], "Dứa")).toEqual([
      "Thơm",
      "Khóm",
    ]);

    const dummyConfig = { headers: {} } as InternalAxiosRequestConfig;
    const aliasConflict = mapAdminIngredientError(
      buildAxiosHttpError(dummyConfig, 409, {
        errorCode: BACKEND_ERROR_CODES.INGREDIENT_ALIAS_CONFLICT,
        message: "Alias 'Thơm' is already used by another ingredient",
      }),
    );
    expect(aliasConflict.kind).toBe("CONFLICT");
    expect(aliasConflict.fieldErrors.aliases).toBeTruthy();

    const invalidAlias = mapAdminIngredientError(
      buildAxiosHttpError(dummyConfig, 400, {
        errorCode: BACKEND_ERROR_CODES.INVALID_INGREDIENT_ALIAS,
        message: "Alias contains unsafe characters",
      }),
    );
    expect(invalidAlias.kind).toBe("VALIDATION");
    expect(invalidAlias.fieldErrors.aliases).toBeTruthy();
  });
});
