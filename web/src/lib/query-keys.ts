/**
 * Centralized TanStack Query key factory.
 * Never place raw access tokens, CSRF tokens, or sensitive credentials into query keys.
 */
export const queryKeys = {
  auth: {
    all: ["auth"] as const,
    currentUser: () => ["auth", "current-user"] as const,
  },
  catalog: {
    all: ["catalog"] as const,
    categories: (params?: Record<string, unknown>) =>
      ["catalog", "categories", params ?? {}] as const,
    categoryBySlug: (slug: string) => ["catalog", "category", slug] as const,
    ingredients: (params?: Record<string, unknown>) =>
      ["catalog", "ingredients", params ?? {}] as const,
  },
  recipes: {
    all: ["recipes"] as const,
    lists: () => ["recipes", "list"] as const,
    list: (filters?: Record<string, unknown>) =>
      ["recipes", "list", filters ?? {}] as const,
    smartSearch: (payload?: {
      ingredientIds?: readonly string[];
      ingredientNames?: readonly string[];
      page?: number;
      size?: number;
    }) =>
      [
        "recipes",
        "smart-search",
        {
          ingredientIds: payload?.ingredientIds ?? [],
          ingredientNames: payload?.ingredientNames ?? [],
          page: payload?.page ?? 0,
          size: payload?.size ?? 12,
        },
      ] as const,
    details: () => ["recipes", "detail"] as const,
    detail: (slugOrId: string) => ["recipes", "detail", slugOrId] as const,
    cookingMode: (id: string) => ["recipes", "cooking-mode", id] as const,
  },
  favorites: {
    all: (userId: string) => ["favorites", userId] as const,
    viewerIds: (userId: string) => ["favorites", userId, "viewer-ids"] as const,
    list: (userId: string, params?: Record<string, unknown>) =>
      ["favorites", userId, "list", params ?? {}] as const,
  },
  reviews: {
    all: ["reviews"] as const,
    byRecipe: (recipeId: string) => ["reviews", "recipe", recipeId] as const,
    list: (
      recipeId: string,
      params?: Record<string, unknown>,
      viewerUserId?: string | null,
    ) =>
      [
        "reviews",
        "recipe",
        recipeId,
        "list",
        viewerUserId ?? "guest",
        params ?? {},
      ] as const,
  },
  comments: {
    all: ["comments"] as const,
    byRecipe: (recipeId: string) => ["comments", "recipe", recipeId] as const,
    list: (recipeId: string, params?: Record<string, unknown>) =>
      ["comments", "recipe", recipeId, "list", params ?? {}] as const,
  },
  community: {
    all: ["community"] as const,
    posts: (params?: Record<string, unknown>) =>
      ["community", "posts", params ?? {}] as const,
    postDetail: (postId: string) => ["community", "post", postId] as const,
    postComments: (postId: string, params?: Record<string, unknown>) =>
      ["community", "post", postId, "comments", params ?? {}] as const,
    publishedRecipes: (q?: string) =>
      ["community", "published-recipes", q ?? ""] as const,
  },
  planner: {
    all: (userId: string) => ["planner", userId] as const,
    mealPlans: (userId: string) => ["planner", userId, "meal-plans"] as const,
    currentMealPlan: (
      userId: string,
      fromDate?: string,
      toDate?: string,
    ) =>
      [
        "planner",
        userId,
        "current",
        { fromDate: fromDate ?? null, toDate: toDate ?? null },
      ] as const,
    mealPlanEntries: (
      userId: string,
      planId: string,
      fromDate: string,
      toDate: string,
    ) =>
      [
        "planner",
        userId,
        "plan-entries",
        planId,
        { fromDate, toDate },
      ] as const,
    shoppingLists: (userId: string) =>
      ["planner", userId, "shopping-lists"] as const,
    shoppingListPage: (userId: string, params?: Record<string, unknown>) =>
      ["planner", userId, "shopping-lists", "list", params ?? {}] as const,
    shoppingListDetail: (userId: string, listId: string) =>
      ["planner", userId, "shopping-lists", "detail", listId] as const,
    publishedRecipes: (q?: string) =>
      ["planner", "published-recipes", q ?? ""] as const,
  },
  notifications: {
    all: (userId: string) => ["notifications", userId] as const,
    unreadCount: (userId: string) =>
      ["notifications", userId, "unread-count"] as const,
    list: (
      userId: string,
      params?: { unreadOnly?: boolean; page?: number; size?: number },
    ) =>
      [
        "notifications",
        userId,
        "list",
        {
          unreadOnly: Boolean(params?.unreadOnly),
          page: params?.page ?? 0,
          size: params?.size ?? 20,
        },
      ] as const,
  },
  admin: {
    all: ["admin"] as const,
    dashboard: () => ["admin", "dashboard"] as const,
    dashboardSummary: (userId: string, queueLimit: number) =>
      ["admin", "dashboard", "summary", userId, queueLimit] as const,
    categories: (userId: string) => ["admin", "categories", userId] as const,
    categoryList: (userId: string, params: Record<string, unknown>) =>
      ["admin", "categories", userId, "list", params] as const,
    categoryDetail: (userId: string, id: string) =>
      ["admin", "categories", userId, "detail", id] as const,
    ingredients: (userId: string) => ["admin", "ingredients", userId] as const,
    ingredientList: (userId: string, params: Record<string, unknown>) =>
      ["admin", "ingredients", userId, "list", params] as const,
    ingredientDetail: (userId: string, id: string) =>
      ["admin", "ingredients", userId, "detail", id] as const,
    recipes: (userId: string) => ["admin", "recipes", userId] as const,
    recipeList: (userId: string, params: Record<string, unknown>) =>
      ["admin", "recipes", userId, "list", params] as const,
    recipeDetail: (userId: string, id: string) =>
      ["admin", "recipes", userId, "detail", id] as const,
    recipeDetailWithEtag: (userId: string, id: string) =>
      ["admin", "recipes", userId, "detail-etag", id] as const,
    recipeModerationLogs: (
      userId: string,
      id: string,
      params: Record<string, unknown>,
    ) => ["admin", "recipes", userId, "moderation-logs", id, params] as const,
    users: (userId: string) => ["admin", "users", userId] as const,
    userList: (userId: string, params: Record<string, unknown>) =>
      ["admin", "users", userId, "list", params] as const,
    userDetail: (userId: string, id: string) =>
      ["admin", "users", userId, "detail", id] as const,
    imports: (userId: string) => ["admin", "imports", userId] as const,
    importList: (userId: string, params: Record<string, unknown>) =>
      ["admin", "imports", userId, "list", params] as const,
    importDetail: (userId: string, batchId: string) =>
      ["admin", "imports", userId, "detail", batchId] as const,
    moderationReports: (userId: string) =>
      ["admin", "moderation", "reports", userId] as const,
    moderationReportList: (userId: string, params: Record<string, unknown>) =>
      ["admin", "moderation", "reports", userId, "list", params] as const,
    moderationReportDetailWithEtag: (userId: string, reportId: string) =>
      [
        "admin",
        "moderation",
        "reports",
        userId,
        "detail-etag",
        reportId,
      ] as const,
    moderationReviewDetailWithEtag: (userId: string, reviewId: string) =>
      [
        "admin",
        "moderation",
        "reviews",
        userId,
        "detail-etag",
        reviewId,
      ] as const,
    moderationReviewLogs: (
      userId: string,
      reviewId: string,
      params: Record<string, unknown>,
    ) =>
      [
        "admin",
        "moderation",
        "reviews",
        userId,
        "logs",
        reviewId,
        params,
      ] as const,
  },
} as const;
