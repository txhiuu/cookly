import { AxiosHeaders } from "axios";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  addDaysLocalDate,
  buildIsoWeekDays,
  formatDateRangeLabelVi,
  getIsoWeekMonday,
  getIsoWeekRange,
  getLocalTodayDateString,
  isValidLocalDateString,
  validatePlannerDateRange,
} from "@/features/planner/date-utils";
import {
  addManualShoppingListItem,
  createManualShoppingList,
  createMealPlan,
  deleteMealPlanEntry,
  deleteShoppingList,
  deleteShoppingListItem,
  fetchCurrentMealPlan,
  fetchMealPlanEntries,
  fetchMealPlans,
  fetchPublishedRecipesForPlannerPicker,
  fetchShoppingListDetail,
  fetchShoppingLists,
  generateShoppingListFromMealPlan,
  regenerateShoppingList,
  updateMealPlanEntry,
  updateShoppingListItem,
  upsertMealSlot,
} from "@/features/planner/planner-api";
import {
  buildGeneratePayloadSignature,
  formatShoppingQuantityDisplay,
  formatSourceRecipesSummary,
  formatUnavailableReasonVi,
  generateShoppingIdempotencyKey,
  getIngredientGroupLabel,
} from "@/features/planner/planner-formatters";
import { apiClient } from "@/lib/api-client";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  getUserFriendlyErrorMessage,
} from "@/lib/errors";

describe("WP05-5.3B date-utils & unit safety formatters", () => {
  it("computes ISO Monday-Sunday weeks without timezone shift across year boundaries", () => {
    expect(getIsoWeekMonday("2026-12-28")).toBe("2026-12-28");
    expect(getIsoWeekMonday("2026-12-31")).toBe("2026-12-28");
    expect(getIsoWeekMonday("2027-01-03")).toBe("2026-12-28");

    expect(getIsoWeekRange("2027-01-01")).toEqual({
      fromDate: "2026-12-28",
      toDate: "2027-01-03",
    });

    expect(addDaysLocalDate("2026-12-28", -7)).toBe("2026-12-21");
    expect(addDaysLocalDate("2026-12-28", 7)).toBe("2027-01-04");

    const weekDays = buildIsoWeekDays("2026-12-28", "2026-12-31");
    expect(weekDays).toHaveLength(7);
    expect(weekDays[0]).toMatchObject({
      date: "2026-12-28",
      weekdayLabel: "Thứ Hai",
      isToday: false,
    });
    expect(weekDays[3]).toMatchObject({
      date: "2026-12-31",
      weekdayLabel: "Thứ Năm",
      isToday: true,
    });
    expect(weekDays[6]).toMatchObject({
      date: "2027-01-03",
      weekdayLabel: "Chủ Nhật",
      isToday: false,
    });
  });

  it("derives local calendar date cleanly without UTC toISOString day drift and validates bounds", () => {
    // Local 2026-12-31 00:15:00 local time stays 2026-12-31 regardless of UTC offset
    const localEarlyMorning = new Date(2026, 11, 31, 0, 15, 0);
    expect(getLocalTodayDateString(localEarlyMorning)).toBe("2026-12-31");

    expect(isValidLocalDateString("2026-02-28")).toBe(true);
    expect(isValidLocalDateString("2026-02-30")).toBe(false);
    expect(isValidLocalDateString("2026-13-01")).toBe(false);

    expect(validatePlannerDateRange("2026-12-01", "2026-12-31")).toBeNull();
    expect(validatePlannerDateRange("2026-12-01", "2027-01-01")).toMatch(
      /31 ngày/,
    );
    expect(validatePlannerDateRange("2026-12-10", "2026-12-09")).toMatch(
      /không được lớn hơn/,
    );
    expect(formatDateRangeLabelVi("2026-12-28", "2027-01-03")).toBe(
      "28/12 – 03/01",
    );
  });

  it("formats quantities and units honestly, never coercing NULL to zero and preserving units", () => {
    expect(formatShoppingQuantityDisplay(1200, "g")).toEqual({
      hasQuantity: true,
      text: "1.200 g",
    });
    expect(formatShoppingQuantityDisplay(300, "ml")).toEqual({
      hasQuantity: true,
      text: "300 ml",
    });
    expect(formatShoppingQuantityDisplay(5, "quả")).toEqual({
      hasQuantity: true,
      text: "5 quả",
    });

    const unquantifiedWithUnit = formatShoppingQuantityDisplay(null, "nhánh");
    expect(unquantifiedWithUnit.hasQuantity).toBe(false);
    expect(unquantifiedWithUnit.text).toBe("Chưa rõ định lượng (nhánh)");
    expect(unquantifiedWithUnit.text).not.toMatch(/\b0\b/);

    const unquantifiedNoUnit = formatShoppingQuantityDisplay(null, null);
    expect(unquantifiedNoUnit.hasQuantity).toBe(false);
    expect(unquantifiedNoUnit.text).toBe("Chưa rõ định lượng (tùy lượng)");

    expect(getIngredientGroupLabel("MEAT_SEAFOOD")).toBe("Thịt & Hải sản");
    expect(getIngredientGroupLabel("CUSTOM_GROUP")).toBe("CUSTOM_GROUP");
    expect(formatUnavailableReasonVi("RECIPE_ARCHIVED")).toContain("ARCHIVED");

    expect(
      formatSourceRecipesSummary([
        {
          mealPlanEntryId: "e-1",
          recipeId: "r-1",
          recipeTitle: "Bò Lúc Lắc",
          scaledQuantity: 200,
          unit: "g",
        },
        {
          mealPlanEntryId: "e-2",
          recipeId: "r-2",
          recipeTitle: "Bò Kho",
          scaledQuantity: null,
          unit: "nhánh",
        },
      ]),
    ).toBe("Bò Lúc Lắc (200 g) · Bò Kho (chưa rõ định lượng)");
  });

  it("generates distinct idempotency keys and canonical signatures", () => {
    const k1 = generateShoppingIdempotencyKey();
    const k2 = generateShoppingIdempotencyKey();
    expect(k1).not.toBe(k2);

    expect(
      buildGeneratePayloadSignature({
        mealPlanId: "plan-1",
        fromDate: "2026-12-28",
        toDate: "2027-01-03",
        name: "  Chợ Tuần  ",
      }),
    ).toBe("plan-1|2026-12-28|2027-01-03|chợ tuần");
  });
});

