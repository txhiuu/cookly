import { describe, expect, it } from "vitest";
import {
  buildExploreHref,
  buildSearchHref,
  DEFAULT_RECIPE_SORT,
  hasActiveExploreFilters,
  hasActiveSearchFilters,
  MAX_RECIPE_SEARCH_QUERY_LENGTH,
  normalizeSearchKeyword,
  parseRecipeDirectoryQuery,
  RECIPE_DIRECTORY_DEFAULT_SIZE,
  toPublicRecipesApiParams,
  validateSearchKeyword,
} from "./recipe-directory-params";

describe("WP03-D URL query & search keyword contract", () => {
  it("normalizes and validates search keywords including max length 120", () => {
    expect(normalizeSearchKeyword("   phở   bò   Hà Nội  ")).toBe(
      "phở bò Hà Nội",
    );

    const emptyRes = validateSearchKeyword("   ");
    expect(emptyRes.ok).toBe(false);
    expect(emptyRes.reason).toBe("EMPTY");

    const maxValid = "a".repeat(MAX_RECIPE_SEARCH_QUERY_LENGTH);
    expect(validateSearchKeyword(maxValid).ok).toBe(true);

    const tooLong = "a".repeat(MAX_RECIPE_SEARCH_QUERY_LENGTH + 1);
    const tooLongRes = validateSearchKeyword(tooLong);
    expect(tooLongRes.ok).toBe(false);
    expect(tooLongRes.reason).toBe("TOO_LONG");
  });

  it("parses valid Backend filters, resolves duplicate param arrays safely, and normalizes unsupported inputs", () => {
    const parsed = parseRecipeDirectoryQuery({
      q: ["  bún chả ", "ignored second"],
      category: "mon-nuoc",
      difficulty: "easy",
      maxCookTime: "30",
      maxCalories: "550",
      tag: "bua-sang",
      sort: "title,asc",
      page: "2",
      size: "24",
    });

    expect(parsed).toEqual({
      tab: "catalog",
      q: "bún chả",
      qValidationError: null,
      category: "mon-nuoc",
      difficulty: "EASY",
      maxCookTime: 30,
      maxCalories: 550,
      minProteinG: null,
      maxCarbsG: null,
      maxFatG: null,
      hasNutrition: null,
      tag: "bua-sang",
      sort: "title,asc",
      page: 2,
      size: 24,
    });

    const unsupported = parseRecipeDirectoryQuery({
      q: "x".repeat(MAX_RECIPE_SEARCH_QUERY_LENGTH + 5),
      difficulty: "EXPERT",
      maxCookTime: "-10",
      maxCalories: "abc",
      sort: "rating,desc",
      page: "-3",
      size: "999",
    });

    expect(unsupported.qValidationError).toContain("120");
    expect(unsupported.difficulty).toBeNull();
    expect(unsupported.maxCookTime).toBeNull();
    expect(unsupported.maxCalories).toBeNull();
    expect(unsupported.sort).toBe(DEFAULT_RECIPE_SORT);
    expect(unsupported.page).toBe(0);
    expect(unsupported.size).toBe(RECIPE_DIRECTORY_DEFAULT_SIZE);
  });

  it("builds clean shareable Explore and Search URLs encoding UTF-8 Vietnamese queries and omitting defaults", () => {
    expect(buildExploreHref()).toBe("/explore");
    expect(
      buildExploreHref({
        category: "mon-nuoc",
        difficulty: "EASY",
        maxCookTime: 30,
        sort: "publishedAt,desc",
        page: 0,
        size: 12,
      }),
    ).toBe("/explore?category=mon-nuoc&difficulty=EASY&maxCookTime=30");

    expect(
      buildSearchHref({
        q: "phở bò",
        category: "mon-nuoc",
        page: 1,
      }),
    ).toBe("/search?q=ph%E1%BB%9F+b%C3%B2&category=mon-nuoc&page=1");

    expect(buildSearchHref({ q: "   " })).toBe("/search");
  });

  it("maps directory state strictly to Backend RecipePublicController params and detects active filters", () => {
    const exploreState = parseRecipeDirectoryQuery({
      q: "should-omit-on-explore",
      category: "mon-xao",
      difficulty: "MEDIUM",
      maxCookTime: "45",
      page: "1",
    });

    expect(
      toPublicRecipesApiParams(exploreState, { includeKeyword: false }),
    ).toEqual({
      category: "mon-xao",
      difficulty: "MEDIUM",
      maxCookTime: 45,
      sort: "publishedAt,desc",
      page: 1,
      size: 12,
    });
    expect(
      toPublicRecipesApiParams(exploreState, { includeKeyword: true }),
    ).toMatchObject({
      q: "should-omit-on-explore",
      category: "mon-xao",
      difficulty: "MEDIUM",
      maxCookTime: 45,
      page: 1,
      size: 12,
    });

    expect(hasActiveExploreFilters(exploreState)).toBe(true);
    expect(hasActiveSearchFilters(parseRecipeDirectoryQuery({ q: "phở" }))).toBe(
      false,
    );
  });

  it("supports WP05-5.2B Explore ingredients tab, nutrition params, explicit zero values, and numeric validation", () => {
    const parsedSmartTab = parseRecipeDirectoryQuery({
      tab: "INGREDIENTS",
      maxCalories: "0",
      minProteinG: "0.00",
      maxCarbsG: "45.5",
      maxFatG: "12.25",
      hasNutrition: "false",
    });

    expect(parsedSmartTab.tab).toBe("ingredients");
    expect(parsedSmartTab.maxCalories).toBe(0);
    expect(parsedSmartTab.minProteinG).toBe(0);
    expect(parsedSmartTab.maxCarbsG).toBe(45.5);
    expect(parsedSmartTab.maxFatG).toBe(12.25);
    expect(parsedSmartTab.hasNutrition).toBe(false);
    expect(hasActiveExploreFilters(parsedSmartTab)).toBe(true);

    expect(
      toPublicRecipesApiParams(parsedSmartTab, { includeKeyword: false }),
    ).toEqual({
      maxCalories: 0,
      minProteinG: 0,
      maxCarbsG: 45.5,
      maxFatG: 12.25,
      hasNutrition: false,
      sort: "publishedAt,desc",
      page: 0,
      size: 12,
    });

    expect(buildExploreHref({ tab: "ingredients" })).toBe(
      "/explore?tab=ingredients",
    );
    expect(buildExploreHref({ tab: "catalog" })).toBe("/explore");
    expect(
      buildSearchHref({
        q: "salad",
        maxCalories: 0,
        minProteinG: 15,
        hasNutrition: true,
      }),
    ).toBe("/search?q=salad&maxCalories=0&minProteinG=15&hasNutrition=true");

    const invalidNutrition = parseRecipeDirectoryQuery({
      maxCalories: "-10",
      minProteinG: "-1.5",
      maxCarbsG: "abc",
      maxFatG: "1.234",
      hasNutrition: "maybe",
    });
    expect(invalidNutrition.maxCalories).toBeNull();
    expect(invalidNutrition.minProteinG).toBeNull();
    expect(invalidNutrition.maxCarbsG).toBeNull();
    expect(invalidNutrition.maxFatG).toBeNull();
    expect(invalidNutrition.hasNutrition).toBeNull();
  });
});
