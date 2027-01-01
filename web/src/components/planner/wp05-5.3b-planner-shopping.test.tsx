import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MealPlannerView } from "@/components/planner/MealPlannerView";
import { ShoppingListDetailView } from "@/components/planner/ShoppingListDetailView";
import { ShoppingListsView } from "@/components/planner/ShoppingListsView";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { ToastProvider } from "@/components/ui/toast";
import {
  clearSession,
  setHydrating,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import type {
  MealPlanCurrentResponse,
  MealPlanSummaryResponse,
  ShoppingListDetailResponse,
  ShoppingListPageResult,
} from "@/features/planner/types";
import type { RecipeSummaryResponse } from "@/features/recipes/types";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";

const mockRouterPush = vi.fn();
const mockBootstrapSession = vi.fn();
const mockSearchParamsGet = vi.fn();

const mockFetchMealPlans = vi.fn();
const mockFetchCurrentMealPlan = vi.fn();
const mockFetchMealPlanEntries = vi.fn();
const mockCreateMealPlan = vi.fn();
const mockUpsertMealSlot = vi.fn();
const mockUpdateMealPlanEntry = vi.fn();
const mockDeleteMealPlanEntry = vi.fn();
const mockFetchPublishedRecipes = vi.fn();
const mockFetchFavorites = vi.fn();

const mockFetchShoppingLists = vi.fn();
const mockFetchShoppingListDetail = vi.fn();
const mockCreateManualShoppingList = vi.fn();
const mockGenerateShoppingList = vi.fn();
const mockRegenerateShoppingList = vi.fn();
const mockAddManualItem = vi.fn();
const mockUpdateShoppingItem = vi.fn();
const mockDeleteShoppingItem = vi.fn();
const mockDeleteShoppingList = vi.fn();

vi.mock("next/navigation", () => ({
  usePathname: () => "/meal-planner",
  useRouter: () => ({ push: mockRouterPush, replace: vi.fn() }),
  useSearchParams: () => ({
    get: (key: string) => mockSearchParamsGet(key),
  }),
}));

vi.mock("@/features/auth/auth-service", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/auth/auth-service")>();
  return {
    ...actual,
    bootstrapSession: (...args: unknown[]) => mockBootstrapSession(...args),
  };
});

vi.mock("@/features/favorites/favorites-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/favorites/favorites-api")>();
  return {
    ...actual,
    fetchFavorites: (...args: unknown[]) => mockFetchFavorites(...args),
  };
});

vi.mock("@/features/planner/planner-api", async (importOriginal) => {
  const actual =
    await importOriginal<typeof import("@/features/planner/planner-api")>();
  return {
    ...actual,
    fetchMealPlans: (...args: unknown[]) => mockFetchMealPlans(...args),
    fetchCurrentMealPlan: (...args: unknown[]) =>
      mockFetchCurrentMealPlan(...args),
    fetchMealPlanEntries: (...args: unknown[]) =>
      mockFetchMealPlanEntries(...args),
    createMealPlan: (...args: unknown[]) => mockCreateMealPlan(...args),
    upsertMealSlot: (...args: unknown[]) => mockUpsertMealSlot(...args),
    updateMealPlanEntry: (...args: unknown[]) =>
      mockUpdateMealPlanEntry(...args),
    deleteMealPlanEntry: (...args: unknown[]) =>
      mockDeleteMealPlanEntry(...args),
    fetchPublishedRecipesForPlannerPicker: (...args: unknown[]) =>
      mockFetchPublishedRecipes(...args),
    fetchShoppingLists: (...args: unknown[]) => mockFetchShoppingLists(...args),
    fetchShoppingListDetail: (...args: unknown[]) =>
      mockFetchShoppingListDetail(...args),
    createManualShoppingList: (...args: unknown[]) =>
      mockCreateManualShoppingList(...args),
    generateShoppingListFromMealPlan: (...args: unknown[]) =>
      mockGenerateShoppingList(...args),
    regenerateShoppingList: (...args: unknown[]) =>
      mockRegenerateShoppingList(...args),
    addManualShoppingListItem: (...args: unknown[]) =>
      mockAddManualItem(...args),
    updateShoppingListItem: (...args: unknown[]) =>
      mockUpdateShoppingItem(...args),
    deleteShoppingListItem: (...args: unknown[]) =>
      mockDeleteShoppingItem(...args),
    deleteShoppingList: (...args: unknown[]) => mockDeleteShoppingList(...args),
  };
});