describe("WP05-5.3B planner API client & error contract mapping", () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it("calls meal planner endpoints with date-only YYYY-MM-DD params and clean DTO payloads", async () => {
    const getSpy = vi.spyOn(apiClient, "get");
    getSpy.mockResolvedValueOnce({
      data: { success: true, data: [] },
    } as never);
    await fetchMealPlans();
    expect(getSpy).toHaveBeenLastCalledWith("/meal-plans", { signal: undefined });

    getSpy.mockResolvedValueOnce({
      data: {
        success: true,
        data: {
          plan: { id: "p1", title: "Tuần", defaultPlan: true },
          fromDate: "2026-12-28",
          toDate: "2027-01-03",
          entries: [],
        },
      },
    } as never);
    await fetchCurrentMealPlan({
      fromDate: "2026-12-28",
      toDate: "2027-01-03",
    });
    expect(getSpy).toHaveBeenLastCalledWith("/meal-plans/current", {
      params: { fromDate: "2026-12-28", toDate: "2027-01-03" },
      signal: undefined,
    });

    getSpy.mockResolvedValueOnce({
      data: { success: true, data: { mealPlanId: "p2", entries: [] } },
    } as never);
    await fetchMealPlanEntries("p2", "2026-12-21", "2026-12-27");
    expect(getSpy).toHaveBeenLastCalledWith("/meal-plans/p2/entries", {
      params: { fromDate: "2026-12-21", toDate: "2026-12-27" },
      signal: undefined,
    });

    const postSpy = vi.spyOn(apiClient, "post").mockResolvedValueOnce({
      data: { success: true, data: { id: "p2", title: "Tết" } },
    } as never);
    await createMealPlan({
      title: "  Tết  ",
      startDate: "2026-12-28",
      endDate: "2027-01-03",
    });
    expect(postSpy).toHaveBeenCalledWith("/meal-plans", {
      title: "Tết",
      startDate: "2026-12-28",
      endDate: "2027-01-03",
    });

    const putSpy = vi.spyOn(apiClient, "put").mockResolvedValueOnce({
      data: { success: true, data: { id: "e1" } },
    } as never);
    await upsertMealSlot("p1", {
      planDate: "2026-12-28",
      mealSlot: "LUNCH",
      recipeId: "r1",
      servings: 3,
      notes: " Ít cay ",
      replaceIfOccupied: true,
    });
    expect(putSpy).toHaveBeenCalledWith("/meal-plans/p1/slots", {
      planDate: "2026-12-28",
      mealSlot: "LUNCH",
      recipeId: "r1",
      servings: 3,
      notes: "Ít cay",
      replaceIfOccupied: true,
    });

    const patchSpy = vi.spyOn(apiClient, "patch").mockResolvedValueOnce({
      data: { success: true, data: { id: "e1" } },
    } as never);
    await updateMealPlanEntry("p1", "e1", { servings: 4, clearNotes: true });
    expect(patchSpy).toHaveBeenCalledWith("/meal-plans/p1/entries/e1", {
      servings: 4,
      clearNotes: true,
    });

    const delSpy = vi.spyOn(apiClient, "delete").mockResolvedValueOnce({
      data: { success: true },
    } as never);
    await deleteMealPlanEntry("p1", "e1");
    expect(delSpy).toHaveBeenCalledWith("/meal-plans/p1/entries/e1");
  });

  it("distinguishes 201 creation vs 200 replay and executes shopping mutations cleanly", async () => {
    const postSpy = vi.spyOn(apiClient, "post");
    postSpy.mockResolvedValueOnce({
      status: 201,
      data: { success: true, data: { id: "sl-1", name: "Chợ 1" } },
      headers: new AxiosHeaders(),
    } as never);
    const createdOutcome = await generateShoppingListFromMealPlan({
      mealPlanId: "p1",
      fromDate: "2026-12-28",
      toDate: "2027-01-03",
      name: "  Chợ 1 ",
      idempotencyKey: "key-1",
    });
    expect(createdOutcome.replayed).toBe(false);
    expect(createdOutcome.httpStatus).toBe(201);

    postSpy.mockResolvedValueOnce({
      status: 200,
      data: { success: true, data: { id: "sl-1", name: "Chợ 1" } },
      headers: new AxiosHeaders(),
    } as never);
    const replayOutcome = await generateShoppingListFromMealPlan({
      mealPlanId: "p1",
      fromDate: "2026-12-28",
      toDate: "2027-01-03",
      idempotencyKey: "key-1",
    });
    expect(replayOutcome.replayed).toBe(true);
    expect(replayOutcome.httpStatus).toBe(200);

    postSpy.mockResolvedValueOnce({
      status: 200,
      data: { success: true, data: { id: "sl-1" } },
    } as never);
    await regenerateShoppingList("sl-1");
    expect(postSpy).toHaveBeenLastCalledWith(
      "/shopping-lists/sl-1/regenerate",
      undefined,
    );

    postSpy.mockResolvedValueOnce({
      status: 201,
      data: { success: true, data: { id: "sl-2" } },
    } as never);
    await createManualShoppingList({ name: "  Thủ công " });
    expect(postSpy).toHaveBeenLastCalledWith("/shopping-lists", {
      name: "Thủ công",
    });

    postSpy.mockResolvedValueOnce({
      status: 201,
      data: { success: true, data: { id: "item-1" } },
    } as never);
    await addManualShoppingListItem("sl-1", {
      ingredientName: " Khăn giấy ",
      ingredientGroup: "OTHER",
      quantity: 2,
      unit: "cuộn",
    });
    expect(postSpy).toHaveBeenLastCalledWith("/shopping-lists/sl-1/items", {
      ingredientId: null,
      ingredientName: "Khăn giấy",
      ingredientGroup: "OTHER",
      quantity: 2,
      unit: "cuộn",
    });

    const patchSpy = vi.spyOn(apiClient, "patch").mockResolvedValueOnce({
      data: { success: true, data: { id: "item-1", isChecked: true } },
    } as never);
    await updateShoppingListItem("sl-1", "item-1", {
      isChecked: true,
      clearQuantity: true,
    });
    expect(patchSpy).toHaveBeenCalledWith(
      "/shopping-lists/sl-1/items/item-1",
      { isChecked: true, clearQuantity: true },
    );

    const getSpy = vi.spyOn(apiClient, "get");
    getSpy.mockResolvedValueOnce({
      data: {
        success: true,
        data: [],
        meta: { page: 0, size: 12, totalElements: 0, totalPages: 0, hasNext: false },
      },
    } as never);
    await fetchShoppingLists({ page: 0, size: 12, sort: "createdAt,desc" });
    expect(getSpy).toHaveBeenLastCalledWith("/shopping-lists", {
      params: { page: 0, size: 12, sort: "createdAt,desc" },
      signal: undefined,
    });

    getSpy.mockResolvedValueOnce({
      data: { success: true, data: { id: "sl-1" } },
    } as never);
    await fetchShoppingListDetail("sl-1");
    expect(getSpy).toHaveBeenLastCalledWith("/shopping-lists/sl-1", {
      signal: undefined,
    });

    getSpy.mockResolvedValueOnce({
      data: {
        success: true,
        data: [
          { id: "pub", status: "PUBLISHED" },
          { id: "draft", status: "DRAFT" },
        ],
      },
    } as never);
    const pickerRecipes = await fetchPublishedRecipesForPlannerPicker("phở");
    expect(pickerRecipes.map((r) => r.id)).toEqual(["pub"]);

    const delSpy = vi.spyOn(apiClient, "delete").mockResolvedValue({
      data: { success: true },
    } as never);
    await deleteShoppingListItem("sl-1", "item-1");
    expect(delSpy).toHaveBeenCalledWith("/shopping-lists/sl-1/items/item-1");
    await deleteShoppingList("sl-1");
    expect(delSpy).toHaveBeenCalledWith("/shopping-lists/sl-1");
  });

  it("maps planner error codes and Retry-After headers into helpful Vietnamese messages", () => {
    expect(
      getUserFriendlyErrorMessage(
        new ApiError({
          status: 409,
          errorCode: BACKEND_ERROR_CODES.MEAL_SLOT_ALREADY_OCCUPIED,
          message: "raw",
        }),
      ),
    ).toContain("thay thế món");

    expect(
      getUserFriendlyErrorMessage(
        new ApiError({
          status: 409,
          errorCode: BACKEND_ERROR_CODES.IDEMPOTENCY_KEY_PAYLOAD_MISMATCH,
          message: "raw",
        }),
      ),
    ).toContain("Mã tạo danh sách");

    expect(
      getUserFriendlyErrorMessage(
        new ApiError({
          status: 422,
          errorCode: BACKEND_ERROR_CODES.EMPTY_MEAL_PLAN_RANGE,
          message: "raw",
        }),
      ),
    ).toContain("PUBLISHED");

    expect(
      getUserFriendlyErrorMessage(
        new ApiError({
          status: 422,
          errorCode: BACKEND_ERROR_CODES.MEAL_PLAN_LINK_REQUIRED,
          message: "raw",
        }),
      ),
    ).toContain("từ thực đơn");

    expect(
      getUserFriendlyErrorMessage(
        new ApiError({
          status: 429,
          errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
          message: "raw",
          retryAfter: 12,
        }),
      ),
    ).toContain("12 giây");
  });
});
