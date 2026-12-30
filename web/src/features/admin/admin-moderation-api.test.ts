import { afterEach, describe, expect, it } from "vitest";
import {
  getAdminBreadcrumbTitle,
  isAdminNavItemActive,
} from "@/components/admin/AdminNavConfig";
import { BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  buildAxiosHttpError,
  buildAxiosNetworkError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import type { AdminRecipeDetailResponse } from "./types";
import {
  extractOpaqueEtagHeader,
  fetchAdminRecipeByIdWithEtag,
  fetchAdminRecipeModerationLogs,
  mapAdminRecipeError,
  MAX_REJECTION_REASON_LENGTH,
  publishAdminRecipe,
  rejectAdminRecipe,
  validateRejectionReasonInput,
} from "./admin-recipes-api";

const SAMPLE_RECIPE: AdminRecipeDetailResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  recipeCode: "RCP_MOD_01",
  title: "Canh chua cá lóc",
  slug: "canh-chua-ca-loc",
  summary: "Canh chua thanh mát miền Tây.",
  description: "Chi tiết cách nấu canh chua cá lóc.",
  category: {
    id: "cat-1",
    code: "CANH",
    name: "Món canh",
    slug: "mon-canh",
    description: null,
    imageUrl: null,
    sortOrder: 1,
  },
  author: {
    id: "author-1",
    username: "chef_lan",
    fullName: "Nguyễn Thị Lan",
    avatarUrl: null,
    bio: null,
  },
  reviewedBy: null,
  reviewedAt: null,
  rejectionReason: null,
  difficulty: "EASY",
  prepTimeMinutes: 15,
  cookTimeMinutes: 25,
  totalTimeMinutes: 40,
  servings: 4,
  status: "PENDING_REVIEW",
  sourceType: "USER_SUBMISSION",
  ingredients: [],
  cookingSteps: [],
  images: [],
  nutrition: null,
  tags: [],
  publishedAt: null,
  archivedAt: null,
  createdAt: "2026-12-28T08:00:00Z",
  updatedAt: "2026-12-28T09:00:00Z",
  version: 7,
};