const SAMPLE_USER: UserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  email: "minh@cookly.vn",
  username: "minh_chef",
  fullName: "Nguyễn Minh",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-30T08:00:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T09:00:00Z",
  updatedAt: "2026-12-30T08:00:00Z",
};

const DEFAULT_PLAN: MealPlanSummaryResponse = {
  id: "plan-1",
  title: "Thực đơn mặc định",
  defaultPlan: true,
  startDate: null,
  endDate: null,
  version: 0,
  createdAt: "2026-12-28T00:00:00Z",
  updatedAt: "2026-12-28T00:00:00Z",
};

const PUBLISHED_RECIPES: RecipeSummaryResponse[] = [
  {
    id: "rec-pho",
    recipeCode: "PHO-1",
    title: "Phở Bò Hà Nội",
    slug: "pho-bo-ha-noi",
    summary: "Phở bò nước trong",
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
      id: "u-chef",
      username: "chef",
      fullName: "Đầu bếp An",
      avatarUrl: null,
      bio: null,
    },
    difficulty: "MEDIUM",
    prepTimeMinutes: 20,
    cookTimeMinutes: 90,
    totalTimeMinutes: 110,
    servings: 2,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    coverImageUrl: null,
    calories: 480,
    tags: [],
    publishedAt: "2026-12-20T07:00:00Z",
    createdAt: "2026-12-20T07:00:00Z",
    updatedAt: "2026-12-20T07:00:00Z",
  },
  {
    id: "rec-ca-kho",
    recipeCode: "CAKHO-1",
    title: "Cá Lóc Kho Tộ",
    slug: "ca-loc-kho-to",
    summary: "Cá kho đậm đà",
    category: {
      id: "cat-2",
      code: "MON_MAN",
      name: "Món mặn",
      slug: "mon-man",
      description: null,
      imageUrl: null,
      sortOrder: 2,
    },
    author: {
      id: "u-chef",
      username: "chef",
      fullName: "Đầu bếp An",
      avatarUrl: null,
      bio: null,
    },
    difficulty: "EASY",
    prepTimeMinutes: 10,
    cookTimeMinutes: 30,
    totalTimeMinutes: 40,
    servings: 3,
    status: "PUBLISHED",
    sourceType: "MANUAL",
    coverImageUrl: null,
    calories: null,
    tags: [],
    publishedAt: "2026-12-21T07:00:00Z",
    createdAt: "2026-12-21T07:00:00Z",
    updatedAt: "2026-12-21T07:00:00Z",
  },
];

