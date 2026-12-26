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
} as const;