describe("admin-moderation-api & navigation helpers", () => {
  let restoreAdapter: (() => void) | null = null;

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  it("extracts HTTP ETag header case-insensitively as an opaque string without synthesizing from version", () => {
    expect(extractOpaqueEtagHeader({ ETag: ' "rcp-abc123" ' })).toBe(
      '"rcp-abc123"',
    );
    expect(extractOpaqueEtagHeader({ etag: '""' })).toBe('""');
    expect(extractOpaqueEtagHeader({})).toBeNull();
    expect(extractOpaqueEtagHeader({ "X-Version": "7" })).toBeNull();
  });

  it("captures exact server ETag header from GET /admin/recipes/{id} and returns null when absent", async () => {
    let returnHeader = true;
    restoreAdapter = installMockAdapters((config) => {
      if (config.url === `/admin/recipes/${SAMPLE_RECIPE.id}`) {
        return buildAxiosResponse(
          config,
          200,
          { success: true, data: SAMPLE_RECIPE },
          returnHeader ? { ETag: '"rcp-99887766"' } : {},
        );
      }
      throw new Error(`Unexpected url: ${config.url}`);
    });

    const withEtag = await fetchAdminRecipeByIdWithEtag(SAMPLE_RECIPE.id);
    expect(withEtag.recipe.id).toBe(SAMPLE_RECIPE.id);
    expect(withEtag.etag).toBe('"rcp-99887766"');

    returnHeader = false;
    const withoutEtag = await fetchAdminRecipeByIdWithEtag(SAMPLE_RECIPE.id);
    expect(withoutEtag.recipe.version).toBe(7);
    expect(withoutEtag.etag).toBeNull();
  });

  it("sends exact If-Match header on publish and reject without sending version in body", async () => {
    const calls: Array<{
      method?: string;
      url?: string;
      ifMatch?: unknown;
      data?: unknown;
    }> = [];

    restoreAdapter = installMockAdapters((config) => {
      const headers = config.headers as { get?: (k: string) => unknown } & Record<
        string,
        unknown
      >;
      const ifMatch =
        typeof headers.get === "function"
          ? headers.get("If-Match")
          : headers["If-Match"];
      calls.push({
        method: config.method,
        url: config.url,
        ifMatch,
        data:
          typeof config.data === "string"
            ? JSON.parse(config.data)
            : config.data,
      });

      if (config.url?.endsWith("/publish")) {
        return buildAxiosResponse(
          config,
          200,
          {
            success: true,
            data: { ...SAMPLE_RECIPE, status: "PUBLISHED", version: 8 },
          },
          { ETag: '"rcp-newpub"' },
        );
      }
      if (config.url?.endsWith("/reject")) {
        return buildAxiosResponse(
          config,
          200,
          {
            success: true,
            data: { ...SAMPLE_RECIPE, status: "REJECTED", version: 8 },
          },
          { ETag: '"rcp-newrej"' },
        );
      }
      throw new Error(`Unexpected request: ${config.url}`);
    });

    const pub = await publishAdminRecipe(SAMPLE_RECIPE.id, '"rcp-opaque-1"');
    expect(pub.etag).toBe('"rcp-newpub"');
    expect(calls[0]).toEqual({
      method: "patch",
      url: `/admin/recipes/${SAMPLE_RECIPE.id}/publish`,
      ifMatch: '"rcp-opaque-1"',
      data: {},
    });

    const rej = await rejectAdminRecipe(SAMPLE_RECIPE.id, '"rcp-opaque-2"', {
      rejectionReason: "  Cần bổ sung định lượng nước mắm.  ",
    });
    expect(rej.etag).toBe('"rcp-newrej"');
    expect(calls[1]).toEqual({
      method: "patch",
      url: `/admin/recipes/${SAMPLE_RECIPE.id}/reject`,
      ifMatch: '"rcp-opaque-2"',
      data: { rejectionReason: "Cần bổ sung định lượng nước mắm." },
    });

    await publishAdminRecipe(SAMPLE_RECIPE.id, null);
    expect(calls[2].ifMatch).toBeUndefined();
  });

  it("fetches paginated moderation logs and normalizes PageMeta", async () => {
    let requestedUrl = "";
    restoreAdapter = installMockAdapters((config) => {
      requestedUrl = config.url ?? "";
      return buildAxiosResponse(config, 200, {
        success: true,
        data: [
          {
            id: "log-1",
            recipeId: SAMPLE_RECIPE.id,
            actor: {
              id: "admin-1",
              username: "mod",
              fullName: "Mod Cookly",
              avatarUrl: null,
              bio: null,
            },
            action: "PUBLISH",
            fromStatus: "PENDING_REVIEW",
            toStatus: "PUBLISHED",
            reason: null,
            createdAt: "2026-12-29T10:00:00Z",
          },
        ],
        meta: {
          page: 1,
          size: 15,
          totalElements: 16,
          totalPages: 2,
          hasNext: false,
        },
      });
    });

    const logs = await fetchAdminRecipeModerationLogs(SAMPLE_RECIPE.id, {
      page: 1,
      size: 15,
    });
    expect(requestedUrl).toBe(
      `/admin/recipes/${SAMPLE_RECIPE.id}/moderation-logs?page=1&size=15`,
    );
    expect(logs.items).toHaveLength(1);
    expect(logs.meta.totalElements).toBe(16);
  });

  it("validates rejectionReason parity with Backend RejectRecipeRequest and NormalizationUtils", () => {
    expect(validateRejectionReasonInput("   ")).toBeTruthy();
    expect(
      validateRejectionReasonInput("a".repeat(MAX_REJECTION_REASON_LENGTH + 1)),
    ).toBeTruthy();
    expect(
      validateRejectionReasonInput("Lỗi <script>alert(1)</script>"),
    ).toBeTruthy();
    expect(
      validateRejectionReasonInput("Xem javascript:alert(1)"),
    ).toBeTruthy();
    expect(
      validateRejectionReasonInput("Cần ghi rõ thời gian ninh xương 90 phút."),
    ).toBeNull();
  });

  it("maps 428, 412, 400 INVALID_IF_MATCH, 409 RECIPE_VERSION_CONFLICT, 422, 429 and network cleanly", () => {
    const dummyConfig = { headers: {} } as never;

    expect(
      mapAdminRecipeError(
        buildAxiosHttpError(dummyConfig, 428, {
          status: 428,
          errorCode: BACKEND_ERROR_CODES.PRECONDITION_REQUIRED,
          message: "If-Match header is required",
        }),
      ).kind,
    ).toBe("PRECONDITION_REQUIRED");

    expect(
      mapAdminRecipeError(
        buildAxiosHttpError(dummyConfig, 412, {
          status: 412,
          errorCode: BACKEND_ERROR_CODES.PRECONDITION_FAILED,
          message: "Recipe modified concurrently",
        }),
      ).kind,
    ).toBe("PRECONDITION_FAILED");

    expect(
      mapAdminRecipeError(
        buildAxiosHttpError(dummyConfig, 400, {
          status: 400,
          errorCode: BACKEND_ERROR_CODES.INVALID_IF_MATCH,
          message: "Invalid strong ETag",
        }),
      ).kind,
    ).toBe("INVALID_IF_MATCH");

    expect(
      mapAdminRecipeError(
        buildAxiosHttpError(dummyConfig, 409, {
          status: 409,
          errorCode: BACKEND_ERROR_CODES.RECIPE_VERSION_CONFLICT,
          message: "Version conflict",
        }),
      ).kind,
    ).toBe("VERSION_CONFLICT");

    expect(
      mapAdminRecipeError(
        buildAxiosHttpError(dummyConfig, 422, {
          status: 422,
          errorCode: BACKEND_ERROR_CODES.RECIPE_INCOMPLETE,
          message: "Incomplete",
        }),
      ).kind,
    ).toBe("INCOMPLETE");

    expect(
      mapAdminRecipeError(
        buildAxiosHttpError(dummyConfig, 422, {
          status: 422,
          errorCode: BACKEND_ERROR_CODES.INVALID_RECIPE_STATE_TRANSITION,
          message: "Invalid state",
        }),
      ).kind,
    ).toBe("STATE_TRANSITION");

    expect(mapAdminRecipeError(buildAxiosNetworkError(dummyConfig)).kind).toBe(
      "NETWORK",
    );
  });

  it("keeps Moderation Queue nav active state disjoint from Recipes and sets accurate breadcrumbs", () => {
    expect(isAdminNavItemActive("/admin/recipes", "/admin/recipes")).toBe(true);
    expect(
      isAdminNavItemActive("/admin/recipes", "/admin/recipes/review"),
    ).toBe(false);
    expect(
      isAdminNavItemActive("/admin/recipes", "/admin/recipes/review/abc"),
    ).toBe(false);
    expect(
      isAdminNavItemActive("/admin/recipes/review", "/admin/recipes/review"),
    ).toBe(true);
    expect(
      isAdminNavItemActive("/admin/recipes/review", "/admin/recipes/review/abc"),
    ).toBe(true);
    expect(
      isAdminNavItemActive("/admin/recipes", "/admin/recipes/abc/history"),
    ).toBe(true);

    expect(getAdminBreadcrumbTitle("/admin/recipes/review")).toBe(
      "Hàng đợi duyệt",
    );
    expect(getAdminBreadcrumbTitle("/admin/recipes/review/123")).toBe(
      "Kiểm duyệt công thức",
    );
    expect(getAdminBreadcrumbTitle("/admin/recipes/123/history")).toBe(
      "Lịch sử kiểm duyệt",
    );
  });
});
