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
    details: () => ["recipes", "detail"] as const,
    detail: (slugOrId: string) => ["recipes", "detail", slugOrId] as const,
    cookingMode: (id: string) => ["recipes", "cooking-mode", id] as const,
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
  },
} as const;