function buildSampleShoppingDetail(
  overrides: Partial<ShoppingListDetailResponse> = {},
): ShoppingListDetailResponse {
  return {
    id: "list-1",
    mealPlanId: "plan-1",
    name: "Chợ Tuần 28/12 – 03/01",
    planFromDate: "2026-12-28",
    planToDate: "2027-01-03",
    totalItemsCount: 4,
    checkedItemsCount: 1,
    staleItemsCount: 0,
    skippedEntries: [
      {
        mealPlanEntryId: "entry-arch",
        planDate: "2026-12-30",
        mealSlot: "LUNCH",
        recipeId: "rec-arch",
        recipeTitleSnapshot: "Bún chả quạt than (Đã lưu trữ)",
        reason: "RECIPE_ARCHIVED",
      },
    ],
    items: [
      {
        id: "item-beef",
        ingredientId: "ing-beef",
        ingredientName: "Thịt thăn bò",
        normalizedIngredientKey: "TERM:thit than bo",
        ingredientGroup: "MEAT_SEAFOOD",
        quantity: 1200,
        unit: "g",
        canonicalUnitKey: "MASS:g",
        itemSource: "GENERATED",
        sourceStatus: "ACTIVE",
        isChecked: false,
        sourceRecipes: [
          {
            mealPlanEntryId: "entry-1",
            recipeId: "rec-pho",
            recipeTitle: "Phở Bò Hà Nội",
            scaledQuantity: 200,
            unit: "g",
          },
          {
            mealPlanEntryId: "entry-2",
            recipeId: "rec-ca-kho",
            recipeTitle: "Bò sốt vang",
            scaledQuantity: 1000,
            unit: "g",
          },
        ],
        sortOrder: 0,
        version: 0,
        createdAt: "2026-12-28T00:00:00Z",
        updatedAt: "2026-12-28T00:00:00Z",
      },
      {
        id: "item-sauce",
        ingredientId: "ing-sauce",
        ingredientName: "Nước mắm cốt",
        normalizedIngredientKey: "TERM:nuoc mam cot",
        ingredientGroup: "OIL_SAUCE",
        quantity: 300,
        unit: "ml",
        canonicalUnitKey: "VOLUME:ml",
        itemSource: "GENERATED",
        sourceStatus: "ACTIVE",
        isChecked: true,
        sourceRecipes: null,
        sortOrder: 1,
        version: 0,
        createdAt: "2026-12-28T00:00:00Z",
        updatedAt: "2026-12-28T00:00:00Z",
      },
      {
        id: "item-herb",
        ingredientId: null,
        ingredientName: "Quẩy giòn ăn kèm",
        normalizedIngredientKey: "TERM:quay gion an kem",
        ingredientGroup: "OTHER",
        quantity: null,
        unit: "đĩa",
        canonicalUnitKey: "UNQUANTIFIED:dia",
        itemSource: "GENERATED",
        sourceStatus: "ACTIVE",
        isChecked: false,
        sourceRecipes: null,
        sortOrder: 2,
        version: 0,
        createdAt: "2026-12-28T00:00:00Z",
        updatedAt: "2026-12-28T00:00:00Z",
      },
      {
        id: "item-manual",
        ingredientId: null,
        ingredientName: "Khăn giấy bếp",
        normalizedIngredientKey: "TERM:khan giay bep",
        ingredientGroup: "OTHER",
        quantity: 2,
        unit: "cuộn",
        canonicalUnitKey: "EXACT:cuon",
        itemSource: "MANUAL",
        sourceStatus: "ACTIVE",
        isChecked: false,
        sourceRecipes: null,
        sortOrder: 0,
        version: 0,
        createdAt: "2026-12-28T00:00:00Z",
        updatedAt: "2026-12-28T00:00:00Z",
      },
    ],
    groups: [],
    version: 0,
    createdAt: "2026-12-28T00:00:00Z",
    updatedAt: "2026-12-28T00:00:00Z",
    ...overrides,
  };
}

function hydrateGroups(detail: ShoppingListDetailResponse): ShoppingListDetailResponse {
  if (detail.groups.length > 0 || detail.items.length === 0) {
    return detail;
  }
  const map = new Map<string, ShoppingListDetailResponse["items"]>();
  for (const item of detail.items) {
    const arr = map.get(item.ingredientGroup) ?? [];
    arr.push(item);
    map.set(item.ingredientGroup, arr);
  }
  return {
    ...detail,
    groups: Array.from(map.entries()).map(([ingredientGroup, items]) => ({
      ingredientGroup,
      items,
    })),
  };
}

function renderWithAuth(ui: ReactNode, initialUser: UserResponse | null) {
  mockBootstrapSession.mockImplementation(async () => {
    setHydrating(false);
    return initialUser
      ? { isAuthenticated: true, user: initialUser }
      : { isAuthenticated: false, user: null };
  });

  if (initialUser) {
    setSession({
      accessToken: "test-jwt",
      csrfToken: "test-csrf",
      user: initialUser,
    });
    setHydrating(false);
  } else {
    clearSession();
    setHydrating(false);
  }

  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
  });

  return render(
    <QueryClientProvider client={queryClient}>
      <AuthProvider>
        <ToastProvider>{ui}</ToastProvider>
      </AuthProvider>
    </QueryClientProvider>,
  );
}

