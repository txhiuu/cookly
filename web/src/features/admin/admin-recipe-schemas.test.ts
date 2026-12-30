import { describe, expect, it } from "vitest";
import {
  buildAdminCreateRecipePayload,
  buildAdminRecipeDraftFromDetail,
  buildAdminUpdateRecipePayload,
  moveArrayItem,
  removeCookingStepFromDraft,
  resolveEffectiveCoverClientKey,
  validateAdminRecipeDraft,
  type AdminRecipeImageDraft,
} from "./admin-recipe-schemas";
import type { AdminRecipeDetailResponse } from "./types";

function makeSampleDetail(
  overrides: Partial<AdminRecipeDetailResponse> = {},
): AdminRecipeDetailResponse {
  return {
    id: "rec-100",
    recipeCode: "RCP-PHO-100",
    title: "Phở bò Nam Định",
    slug: "pho-bo-nam-dinh",
    summary: "Nước dùng thanh ngọt từ xương ống bò.",
    description: "Món truyền thống.",
    category: {
      id: "cat-1",
      code: "MON_NUOC",
      name: "Món nước",
      slug: "mon-nuoc",
      description: null,
      imageUrl: null,
      sortOrder: 1,
    },
    author: {
      id: "auth-1",
      username: "chef_nam",
      fullName: "Nguyễn Nam",
      avatarUrl: null,
      bio: null,
    },
    difficulty: "MEDIUM",
    prepTimeMinutes: 30,
    cookTimeMinutes: 180,
    totalTimeMinutes: 210,
    servings: 4,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    reviewedBy: null,
    reviewedAt: null,
    rejectionReason: null,
    publishedAt: "2026-12-28T09:00:00Z",
    archivedAt: null,
    createdAt: "2026-12-27T08:00:00Z",
    updatedAt: "2026-12-28T09:00:00Z",
    version: 7,
    ingredients: [
      {
        id: "ri-1",
        ingredientId: "ing-cat-1",
        ingredientName: "Thịt thăn bò",
        groupName: "Nhân phở",
        quantity: 300,
        unit: "g",
        preparationNote: "Thái mỏng",
        optional: false,
        sortOrder: 0,
      },
    ],
    cookingSteps: [
      {
        id: "step-1",
        stepNumber: 1,
        title: "Chần xương",
        instruction: "Rửa sạch xương bò và chần qua nước sôi 3 phút.",
        durationSeconds: 180,
        tip: "Thêm lát gừng cho thơm",
      },
      {
        id: "step-2",
        stepNumber: 2,
        title: "Ninh nước dùng",
        instruction: "Hầm xương nhỏ lửa 3 tiếng và vớt bọt liên tục.",
        durationSeconds: 10800,
        tip: null,
      },
    ],
    images: [
      {
        id: "img-cover",
        imageType: "COVER",
        cookingStepId: null,
        stepNumber: null,
        cloudinaryPublicId: "cookly/dev/recipes/pho-cover",
        imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/pho-cover.jpg",
        altText: "Tô phở nóng",
        primary: true,
        sortOrder: 0,
      },
      {
        id: "img-step-2",
        imageType: "STEP",
        cookingStepId: "step-2",
        stepNumber: 2,
        cloudinaryPublicId: "cookly/dev/recipes/pho-step-2",
        imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/pho-step-2.jpg",
        altText: "Hầm nước dùng",
        primary: false,
        sortOrder: 1,
      },
    ],
    nutrition: {
      calories: 520,
      proteinG: 32.5,
      carbsG: 58,
      fatG: 14,
      fiberG: 3,
      sugarG: 4,
      sodiumMg: 890,
      servingUnit: "1 tô 500g",
    },
    tags: [{ id: "tag-1", name: "Món Việt", slug: "mon-viet" }],
    ...overrides,
  };
}

