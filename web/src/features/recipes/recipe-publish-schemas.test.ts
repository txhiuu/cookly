import { afterEach, describe, expect, it } from "vitest";
import {
  discardStagedRecipeImage,
  isTrustedUploadedImageUrl,
  MAX_MEDIA_FILE_SIZE_BYTES,
  uploadRecipeImageToStaging,
  validateMediaFileBeforeUpload,
} from "@/features/media/media-api";
import {
  createRecipeDraft,
  isAmbiguousCreateOutcomeError,
  isPreDispatchCreateAbortError,
  mapRecipePublishApiError,
} from "./recipe-publish-api";
import { apiClient } from "@/lib/api-client";
import {
  buildAxiosHttpError,
  buildAxiosNetworkError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import { ApiError } from "@/lib/errors";
import {
  buildCreateRecipeRequestPayload,
  createRecipePublishSchema,
  generateTagSlugPreview,
  normalizeVietnameseSearchKey,
  type RecipePublishFormValues,
} from "./recipe-publish-schemas";

function buildValidValues(
  overrides: Partial<RecipePublishFormValues> = {},
): RecipePublishFormValues {
  return {
    title: "Phở bò Hà Nội",
    summary: "Nước dùng trong ngọt xương ống.",
    description: "Món ăn sáng truyền thống Việt Nam.",
    categoryId: "11111111-1111-1111-1111-111111111111",
    difficulty: "MEDIUM",
    servings: "4",
    prepTimeMinutes: "30",
    cookTimeMinutes: "180",
    ingredients: [
      {
        localId: "ing-1",
        ingredientId: "22222222-2222-2222-2222-222222222222",
        ingredientCode: "THIT_BO",
        ingredientName: "Thịt bò thăn",
        allowedUnits: ["g", "kg"],
        defaultUnit: "g",
        groupName: "Nhân phở",
        quantity: "400",
        unit: "g",
        preparationNote: "Thái lát mỏng",
        optional: false,
      },
      {
        localId: "ing-2",
        ingredientId: null,
        ingredientCode: null,
        ingredientName: "Quế hồi nướng",
        allowedUnits: [],
        defaultUnit: null,
        groupName: "Nước dùng",
        quantity: "2",
        unit: "nhánh",
        preparationNote: "Rang thơm",
        optional: true,
      },
    ],
    cookingSteps: [
      {
        localId: "step-1",
        title: "Ninh xương bò",
        instruction: "Hầm xương ống ở lửa nhỏ trong 3 giờ và hớt bọt.",
        durationMinutes: "180",
        tip: "Thêm hành gừng nướng để nước thơm hơn.",
        stepImage: {
          localId: "img-s1",
          assetId: "33333333-3333-3333-3333-333333333333",
          publicId: "cookly/dev/recipes/step-1",
          imageUrl:
            "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/step-1.jpg",
          altText: "Nồi nước dùng phở",
          format: "jpg",
          width: 1200,
          height: 800,
          bytes: 180_000,
          scope: "RECIPE_IMAGE",
        },
      },
    ],
    coverImage: {
      localId: "img-cover",
      assetId: "44444444-4444-4444-4444-444444444444",
      publicId: "cookly/dev/recipes/cover",
      imageUrl:
        "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/cover.webp",
      altText: "Tô phở bò nóng hổi",
      format: "webp",
      width: 1280,
      height: 960,
      bytes: 210_000,
      scope: "RECIPE_IMAGE",
    },
    galleryImages: [],
    tags: ["Món sáng", "Truyền thống"],
    nutrition: {
      calories: "520",
      proteinG: "32.5",
      carbsG: "58",
      fatG: "14.25",
      fiberG: "",
      sugarG: "",
      sodiumMg: "",
      servingUnit: "1 tô",
    },
    ...overrides,
  };
}

describe("WP03-G Recipe Publishing Schemas, DTO Mapping & Media Validation", () => {
  let restoreAdapter: (() => void) | null = null;

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  it("validates DRAFT vs SUBMIT_REVIEW completeness, HTML stripping, duplicates, tags, and untrusted image URLs", () => {
    const emptyDraft = buildValidValues({ ingredients: [], cookingSteps: [] });
    expect(
      createRecipePublishSchema("DRAFT").safeParse(emptyDraft).success,
    ).toBe(true);
    expect(
      createRecipePublishSchema("SUBMIT_REVIEW").safeParse(emptyDraft).success,
    ).toBe(false);

    const htmlTitle = buildValidValues({ title: "<script>alert(1)</script>" });
    expect(
      createRecipePublishSchema("DRAFT").safeParse(htmlTitle).success,
    ).toBe(false);

    // Vietnamese diacritic-folded duplicate free-text ingredients
    const dupIngredients = buildValidValues({
      ingredients: [
        {
          localId: "a",
          ingredientId: null,
          ingredientCode: null,
          ingredientName: "Hành tím",
          allowedUnits: [],
          defaultUnit: null,
          groupName: "",
          quantity: "2",
          unit: "củ",
          preparationNote: "",
          optional: false,
        },
        {
          localId: "b",
          ingredientId: null,
          ingredientCode: null,
          ingredientName: "hanh tim",
          allowedUnits: [],
          defaultUnit: null,
          groupName: "",
          quantity: "1",
          unit: "củ",
          preparationNote: "",
          optional: false,
        },
      ],
    });
    expect(normalizeVietnameseSearchKey("Đường phèn")).toBe("duong phen");
    expect(
      createRecipePublishSchema("SUBMIT_REVIEW").safeParse(dupIngredients)
        .success,
    ).toBe(false);

    // Catalog ingredient with unsupported unit
    const badUnit = buildValidValues();
    badUnit.ingredients[0].unit = "cây";
    expect(
      createRecipePublishSchema("SUBMIT_REVIEW").safeParse(badUnit).success,
    ).toBe(false);

    // Tag slug collision & exact case-insensitive deduplication
    expect(generateTagSlugPreview("Đồ chay")).toBe("do-chay");
    const sameTagCase = buildValidValues({ tags: ["Món chay", "món chay"] });
    const dedupCheck = createRecipePublishSchema("SUBMIT_REVIEW").safeParse(
      sameTagCase,
    );
    expect(dedupCheck.success).toBe(true); // Exact case-insensitive deduped in builder

    const slugConflict = buildValidValues({ tags: ["Món chay", "mon chay"] });
    expect(
      createRecipePublishSchema("SUBMIT_REVIEW").safeParse(slugConflict)
        .success,
    ).toBe(false);

    // Untrusted non-Cloudinary URL rejected
    const untrustedCover = buildValidValues();
    untrustedCover.coverImage!.imageUrl = "https://evil.example/fake.jpg";
    expect(
      createRecipePublishSchema("SUBMIT_REVIEW").safeParse(untrustedCover)
        .success,
    ).toBe(false);
    expect(isTrustedUploadedImageUrl("https://res.cloudinary.com/demo/a.jpg")).toBe(true);
    expect(isTrustedUploadedImageUrl("https://evil.example/a.jpg")).toBe(false);
  });

  it("maps validated form state cleanly into Backend CreateRecipeRequest DTO", () => {
    const values = buildValidValues();
    const payload = buildCreateRecipeRequestPayload(values);

    expect(payload.title).toBe("Phở bò Hà Nội");
    expect(payload.servings).toBe(4);
    expect(payload.ingredients).toHaveLength(2);
    expect(payload.ingredients[0]).toMatchObject({
      ingredientId: "22222222-2222-2222-2222-222222222222",
      quantity: 400,
      unit: "g",
      sortOrder: 0,
    });
    expect(payload.cookingSteps).toEqual([
      {
        stepNumber: 1,
        title: "Ninh xương bò",
        instruction: "Hầm xương ống ở lửa nhỏ trong 3 giờ và hớt bọt.",
        durationSeconds: 10800,
        tip: "Thêm hành gừng nướng để nước thơm hơn.",
      },
    ]);
    expect(payload.images).toEqual([
      {
        imageType: "COVER",
        stepNumber: null,
        cloudinaryPublicId: "cookly/dev/recipes/cover",
        imageUrl:
          "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/cover.webp",
        altText: "Tô phở bò nóng hổi",
        primary: true,
        sortOrder: 0,
      },
      {
        imageType: "STEP",
        stepNumber: 1,
        cloudinaryPublicId: "cookly/dev/recipes/step-1",
        imageUrl:
          "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/step-1.jpg",
        altText: "Nồi nước dùng phở",
        primary: false,
        sortOrder: 1,
      },
    ]);
    expect(payload.nutrition).toEqual({
      calories: 520,
      proteinG: 32.5,
      carbsG: 58,
      fatG: 14.25,
      fiberG: null,
      sugarG: null,
      sodiumMg: null,
      servingUnit: "1 tô",
    });
  });

  it("enforces file size, extension, magic bytes, animated WebP rejection, and stages/discards media safely", async () => {
    const emptyFile = new File([], "empty.jpg", { type: "image/jpeg" });
    expect((await validateMediaFileBeforeUpload(emptyFile)).ok).toBe(false);

    const badExt = new File([new Uint8Array([0xff, 0xd8, 0xff, 0xe0])], "bad.svg", {
      type: "image/svg+xml",
    });
    expect((await validateMediaFileBeforeUpload(badExt)).ok).toBe(false);

    const spoofedBytes = new File(
      [new TextEncoder().encode("not-really-a-jpeg-file")],
      "fake.jpg",
      { type: "image/jpeg" },
    );
    const spoofRes = await validateMediaFileBeforeUpload(spoofedBytes);
    expect(spoofRes.ok).toBe(false);
    expect(spoofRes.errorMessage).toContain("không phải ảnh JPEG");

    // RIFF....WEBP + VP8X animation flag
    const animatedWebpBytes = new Uint8Array(32);
    animatedWebpBytes.set([0x52, 0x49, 0x46, 0x46], 0);
    animatedWebpBytes.set([0x57, 0x45, 0x42, 0x50], 8);
    animatedWebpBytes.set([0x56, 0x50, 0x38, 0x58], 12);
    animatedWebpBytes[20] = 0x02;
    const animWebpFile = new File([animatedWebpBytes], "anim.webp", {
      type: "image/webp",
    });
    const animRes = await validateMediaFileBeforeUpload(animWebpFile);
    expect(animRes.ok).toBe(false);
    expect(animRes.errorMessage).toContain("WebP động");

    // Oversized valid header check (> 5 MB)
    const oversized = new File(
      [new Uint8Array(MAX_MEDIA_FILE_SIZE_BYTES + 1)],
      "big.png",
      { type: "image/png" },
    );
    expect((await validateMediaFileBeforeUpload(oversized)).ok).toBe(false);

    // Valid PNG magic header + staged upload & discard lifecycle
    const pngBytes = new Uint8Array([
      0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d,
    ]);
    const validPng = new File([pngBytes], "dish.png", { type: "image/png" });
    expect((await validateMediaFileBeforeUpload(validPng)).ok).toBe(true);

    const deletedIds: string[] = [];
    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/media/images") {
        expect(config.data).toBeInstanceOf(FormData);
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            assetId: "55555555-5555-5555-5555-555555555555",
            publicId: "cookly/dev/recipes/uploaded-png",
            imageUrl:
              "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/uploaded-png.png",
            format: "png",
            width: 800,
            height: 600,
            bytes: pngBytes.length,
            scope: "RECIPE_IMAGE",
            status: "STAGED",
            stagedExpiresAt: "2026-12-27T12:00:00Z",
          },
        });
      }
      if (config.url?.startsWith("/media/images/staged/")) {
        deletedIds.push(config.url);
        return buildAxiosResponse(config, 200, { success: true, data: null });
      }
      throw buildAxiosHttpError(config, 404, { errorCode: "RESOURCE_NOT_FOUND" });
    });

    const staged = await uploadRecipeImageToStaging(validPng);
    expect(staged.status).toBe("STAGED");
    await discardStagedRecipeImage(staged.assetId);
    expect(deletedIds).toEqual([
      "/media/images/staged/55555555-5555-5555-5555-555555555555",
    ]);

    await expect(discardStagedRecipeImage("not-a-uuid")).rejects.toThrow();
  });

  it("classifies 5xx, 408, network/reset/timeouts, non-contract 4xx, and post-dispatch cancellation as UNKNOWN while accepting verified Backend 4xx rejections and pre-dispatch aborts", async () => {
    const dummyConfig = { headers: {} } as never;
    const timeoutErr = Object.assign(
      buildAxiosNetworkError(dummyConfig, "timeout of 10000ms exceeded"),
      { code: "ECONNABORTED" },
    );
    const etimedoutErr = Object.assign(
      buildAxiosNetworkError(dummyConfig, "connect ETIMEDOUT"),
      { code: "ETIMEDOUT" },
    );
    const resetErr = Object.assign(
      buildAxiosNetworkError(dummyConfig, "read ECONNRESET"),
      { code: "ECONNRESET" },
    );
    const networkErr = buildAxiosNetworkError(dummyConfig, "Network Error");

    expect(isAmbiguousCreateOutcomeError(timeoutErr)).toBe(true);
    expect(isAmbiguousCreateOutcomeError(etimedoutErr)).toBe(true);
    expect(isAmbiguousCreateOutcomeError(resetErr)).toBe(true);
    expect(isAmbiguousCreateOutcomeError(networkErr)).toBe(true);
    expect(
      isAmbiguousCreateOutcomeError(
        new ApiError({
          status: 0,
          errorCode: "NETWORK_ERROR",
          message: "Network Error",
          isNetworkError: true,
        }),
      ),
    ).toBe(true);

    // Every 5xx (500, 502, 503, 504) and 408 cannot prove transaction rollback -> UNKNOWN.
    for (const [status, code] of [
      [500, "INTERNAL_SERVER_ERROR"],
      [502, "BAD_GATEWAY"],
      [503, "SERVICE_UNAVAILABLE"],
      [504, "GATEWAY_TIMEOUT"],
      [408, "REQUEST_TIMEOUT"],
    ] as const) {
      expect(
        isAmbiguousCreateOutcomeError(
          buildAxiosHttpError(dummyConfig, status, {
            errorCode: code,
            message: "Server or gateway failure",
          }),
        ),
      ).toBe(true);
    }

    // Proxy HTML 403 / empty 429 without Backend JSON errorCode contract -> UNKNOWN.
    expect(
      isAmbiguousCreateOutcomeError(
        buildAxiosHttpError(dummyConfig, 403, "<html>Blocked by WAF</html>"),
      ),
    ).toBe(true);
    expect(
      isAmbiguousCreateOutcomeError(
        buildAxiosHttpError(dummyConfig, 429, {}),
      ),
    ).toBe(true);
    // Unrecognized 4xx errorCode not in Backend contract allowlist -> UNKNOWN.
    expect(
      isAmbiguousCreateOutcomeError(
        buildAxiosHttpError(dummyConfig, 400, {
          errorCode: "SOME_UNVERIFIED_PROXY_ERROR",
          message: "Unknown",
        }),
      ),
    ).toBe(true);

    // Only verified Backend 4xx rejections (with structured errorCode) are definitive:
    for (const [status, code] of [
      [400, "VALIDATION_ERROR"],
      [400, "INVALID_REQUEST_BODY"],
      [401, "INVALID_ACCESS_TOKEN"],
      [403, "CSRF_TOKEN_INVALID"],
      [403, "FORBIDDEN"],
      [403, "ACCOUNT_LOCKED"],
      [404, "RESOURCE_NOT_FOUND"],
      [409, "TAG_SLUG_CONFLICT"],
      [409, "DATA_INTEGRITY_VIOLATION"],
      [422, "RECIPE_INCOMPLETE"],
      [429, "RATE_LIMIT_EXCEEDED"],
    ] as const) {
      expect(
        isAmbiguousCreateOutcomeError(
          buildAxiosHttpError(dummyConfig, status, {
            errorCode: code,
            message: "Verified Backend rejection",
          }),
        ),
      ).toBe(false);
    }

    // Raw ERR_CANCELED without proof of pre-dispatch non-sending defaults fail-closed -> UNKNOWN.
    const rawCanceledWithoutProof = Object.assign(
      buildAxiosNetworkError(dummyConfig, "canceled"),
      { code: "ERR_CANCELED" },
    );
    expect(isAmbiguousCreateOutcomeError(rawCanceledWithoutProof)).toBe(true);
    expect(isPreDispatchCreateAbortError(rawCanceledWithoutProof)).toBe(false);

    const samplePayload = {
      title: "Phở bò",
      summary: null,
      description: null,
      categoryId: "11111111-1111-1111-1111-111111111111",
      difficulty: "EASY" as const,
      prepTimeMinutes: 10,
      cookTimeMinutes: 20,
      servings: 2,
      ingredients: [],
      cookingSteps: [],
      images: [],
      nutrition: null,
      tags: [],
    };

    // Real createRecipeDraft cancellation BEFORE dispatch (already-aborted signal) -> proven not dispatched!
    let adapterCalls = 0;
    restoreAdapter = installMockAdapters((config) => {
      adapterCalls += 1;
      return buildAxiosResponse(config, 201, { success: true, data: {} });
    });
    const preController = new AbortController();
    preController.abort();
    await expect(
      createRecipeDraft(samplePayload, { signal: preController.signal }),
    ).rejects.toSatisfy((err: ApiError) => {
      expect(err.isAborted).toBe(true);
      expect(err.wasDispatched).toBe(false);
      expect(isPreDispatchCreateAbortError(err)).toBe(true);
      expect(isAmbiguousCreateOutcomeError(err)).toBe(false);
      return true;
    });
    expect(adapterCalls).toBe(0);

    // Real createRecipeDraft cancellation inside request interceptor BEFORE adapter runs -> proven not dispatched!
    const interceptorController = new AbortController();
    const interceptorId = apiClient.interceptors.request.use((cfg) => {
      interceptorController.abort();
      return cfg;
    });
    try {
      await expect(
        createRecipeDraft(samplePayload, {
          signal: interceptorController.signal,
        }),
      ).rejects.toSatisfy((err: ApiError) => {
        expect(err.isAborted).toBe(true);
        expect(err.wasDispatched).toBe(false);
        expect(isPreDispatchCreateAbortError(err)).toBe(true);
        expect(isAmbiguousCreateOutcomeError(err)).toBe(false);
        return true;
      });
      expect(adapterCalls).toBe(0);
    } finally {
      apiClient.interceptors.request.eject(interceptorId);
    }
    restoreAdapter();

    // Real createRecipeDraft cancellation AFTER adapter started dispatching -> UNKNOWN_CREATE_OUTCOME!
    const inFlightController = new AbortController();
    restoreAdapter = installMockAdapters((config) => {
      adapterCalls += 1;
      inFlightController.abort();
      throw Object.assign(
        buildAxiosNetworkError(config, "canceled"),
        { code: "ERR_CANCELED" },
      );
    });
    await expect(
      createRecipeDraft(samplePayload, { signal: inFlightController.signal }),
    ).rejects.toSatisfy((err: ApiError) => {
      expect(err.isAborted).toBe(true);
      expect(err.wasDispatched).toBe(true);
      expect(isPreDispatchCreateAbortError(err)).toBe(false);
      expect(isAmbiguousCreateOutcomeError(err)).toBe(true);
      return true;
    });
    expect(adapterCalls).toBe(1);

    const createMapped = mapRecipePublishApiError(timeoutErr, "create");
    expect(createMapped.tone).toBe("warning");
    expect(createMapped.title).toContain("Không thể xác định");
    expect(createMapped.message).toContain("Idempotency-Key");

    const submitMapped = mapRecipePublishApiError(timeoutErr, "submit");
    expect(submitMapped.title).toBe("Không thể kết nối tới máy chủ");
    expect(submitMapped.message).toContain("thử lại an toàn");
  });
});