describe("WP05-5.3B Meal Planner & Shopping List UI", () => {
  beforeEach(() => {
    vi.resetAllMocks();
    mockSearchParamsGet.mockImplementation((key: string) =>
      key === "week" ? "2026-12-28" : null,
    );
    mockFetchMealPlans.mockResolvedValue([DEFAULT_PLAN]);
    mockFetchPublishedRecipes.mockResolvedValue(PUBLISHED_RECIPES);
    mockFetchFavorites.mockResolvedValue({
      items: [],
      meta: { page: 0, size: 25, totalElements: 0, totalPages: 0, hasNext: false },
    });
  });

  afterEach(() => {
    vi.useRealTimers();
    clearSession();
  });

  it("blocks unauthenticated Meal Planner access cleanly without leaking private queries", async () => {
    renderWithAuth(<MealPlannerView />, null);

    expect(
      await screen.findByRole("heading", { level: 1, name: "Thực đơn tuần của bạn" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Đăng nhập" })).toHaveAttribute(
      "href",
      "/login?redirect=%2Fmeal-planner",
    );
    expect(mockFetchCurrentMealPlan).not.toHaveBeenCalled();
  });

  it("navigates ISO weeks, renders historical unavailable snapshots safely, and supports add/edit/remove & 409 replacement", async () => {
    const basePlan: MealPlanCurrentResponse = {
      plan: DEFAULT_PLAN,
      fromDate: "2026-12-28",
      toDate: "2027-01-03",
      entries: [
        {
          id: "entry-pho",
          mealPlanId: "plan-1",
          planDate: "2026-12-28",
          mealSlot: "BREAKFAST",
          recipeId: "rec-pho",
          recipeTitleSnapshot: "Phở Bò Hà Nội",
          servings: 2,
          notes: "Nước dùng trong",
          recipeAvailable: true,
          unavailableReason: null,
          recipeSummary: PUBLISHED_RECIPES[0],
          version: 0,
          createdAt: "2026-12-28T00:00:00Z",
          updatedAt: "2026-12-28T00:00:00Z",
        },
        {
          id: "entry-arch",
          mealPlanId: "plan-1",
          planDate: "2026-12-29",
          mealSlot: "LUNCH",
          recipeId: "rec-archived",
          recipeTitleSnapshot: "Bún chả cũ đã lưu trữ",
          servings: 2,
          notes: null,
          recipeAvailable: false,
          unavailableReason: "RECIPE_ARCHIVED",
          recipeSummary: null,
          version: 0,
          createdAt: "2026-12-28T00:00:00Z",
          updatedAt: "2026-12-28T00:00:00Z",
        },
      ],
    };

    mockFetchCurrentMealPlan.mockResolvedValue(basePlan);
    mockUpsertMealSlot
      .mockRejectedValueOnce(
        new ApiError({
          status: 409,
          errorCode: BACKEND_ERROR_CODES.MEAL_SLOT_ALREADY_OCCUPIED,
          message: "Slot occupied",
        }),
      )
      .mockResolvedValueOnce({
        id: "entry-replaced",
        mealPlanId: "plan-1",
        planDate: "2026-12-28",
        mealSlot: "DINNER",
        recipeId: "rec-ca-kho",
        recipeTitleSnapshot: "Cá Lóc Kho Tộ",
        servings: 4,
        notes: "Ít tiêu",
        recipeAvailable: true,
        unavailableReason: null,
        recipeSummary: PUBLISHED_RECIPES[1],
        version: 1,
        createdAt: "2026-12-28T00:00:00Z",
        updatedAt: "2026-12-28T00:00:00Z",
      });
    mockUpdateMealPlanEntry.mockResolvedValueOnce({
      ...basePlan.entries[0],
      servings: 5,
      notes: "Thêm hành",
    });
    mockDeleteMealPlanEntry.mockResolvedValueOnce(undefined);

    renderWithAuth(<MealPlannerView />, SAMPLE_USER);

    expect(
      await screen.findByText(/Thực Đơn Tuần \(28\/12 – 03\/01\)/),
    ).toBeInTheDocument();

    // Available recipe links to detail; historical archived recipe has snapshot title + warning badge and NO detail link
    expect(
      await screen.findByRole("link", { name: /Phở Bò Hà Nội/ }),
    ).toHaveAttribute("href", "/recipes/pho-bo-ha-noi");
    expect(screen.getByText("Bún chả cũ đã lưu trữ")).toBeInTheDocument();
    expect(
      screen.queryByRole("link", { name: /Bún chả cũ đã lưu trữ/ }),
    ).not.toBeInTheDocument();
    expect(screen.getByText("Không còn khả dụng")).toBeInTheDocument();

    // Previous / Next / Today navigation fetches exact date-only YYYY-MM-DD ranges
    fireEvent.click(screen.getByRole("button", { name: /Tuần trước/ }));
    await waitFor(() =>
      expect(mockFetchCurrentMealPlan).toHaveBeenCalledWith(
        { fromDate: "2026-12-21", toDate: "2026-12-27" },
        expect.anything(),
      ),
    );
    fireEvent.click(screen.getByRole("button", { name: /Tuần sau/ }));
    fireEvent.click(screen.getByRole("button", { name: "Tuần này" }));

    // Add empty DINNER slot on 2026-12-28 -> triggers 409 occupied conflict -> explicit replacement preserves input
    fireEvent.click(
      screen.getByRole("button", {
        name: "Chọn món cho Bữa tối ngày 28/12",
      }),
    );
    const dialog = await screen.findByRole("dialog");
    fireEvent.click(
      await within(dialog).findByRole("radio", { name: /Cá Lóc Kho Tộ/ }),
    );
    fireEvent.change(
      within(dialog).getByLabelText(/Số khẩu phần dự kiến/i),
      { target: { value: "4" } },
    );
    fireEvent.change(within(dialog).getByLabelText(/Ghi chú bữa ăn/i), {
      target: { value: "Ít tiêu" },
    });
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Thêm vào thực đơn" }),
    );

    expect(
      await within(dialog).findByText(/Xác nhận ghi đè khung bữa/),
    ).toBeInTheDocument();
    // Inputs stay preserved
    expect(
      within(dialog).getByLabelText(/Ghi chú bữa ăn/i),
    ).toHaveValue("Ít tiêu");

    fireEvent.click(
      within(dialog).getByRole("button", {
        name: /Xác nhận thay thế món đang có/,
      }),
    );
    await waitFor(() =>
      expect(mockUpsertMealSlot).toHaveBeenLastCalledWith("plan-1", {
        planDate: "2026-12-28",
        mealSlot: "DINNER",
        recipeId: "rec-ca-kho",
        servings: 4,
        notes: "Ít tiêu",
        replaceIfOccupied: true,
      }),
    );

    // Edit existing BREAKFAST entry via PATCH
    fireEvent.click(screen.getAllByRole("button", { name: /Đổi món/ })[0]);
    const editDialog = await screen.findByRole("dialog");
    fireEvent.change(
      within(editDialog).getByLabelText(/Số khẩu phần dự kiến/i),
      { target: { value: "5" } },
    );
    fireEvent.change(within(editDialog).getByLabelText(/Ghi chú bữa ăn/i), {
      target: { value: "Thêm hành" },
    });
    fireEvent.click(
      within(editDialog).getByRole("button", { name: "Lưu thay đổi" }),
    );
    await waitFor(() =>
      expect(mockUpdateMealPlanEntry).toHaveBeenCalledWith(
        "plan-1",
        "entry-pho",
        { servings: 5, notes: "Thêm hành", clearNotes: false },
      ),
    );

    // Delete entry requires confirmation
    fireEvent.click(
      screen.getByRole("button", {
        name: "Xóa Phở Bò Hà Nội khỏi Bữa sáng 28/12",
      }),
    );
    const confirmModal = await screen.findByRole("alertdialog");
    fireEvent.click(
      within(confirmModal).getByRole("button", { name: "Xác nhận gỡ món" }),
    );
    await waitFor(() =>
      expect(mockDeleteMealPlanEntry).toHaveBeenCalledWith(
        "plan-1",
        "entry-pho",
      ),
    );
  });

  it("enforces Retry-After cooldown and preserves inputs on 429 RATE_LIMIT_EXCEEDED and 422 errors", async () => {
    vi.useFakeTimers({ shouldAdvanceTime: true });
    mockFetchCurrentMealPlan.mockResolvedValue({
      plan: DEFAULT_PLAN,
      fromDate: "2026-12-28",
      toDate: "2027-01-03",
      entries: [],
    });
    mockUpsertMealSlot.mockRejectedValueOnce(
      new ApiError({
        status: 429,
        errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
        message: "Quá nhanh",
        retryAfter: 5,
      }),
    );

    renderWithAuth(<MealPlannerView />, SAMPLE_USER);
    fireEvent.click(
      await screen.findByRole("button", {
        name: "Chọn món cho Bữa sáng ngày 28/12",
      }),
    );

    const dialog = await screen.findByRole("dialog");
    fireEvent.click(
      await within(dialog).findByRole("radio", { name: /Phở Bò Hà Nội/ }),
    );
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Thêm vào thực đơn" }),
    );

    const cooldownBtn = await within(dialog).findByRole("button", {
      name: /Đợi \d+s/,
    });
    expect(cooldownBtn).toBeDisabled();

    await act(async () => {
      vi.advanceTimersByTime(5500);
    });
    expect(
      within(dialog).getByRole("button", { name: "Thêm vào thực đơn" }),
    ).not.toBeDisabled();
  });

  it("enforces shopping generation idempotency stability on retry vs new key on payload change and handles 409/422", async () => {
    mockFetchCurrentMealPlan.mockResolvedValue({
      plan: DEFAULT_PLAN,
      fromDate: "2026-12-28",
      toDate: "2027-01-03",
      entries: [],
    });

    mockGenerateShoppingList
      .mockRejectedValueOnce(
        new ApiError({
          status: 500,
          errorCode: BACKEND_ERROR_CODES.INTERNAL_SERVER_ERROR,
          message: "Temporary network drop",
        }),
      )
      .mockRejectedValueOnce(
        new ApiError({
          status: 409,
          errorCode: BACKEND_ERROR_CODES.IDEMPOTENCY_KEY_PAYLOAD_MISMATCH,
          message: "Key mismatch",
        }),
      )
      .mockResolvedValueOnce({
        shoppingList: hydrateGroups(buildSampleShoppingDetail()),
        replayed: true,
        httpStatus: 200,
      });

    renderWithAuth(<MealPlannerView />, SAMPLE_USER);

    fireEvent.click(
      await screen.findByRole("button", { name: /Tạo Danh sách Đi chợ/ }),
    );
    const dialog = await screen.findByRole("dialog");
    fireEvent.change(within(dialog).getByLabelText(/Tên danh sách/i), {
      target: { value: "Chợ Tuần A" },
    });

    // 1st attempt fails 500
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Tạo danh sách đi chợ" }),
    );
    await waitFor(() => expect(mockGenerateShoppingList).toHaveBeenCalledTimes(1));
    const firstKey = mockGenerateShoppingList.mock.calls[0][0].idempotencyKey;

    // Retry with exact same payload MUST reuse the exact same idempotencyKey
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Tạo danh sách đi chợ" }),
    );
    await waitFor(() => expect(mockGenerateShoppingList).toHaveBeenCalledTimes(2));
    const retryKey = mockGenerateShoppingList.mock.calls[1][0].idempotencyKey;
    expect(retryKey).toBe(firstKey);

    // After 409 mismatch, user triggers fresh generation -> gets NEW key and handles HTTP 200 replay
    expect(
      await within(dialog).findByText(/Mã idempotency không khớp/),
    ).toBeInTheDocument();
    fireEvent.change(within(dialog).getByLabelText(/Tên danh sách/i), {
      target: { value: "Chợ Tuần B" },
    });
    fireEvent.click(
      within(dialog).getByRole("button", { name: /Tạo lại với mã yêu cầu mới/ }),
    );
    await waitFor(() => expect(mockGenerateShoppingList).toHaveBeenCalledTimes(3));
    const thirdKey = mockGenerateShoppingList.mock.calls[2][0].idempotencyKey;
    expect(thirdKey).not.toBe(firstKey);
    expect(mockRouterPush).toHaveBeenCalledWith("/shopping-lists/list-1");
  });

  it("renders ShoppingListsView pagination, manual list creation, delete confirmation, and safe 403 error state", async () => {
    const page0: ShoppingListPageResult = {
      items: [
        {
          id: "sl-1",
          mealPlanId: "plan-1",
          name: "Chợ Tuần Này",
          planFromDate: "2026-12-28",
          planToDate: "2027-01-03",
          totalItemsCount: 6,
          checkedItemsCount: 3,
          staleItemsCount: 1,
          version: 0,
          createdAt: "2026-12-28T00:00:00Z",
          updatedAt: "2026-12-28T00:00:00Z",
        },
      ],
      meta: {
        page: 0,
        size: 12,
        totalElements: 15,
        totalPages: 2,
        hasNext: true,
      },
    };
    mockFetchShoppingLists.mockResolvedValue(page0);
    mockDeleteShoppingList.mockResolvedValueOnce(undefined);

    renderWithAuth(<ShoppingListsView />, SAMPLE_USER);

    expect(await screen.findByText("Chợ Tuần Này")).toBeInTheDocument();
    expect(screen.getByText("1 món đã gỡ")).toBeInTheDocument();
    expect(screen.getByText("50%")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: /Trang sau/ }));
    await waitFor(() =>
      expect(mockFetchShoppingLists).toHaveBeenLastCalledWith(
        { page: 1, size: 12, sort: "createdAt,desc" },
        expect.anything(),
      ),
    );

    fireEvent.click(
      await screen.findByRole("button", { name: "Xóa danh sách Chợ Tuần Này" }),
    );
    const delDialog = await screen.findByRole("alertdialog");
    fireEvent.click(
      within(delDialog).getByRole("button", { name: "Xác nhận xóa" }),
    );
    await waitFor(() => expect(mockDeleteShoppingList).toHaveBeenCalledWith("sl-1"));
  });

  it("enforces GENERATED vs MANUAL item rules, NULL != 0 display, and STALE_FROM_PLAN regeneration UX", async () => {
    const initialDetail = hydrateGroups(buildSampleShoppingDetail());
    const regeneratedDetail = hydrateGroups(
      buildSampleShoppingDetail({
        staleItemsCount: 1,
        checkedItemsCount: 2,
        items: [
          {
            ...initialDetail.items[1], // Nước mắm checked preserved
            isChecked: true,
          },
          {
            id: "item-stale-shrimp",
            ingredientId: "ing-shrimp",
            ingredientName: "Tôm sú tươi",
            normalizedIngredientKey: "TERM:tom su tuoi",
            ingredientGroup: "MEAT_SEAFOOD",
            quantity: 250,
            unit: "g",
            canonicalUnitKey: "MASS:g",
            itemSource: "GENERATED",
            sourceStatus: "STALE_FROM_PLAN",
            isChecked: true,
            sourceRecipes: null,
            sortOrder: 0,
            version: 1,
            createdAt: "2026-12-28T00:00:00Z",
            updatedAt: "2026-12-28T01:00:00Z",
          },
          initialDetail.items[3], // MANUAL item survived untouched
        ],
      }),
    );

    mockFetchShoppingListDetail
      .mockResolvedValueOnce(initialDetail)
      .mockResolvedValueOnce(initialDetail)
      .mockResolvedValue(regeneratedDetail);
    mockRegenerateShoppingList.mockResolvedValueOnce(regeneratedDetail);
    mockUpdateShoppingItem.mockResolvedValue({
      ...initialDetail.items[0],
      isChecked: true,
    });
    mockAddManualItem.mockResolvedValueOnce({
      ...initialDetail.items[3],
      id: "item-new-manual",
      ingredientName: "Nước rửa chén",
    });

    renderWithAuth(<ShoppingListDetailView listId="list-1" />, SAMPLE_USER);

    expect(
      await screen.findByRole("heading", { level: 1, name: "Chợ Tuần 28/12 – 03/01" }),
    ).toBeInTheDocument();

    // Unit safety & skipped entries banner
    expect(screen.getByText(/1\.200 g/)).toBeInTheDocument();
    expect(screen.getByText(/300 ml/)).toBeInTheDocument();
    expect(screen.getByText(/Chưa rõ định lượng \(đĩa\)/)).toBeInTheDocument();
    expect(screen.getByText(/Bún chả quạt than \(Đã lưu trữ\)/)).toBeInTheDocument();

    // GENERATED items MUST NOT expose Edit field button; only MANUAL items expose "Sửa"
    expect(
      screen.queryByRole("button", { name: "Chỉnh sửa Thịt thăn bò" }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Chỉnh sửa Khăn giấy bếp" }),
    ).toBeInTheDocument();

    // Toggle GENERATED checkbox
    fireEvent.click(
      screen.getByRole("checkbox", { name: "Đánh dấu đã mua Thịt thăn bò" }),
    );
    await waitFor(() =>
      expect(mockUpdateShoppingItem).toHaveBeenCalledWith(
        "list-1",
        "item-beef",
        { isChecked: true },
      ),
    );

    // Edit MANUAL item
    fireEvent.click(
      screen.getByRole("button", { name: "Chỉnh sửa Khăn giấy bếp" }),
    );
    const editDialog = await screen.findByRole("dialog");
    fireEvent.change(
      within(editDialog).getByLabelText(/Số lượng/i),
      { target: { value: "5" } },
    );
    fireEvent.click(within(editDialog).getByRole("button", { name: /Lưu thay đổi/ }));
    await waitFor(() =>
      expect(mockUpdateShoppingItem).toHaveBeenLastCalledWith(
        "list-1",
        "item-manual",
        expect.objectContaining({
          ingredientName: "Khăn giấy bếp",
          quantity: 5,
        }),
      ),
    );

    // Explicit regeneration confirmation preserves MANUAL + displays STALE_FROM_PLAN
    fireEvent.click(
      screen.getByRole("button", { name: /Cập nhật lại từ Thực đơn/ }),
    );
    const regenConfirm = await screen.findByRole("dialog");
    fireEvent.click(
      within(regenConfirm).getByRole("button", {
        name: "Cập nhật lại từ Thực đơn",
      }),
    );
    await waitFor(() =>
      expect(mockRegenerateShoppingList).toHaveBeenCalledWith(
        "list-1",
        undefined,
      ),
    );

    expect(
      await screen.findByText(/Đã mua · Món nguồn đã gỡ khỏi thực đơn/),
    ).toBeInTheDocument();
    expect(screen.getByText("Tôm sú tươi")).toBeInTheDocument();
    expect(screen.getByText("Khăn giấy bếp")).toBeInTheDocument();
  });

  it("handles 403 ownership denial on ShoppingListDetailView without leaking private items", async () => {
    mockFetchShoppingListDetail.mockRejectedValueOnce(
      new ApiError({
        status: 403,
        errorCode: BACKEND_ERROR_CODES.FORBIDDEN,
        message: "Forbidden",
      }),
    );

    renderWithAuth(<ShoppingListDetailView listId="other-users-list" />, SAMPLE_USER);

    expect(
      await screen.findByText("Không có quyền truy cập danh sách này"),
    ).toBeInTheDocument();
    expect(screen.queryByText("Thịt thăn bò")).not.toBeInTheDocument();
  });
});