describe("admin-recipe-schemas", () => {
  it("preserves STEP image linkage by stable clientKey when cooking steps are reordered", () => {
    const draft = buildAdminRecipeDraftFromDetail(makeSampleDetail());
    expect(draft.version).toBe(7);
    expect(draft.images[1].stepClientKey).toBe(draft.cookingSteps[1].clientKey);

    // Move Step 2 ("Ninh nước dùng") UP to position 1 (index 0)
    const reorderedSteps = moveArrayItem(draft.cookingSteps, 1, "up");
    const updatedDraft = { ...draft, cookingSteps: reorderedSteps };

    const errors = validateAdminRecipeDraft(updatedDraft, "edit");
    expect(errors).toEqual({});

    const payload = buildAdminUpdateRecipePayload(updatedDraft);
    expect(payload.version).toBe(7);
    expect(payload.cookingSteps.map((s) => [s.stepNumber, s.title])).toEqual([
      [1, "Ninh nước dùng"],
      [2, "Chần xương"],
    ]);
    // Image linked to original Step 2 now cleanly maps to stepNumber = 1!
    expect(payload.images[1].imageType).toBe("STEP");
    expect(payload.images[1].stepNumber).toBe(1);
  });

  it("never deletes linked STEP images when a step is removed; marks them orphaned and blocks submit until fixed", () => {
    const draft = buildAdminRecipeDraftFromDetail(makeSampleDetail());

    // Delete Step 2 (which owns images[1] of type STEP)
    const removed = removeCookingStepFromDraft(
      draft.cookingSteps,
      draft.images,
      1,
    );
    expect(removed.affectedImageCount).toBe(1);
    expect(removed.cookingSteps).toHaveLength(1);
    // Image is still preserved in array!
    expect(removed.images).toHaveLength(2);
    expect(removed.images[1].cloudinaryPublicId).toBe("cookly/dev/recipes/pho-step-2");
    expect(removed.images[1].stepClientKey).toBe("");
    expect(removed.images[1].orphanedFromDeletedStep).toBe(true);

    const draftAfterDelete = {
      ...draft,
      cookingSteps: removed.cookingSteps,
      images: removed.images,
    };
    const errors = validateAdminRecipeDraft(draftAfterDelete, "edit");
    expect(errors["images.1.stepClientKey"]).toBeTruthy();

    // Admin switches orphaned image to GALLERY -> validation clears
    const fixedImages = draftAfterDelete.images.map((img, i) =>
      i === 1
        ? { ...img, imageType: "GALLERY" as const, orphanedFromDeletedStep: false }
        : img,
    );
    expect(
      validateAdminRecipeDraft(
        { ...draftAfterDelete, images: fixedImages },
        "edit",
      ),
    ).toEqual({});
  });

  it("enforces at most 1 primary image, completeness for PUBLISHED edits, and explicit nutrition: null when disabled", () => {
    const draft = buildAdminRecipeDraftFromDetail(makeSampleDetail());

    const multiPrimary = draft.images.map((img) => ({ ...img, primary: true }));
    const errMulti = validateAdminRecipeDraft(
      { ...draft, images: multiPrimary },
      "edit",
    );
    expect(errMulti.imagesPrimary).toBeTruthy();

    const incompletePublished = validateAdminRecipeDraft(
      { ...draft, ingredients: [] },
      "edit",
    );
    expect(incompletePublished.completeness).toBeTruthy();

    const clearedNutritionPayload = buildAdminUpdateRecipePayload({
      ...draft,
      hasNutrition: false,
    });
    expect(clearedNutritionPayload.nutrition).toBeNull();
  });

  it("resolves effective cover image matching Backend RecipeMapper priority (primary -> COVER -> first)", () => {
    const baseImg = (
      key: string,
      imageType: "COVER" | "GALLERY" | "STEP",
      primary: boolean,
    ): AdminRecipeImageDraft => ({
      clientKey: key,
      existingId: null,
      stagedAssetId: null,
      imageType,
      stepClientKey: "",
      cloudinaryPublicId: `pub-${key}`,
      imageUrl: `https://res.cloudinary.com/demo/image/upload/v1/${key}.jpg`,
      altText: "",
      primary,
      orphanedFromDeletedStep: false,
    });

    expect(
      resolveEffectiveCoverClientKey([
        baseImg("a", "COVER", false),
        baseImg("b", "GALLERY", true),
      ]),
    ).toBe("b");

    expect(
      resolveEffectiveCoverClientKey([
        baseImg("a", "GALLERY", false),
        baseImg("b", "COVER", false),
      ]),
    ).toBe("b");

    expect(
      resolveEffectiveCoverClientKey([
        baseImg("a", "GALLERY", false),
        baseImg("b", "STEP", false),
      ]),
    ).toBe("a");
  });

  it("creates clean create payload with optional blank recipeCode/slug converted to null", () => {
    const emptyDraft = buildAdminRecipeDraftFromDetail(null);
    const payload = buildAdminCreateRecipePayload({
      ...emptyDraft,
      title: "Bún chả",
      categoryId: "cat-1",
      ingredients: [],
      cookingSteps: [],
    });
    expect(payload.recipeCode).toBeNull();
    expect(payload.slug).toBeNull();
    expect(payload.title).toBe("Bún chả");
    expect(payload.nutrition).toBeNull();
  });
});
