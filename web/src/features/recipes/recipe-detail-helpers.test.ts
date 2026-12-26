import { describe, expect, it } from "vitest";
import {
  buildRecipeDetailApiPath,
  buildRecipeDetailHref,
  formatIngredientMeasurement,
  formatIngredientQuantity,
  formatStepDuration,
  getStepImages,
  groupIngredientsPreservingOrder,
  hasRenderableNutrition,
  isValidPublicRecipeSlug,
  resolveRecipeMedia,
  validateRecipeSlugOrId,
} from "./recipe-detail-helpers";
import type {
  CookingStepResponse,
  RecipeImageResponse,
  RecipeIngredientResponse,
} from "./types";

describe("WP03-E Recipe Detail helpers & validation", () => {
  it("validates canonical recipe slugs and UUIDs while rejecting malformed inputs", () => {
    expect(validateRecipeSlugOrId("pho-bo-ha-noi")).toEqual({
      ok: true,
      normalized: "pho-bo-ha-noi",
      isUuid: false,
    });
    expect(validateRecipeSlugOrId("Pho-Bo-Ha-Noi")).toEqual({
      ok: true,
      normalized: "pho-bo-ha-noi",
      isUuid: false,
    });
    expect(
      validateRecipeSlugOrId("550E8400-E29B-41D4-A716-446655440000"),
    ).toEqual({
      ok: true,
      normalized: "550e8400-e29b-41d4-a716-446655440000",
      isUuid: true,
    });

    for (const bad of [
      "",
      "   ",
      " pho-bo",
      "pho bo",
      "pho--bo",
      "-pho-bo",
      "pho-bo-",
      "pho_bo",
      "pho$bo",
      "../secret",
      "pho%20bo",
      "<script>",
      "a".repeat(221),
    ]) {
      expect(validateRecipeSlugOrId(bad).ok).toBe(false);
    }

    expect(isValidPublicRecipeSlug("pho-bo-ha-noi")).toBe(true);
    expect(isValidPublicRecipeSlug("bad/slug")).toBe(false);
    expect(buildRecipeDetailHref("Pho-Bo")).toBe("/recipes/pho-bo");
    expect(buildRecipeDetailHref("bad$slug")).toBeNull();
    expect(buildRecipeDetailApiPath("Pho-Bo-Ha-Noi")).toBe(
      "/recipes/pho-bo-ha-noi",
    );
  });

  it("formats numeric BigDecimal and defensive string ingredient quantities without fake values", () => {
    expect(formatIngredientQuantity(250)).toBe("250");
    expect(formatIngredientQuantity(1.5)).toBe("1.5");
    expect(formatIngredientQuantity("2.500")).toBe("2.5");
    expect(formatIngredientQuantity("1/2")).toBe("1/2");
    expect(formatIngredientQuantity(0)).toBeNull();
    expect(formatIngredientQuantity(null)).toBeNull();

    expect(formatIngredientMeasurement(500, "g")).toBe("500 g");
    expect(formatIngredientMeasurement(2, null)).toBe("2");
    expect(formatIngredientMeasurement(null, "vừa đủ")).toBe("vừa đủ");
    expect(formatIngredientMeasurement(null, null)).toBeNull();
  });

  it("formats positive step durationSeconds and suppresses null or non-positive durations", () => {
    expect(formatStepDuration(45)).toBe("45 giây");
    expect(formatStepDuration(600)).toBe("10 phút");
    expect(formatStepDuration(90)).toBe("1 phút 30 giây");
    expect(formatStepDuration(0)).toBeNull();
    expect(formatStepDuration(null)).toBeNull();
  });

  it("preserves exact ingredient order when grouping by optional groupName", () => {
    const items: RecipeIngredientResponse[] = [
      {
        id: "i1",
        ingredientId: null,
        ingredientName: "Xương ống bò",
        groupName: "Nước dùng",
        quantity: 1000,
        unit: "g",
        preparationNote: null,
        optional: false,
        sortOrder: 0,
      },
      {
        id: "i2",
        ingredientId: null,
        ingredientName: "Quế hồi",
        groupName: "Nước dùng",
        quantity: 10,
        unit: "g",
        preparationNote: "rang thơm",
        optional: false,
        sortOrder: 1,
      },
      {
        id: "i3",
        ingredientId: null,
        ingredientName: "Bánh phở tươi",
        groupName: "Thịt & Bánh",
        quantity: 400,
        unit: "g",
        preparationNote: null,
        optional: false,
        sortOrder: 2,
      },
    ];

    const grouped = groupIngredientsPreservingOrder(items);
    expect(grouped).toHaveLength(2);
    expect(grouped[0].groupName).toBe("Nước dùng");
    expect(grouped[0].items.map((x) => x.id)).toEqual(["i1", "i2"]);
    expect(grouped[1].groupName).toBe("Thịt & Bánh");
    expect(grouped[1].items.map((x) => x.id)).toEqual(["i3"]);
  });

  it("resolves primary Hero cover image, separate gallery images, step images, and rejects unsafe hosts", () => {
    const images: RecipeImageResponse[] = [
      {
        id: "img-unsafe",
        imageType: "COVER",
        cookingStepId: null,
        stepNumber: null,
        cloudinaryPublicId: "bad",
        imageUrl: "https://evil.example.com/phish.jpg",
        altText: "Unsafe",
        primary: true,
        sortOrder: 0,
      },
      {
        id: "img-gallery",
        imageType: "GALLERY",
        cookingStepId: null,
        stepNumber: null,
        cloudinaryPublicId: "gal",
        imageUrl: "https://res.cloudinary.com/cookly/image/upload/gal.jpg",
        altText: "Góc bàn ăn",
        primary: false,
        sortOrder: 2,
      },
      {
        id: "img-cover",
        imageType: "COVER",
        cookingStepId: null,
        stepNumber: null,
        cloudinaryPublicId: "cov",
        imageUrl: "https://res.cloudinary.com/cookly/image/upload/cov.jpg",
        altText: "Tô phở bò",
        primary: false,
        sortOrder: 1,
      },
      {
        id: "img-step-1",
        imageType: "STEP",
        cookingStepId: "step-1",
        stepNumber: 1,
        cloudinaryPublicId: "st1",
        imageUrl: "https://res.cloudinary.com/cookly/image/upload/step1.jpg",
        altText: "Ninh xương",
        primary: false,
        sortOrder: 3,
      },
    ];

    const media = resolveRecipeMedia(images);
    expect(media.heroImage?.id).toBe("img-cover");
    expect(media.galleryImages.map((g) => g.id)).toEqual(["img-gallery"]);

    const step1: CookingStepResponse = {
      id: "step-1",
      stepNumber: 1,
      title: "Ninh xương",
      instruction: "Chần xương rồi ninh nhỏ lửa.",
      durationSeconds: 3600,
      tip: null,
    };
    expect(getStepImages(step1, images).map((i) => i.id)).toEqual([
      "img-step-1",
    ]);
  });

  it("renders nutrition only when at least one valid nutrient metric exists", () => {
    expect(hasRenderableNutrition(null)).toBe(false);
    expect(
      hasRenderableNutrition({
        calories: null,
        proteinG: null,
        carbsG: null,
        fatG: null,
        fiberG: null,
        sugarG: null,
        sodiumMg: null,
        servingUnit: "1 tô",
      }),
    ).toBe(false);
    expect(
      hasRenderableNutrition({
        calories: 480,
        proteinG: null,
        carbsG: null,
        fatG: null,
        fiberG: null,
        sugarG: null,
        sodiumMg: null,
        servingUnit: null,
      }),
    ).toBe(true);
  });
});
