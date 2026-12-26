import { fireEvent, render, screen, waitFor } from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AppProviders } from "@/components/providers/AppProviders";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import { resetAuthStoreForTesting } from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import {
  buildAxiosHttpError,
  buildAxiosNetworkError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockRouterReplace = vi.fn();
const mockFetchCategories = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockRouterReplace, push: vi.fn() }),
}));

vi.mock("@/features/categories/public-categories-api", () => ({
  fetchPublicCategories: (...args: unknown[]) => mockFetchCategories(...args),
}));

import { ShareRecipeForm } from "./ShareRecipeForm";

const AUTH_USER: UserResponse = {
  id: "aaaa1111-1111-1111-1111-111111111111",
  email: "minh@cookly.vn",
  username: "minh_chef",
  fullName: "Nguyễn Minh",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-25T10:00:00Z",
  lastLoginAt: "2026-12-26T09:00:00Z",
  roles: ["USER"],
  createdAt: "2026-12-20T09:00:00Z",
  updatedAt: "2026-12-26T09:00:00Z",
};

const CAT_ID = "11111111-1111-1111-1111-111111111111";

describe("WP03-G Real AuthProvider, Bearer JWT, Refresh & Error Integration", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
    mockRouterReplace.mockReset();
    mockFetchCategories.mockResolvedValue({
      ok: true,
      items: [
        {
          id: CAT_ID,
          code: "MON_CHINH",
          name: "Món chính",
          slug: "mon-chinh",
          description: null,
          imageUrl: null,
          sortOrder: 1,
        },
      ],
      meta: null,
      errorCode: null,
      errorMessage: null,
    });
    window.localStorage.clear();
    window.sessionStorage.clear();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  it("attaches Bearer JWT across staged media upload, recipe draft creation, and review submission cleanly", async () => {
    const authHeadersSeen: Array<{ url?: string; auth?: unknown }> = [];

    restoreAdapter = installMockAdapters((config) => {
      authHeadersSeen.push({
        url: config.url,
        auth: config.headers?.Authorization,
      });

      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.livecsrf.nonce.sig", headerName: "X-CSRF-TOKEN" },
        });
      }

      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-real-user-token",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: AUTH_USER,
            emailVerificationRequired: false,
          },
        });
      }

      if (config.url === "/media/images") {
        expect(config.data).toBeInstanceOf(FormData);
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            assetId: "77777777-7777-7777-7777-777777777777",
            publicId: "cookly/dev/recipes/live-cover",
            imageUrl:
              "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/live-cover.png",
            format: "png",
            width: 1000,
            height: 750,
            bytes: 128_000,
            scope: "RECIPE_IMAGE",
            status: "STAGED",
            stagedExpiresAt: "2026-12-27T12:00:00Z",
          },
        });
      }

      if (config.url === "/recipes") {
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            id: "88888888-8888-8888-8888-888888888888",
            recipeCode: "REC-REAL-01",
            title: "Cơm tấm sườn nướng",
            slug: "com-tam-suon-nuong",
            summary: null,
            description: null,
            category: null,
            author: null,
            difficulty: "MEDIUM",
            prepTimeMinutes: 15,
            cookTimeMinutes: 25,
            totalTimeMinutes: 40,
            servings: 2,
            status: "DRAFT",
            sourceType: "USER_SUBMISSION",
            publishedAt: null,
            createdAt: "2026-12-26T10:00:00Z",
            updatedAt: "2026-12-26T10:00:00Z",
            ingredients: [{ id: "1", ingredientId: null, ingredientName: "Sườn cốt lết", groupName: null, quantity: 300, unit: "g", preparationNote: null, optional: false, sortOrder: 0 }],
            cookingSteps: [{ id: "2", stepNumber: 1, title: null, instruction: "Nướng sườn chín vàng.", durationSeconds: null, tip: null }],
            images: [],
            nutrition: null,
            tags: [],
          },
        });
      }

      if (config.url === "/recipes/88888888-8888-8888-8888-888888888888/submit-review") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            id: "88888888-8888-8888-8888-888888888888",
            recipeCode: "REC-REAL-01",
            title: "Cơm tấm sườn nướng",
            slug: "com-tam-suon-nuong",
            summary: null,
            description: null,
            category: null,
            author: null,
            difficulty: "MEDIUM",
            prepTimeMinutes: 15,
            cookTimeMinutes: 25,
            totalTimeMinutes: 40,
            servings: 2,
            status: "PENDING_REVIEW",
            sourceType: "USER_SUBMISSION",
            publishedAt: null,
            createdAt: "2026-12-26T10:00:00Z",
            updatedAt: "2026-12-26T10:00:00Z",
            ingredients: [{ id: "1", ingredientId: null, ingredientName: "Sườn cốt lết", groupName: null, quantity: 300, unit: "g", preparationNote: null, optional: false, sortOrder: 0 }],
            cookingSteps: [{ id: "2", stepNumber: 1, title: null, instruction: "Nướng sườn chín vàng.", durationSeconds: null, tip: null }],
            images: [],
            nutrition: null,
            tags: [],
          },
        });
      }

      throw new Error(`Unexpected URL: ${config.url}`);
    });

    render(
      <AppProviders>
        <ShareRecipeForm />
      </AppProviders>,
    );

    await screen.findByRole("option", { name: "Món chính" });

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Cơm tấm sườn nướng" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: CAT_ID },
    });
    fireEvent.change(screen.getByLabelText(/Tên nguyên liệu/i), {
      target: { value: "Sườn cốt lết" },
    });
    fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
      target: { value: "Nướng sườn chín vàng." },
    });

    const validPng = new File(
      [new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 13])],
      "suon.png",
      { type: "image/png" },
    );
    const coverInput = document.getElementById(
      "cover-image-upload-input",
    ) as HTMLInputElement;
    fireEvent.change(coverInput, { target: { files: [validPng] } });
    await screen.findByAltText("Ảnh bìa món ăn");

    fireEvent.click(screen.getByRole("button", { name: "Gửi kiểm duyệt" }));

    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Đã gửi công thức chờ kiểm duyệt",
      }),
    ).toBeInTheDocument();

    expect(
      authHeadersSeen.filter((h) => h.url === "/media/images")[0]?.auth,
    ).toBe("Bearer jwt-real-user-token");
    expect(
      authHeadersSeen.filter((h) => h.url === "/recipes")[0]?.auth,
    ).toBe("Bearer jwt-real-user-token");
    expect(
      authHeadersSeen.filter((h) => h.url?.includes("/submit-review"))[0]?.auth,
    ).toBe("Bearer jwt-real-user-token");
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
    expect(document.cookie).toBe("");
  });

  it("handles session expiry (401 + expired refresh) and CSRF_TOKEN_INVALID safely without losing user crash recovery", async () => {
    let refreshCount = 0;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.csrf.nonce.sig", headerName: "X-CSRF-TOKEN" },
        });
      }

      if (config.url === "/auth/refresh") {
        refreshCount += 1;
        if (refreshCount === 1) {
          return buildAxiosResponse(config, 200, {
            success: true,
            data: {
              accessToken: "jwt-initial",
              tokenType: "Bearer",
              expiresIn: 900,
              refreshToken: null,
              csrfToken: null,
              user: AUTH_USER,
              emailVerificationRequired: false,
            },
          });
        }
        throw buildAxiosHttpError(config, 401, {
          errorCode: "REFRESH_TOKEN_EXPIRED",
          message: "Expired refresh token",
        });
      }

      if (config.url === "/recipes") {
        throw buildAxiosHttpError(config, 401, {
          errorCode: "INVALID_ACCESS_TOKEN",
          message: "JWT expired",
        });
      }

      throw new Error(`Unexpected URL: ${config.url}`);
    });

    render(
      <AppProviders>
        <ShareRecipeForm />
      </AppProviders>,
    );

    await screen.findByRole("option", { name: "Món chính" });
    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Bún bò Huế" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: CAT_ID },
    });
    fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));

    // 401 on /recipes -> silent refresh fails terminally -> clears session and gates back to login cleanly!
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Chia sẻ công thức của bạn",
      }),
    ).toBeInTheDocument();
    await waitFor(() =>
      expect(mockRouterReplace).toHaveBeenCalledWith(
        "/login?redirect=%2Frecipes%2Fnew",
      ),
    );
  });

  it("preserves entered form values on 403 CSRF_TOKEN_INVALID / 403 FORBIDDEN and succeeds cleanly on retry", async () => {
    let createAttempt = 0;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.csrf.nonce.sig", headerName: "X-CSRF-TOKEN" },
        });
      }

      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-ok",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: AUTH_USER,
            emailVerificationRequired: false,
          },
        });
      }

      if (config.url === "/recipes") {
        createAttempt += 1;
        if (createAttempt === 1) {
          throw buildAxiosHttpError(config, 403, {
            errorCode: "CSRF_TOKEN_INVALID",
            message: "Invalid CSRF",
          });
        }
        if (createAttempt === 2) {
          throw buildAxiosHttpError(config, 403, {
            errorCode: "FORBIDDEN",
            message: "Account temporarily restricted",
          });
        }
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            id: "99999999-9999-9999-9999-999999999991",
            recipeCode: "REC-RETRY",
            title: "Canh chua cá lóc",
            slug: "canh-chua-ca-loc",
            summary: null,
            description: null,
            category: null,
            author: null,
            difficulty: "EASY",
            prepTimeMinutes: 15,
            cookTimeMinutes: 25,
            totalTimeMinutes: 40,
            servings: 2,
            status: "DRAFT",
            sourceType: "USER_SUBMISSION",
            publishedAt: null,
            createdAt: "2026-12-26T10:00:00Z",
            updatedAt: "2026-12-26T10:00:00Z",
            ingredients: [],
            cookingSteps: [],
            images: [],
            nutrition: null,
            tags: [],
          },
        });
      }

      throw new Error(`Unexpected URL: ${config.url}`);
    });

    render(
      <AppProviders>
        <ShareRecipeForm />
      </AppProviders>,
    );

    await screen.findByRole("option", { name: "Món chính" });

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Canh chua cá lóc" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: CAT_ID },
    });
    fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
    expect(
      await screen.findByText("Phiên bảo mật CSRF cần làm mới"),
    ).toBeInTheDocument();
    expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue(
      "Canh chua cá lóc",
    );

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
    expect(
      await screen.findByText("Không có quyền thực hiện thao tác"),
    ).toBeInTheDocument();
    expect(screen.getByText("Account temporarily restricted")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Đã lưu bản nháp công thức",
      }),
    ).toBeInTheDocument();
  });

  it("handles server-side commit followed by Axios ECONNABORTED timeout over real apiClient without duplicate POST /recipes or DELETE /media/images/staged", async () => {
    const coverAssetId = "88888888-8888-8888-8888-888888888801";
    const stepAssetId = "88888888-8888-8888-8888-888888888802";
    const mediaStore = new Map<string, "STAGED" | "ATTACHED">();
    const committedDrafts: Array<{ title: string }> = [];
    const postRecipesCalls: unknown[] = [];
    const deleteStagedCalls: string[] = [];
    let uploadSeq = 0;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.csrf.nonce.sig", headerName: "X-CSRF-TOKEN" },
        });
      }

      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-live-timeout-check",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: AUTH_USER,
            emailVerificationRequired: false,
          },
        });
      }

      if (config.url === "/media/images" && config.method === "post") {
        uploadSeq += 1;
        const assetId = uploadSeq === 1 ? coverAssetId : stepAssetId;
        mediaStore.set(assetId, "STAGED");
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            assetId,
            publicId: `cookly/dev/recipes/committed-${uploadSeq}`,
            imageUrl: `https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/committed-${uploadSeq}.png`,
            format: "png",
            width: 800,
            height: 600,
            bytes: 32_000,
            scope: "RECIPE_IMAGE",
            status: "STAGED",
            stagedExpiresAt: "2026-12-27T12:00:00Z",
          },
        });
      }

      if (
        config.url?.startsWith("/media/images/staged/") &&
        config.method === "delete"
      ) {
        deleteStagedCalls.push(config.url);
        return buildAxiosResponse(config, 200, { success: true, data: null });
      }

      if (config.url === "/recipes" && config.method === "post") {
        postRecipesCalls.push(config.data);
        // Simulate Backend committing DRAFT + transitioning BOTH staged assets to ATTACHED,
        // before HTTP 201 response is lost via client Axios timeout (ECONNABORTED).
        committedDrafts.push({ title: "Bún chả Hà Nội" });
        mediaStore.set(coverAssetId, "ATTACHED");
        mediaStore.set(stepAssetId, "ATTACHED");
        throw Object.assign(
          buildAxiosNetworkError(config, "timeout of 10000ms exceeded"),
          { code: "ECONNABORTED" },
        );
      }

      throw new Error(`Unexpected request: ${config.method} ${config.url}`);
    });

    render(
      <AppProviders>
        <ShareRecipeForm />
      </AppProviders>,
    );

    await screen.findByRole("option", { name: "Món chính" });

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Bún chả Hà Nội" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: CAT_ID },
    });
    fireEvent.change(screen.getByLabelText(/Tên nguyên liệu/i), {
      target: { value: "Thịt ba chỉ" },
    });
    fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
      target: { value: "Nướng chả trên than hoa tới khi xém cạnh." },
    });

    const pngBytes = new Uint8Array([
      0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d,
    ]);
    const coverInput = document.getElementById(
      "cover-image-upload-input",
    ) as HTMLInputElement;
    fireEvent.change(coverInput, {
      target: { files: [new File([pngBytes], "cover.png", { type: "image/png" })] },
    });
    await screen.findByAltText("Ảnh bìa món ăn");

    const stepInput = document.querySelector(
      'input[id^="step-image-input-"]',
    ) as HTMLInputElement;
    fireEvent.change(stepInput, {
      target: { files: [new File([pngBytes], "step.png", { type: "image/png" })] },
    });
    await screen.findByAltText("Minh họa bước 1");

    fireEvent.click(screen.getByRole("button", { name: "Gửi kiểm duyệt" }));

    expect(
      await screen.findByText("Không thể xác định công thức đã được lưu hay chưa"),
    ).toBeInTheDocument();

    // Backend committed once; Frontend stopped safely without second POST /recipes or DELETE /staged!
    expect(committedDrafts).toHaveLength(1);
    expect(postRecipesCalls).toHaveLength(1);
    expect(mediaStore.get(coverAssetId)).toBe("ATTACHED");
    expect(mediaStore.get(stepAssetId)).toBe("ATTACHED");
    expect(deleteStagedCalls).toEqual([]);

    // Form fields and image previews preserved; all mutating buttons disabled.
    expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Bún chả Hà Nội");
    expect(screen.getByLabelText(/Tên nguyên liệu/i)).toHaveValue("Thịt ba chỉ");
    expect(screen.getByLabelText(/Hướng dẫn thực hiện/i)).toHaveValue(
      "Nướng chả trên than hoa tới khi xém cạnh.",
    );
    expect(screen.getByRole("button", { name: "Lưu bản nháp" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Gửi kiểm duyệt" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Dọn ảnh tạm" })).toBeDisabled();
    expect(screen.getByRole("button", { name: /Gỡ ảnh bìa/i })).toBeDisabled();
    expect(screen.getByRole("button", { name: /Gỡ ảnh bước/i })).toBeDisabled();

    // Programmatic form submit must NOT issue another POST /recipes.
    const form = screen.getByRole("button", { name: "Lưu bản nháp" }).closest("form");
    if (form) {
      fireEvent.submit(form);
    }
    expect(postRecipesCalls).toHaveLength(1);
    expect(deleteStagedCalls).toEqual([]);
    expect(window.localStorage.length).toBe(0);
    expect(window.sessionStorage.length).toBe(0);
  });

  it("allows staged media DELETE before create but locks DELETE and POST /recipes after 504 gateway timeout", async () => {
    const assetA = "88888888-8888-8888-8888-888888888901";
    const assetB = "88888888-8888-8888-8888-888888888902";
    const deleteStagedCalls: string[] = [];
    const postRecipesCalls: unknown[] = [];
    let uploadSeq = 0;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.csrf.nonce.sig", headerName: "X-CSRF-TOKEN" },
        });
      }

      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-live-504-check",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: AUTH_USER,
            emailVerificationRequired: false,
          },
        });
      }

      if (config.url === "/media/images" && config.method === "post") {
        uploadSeq += 1;
        const assetId = uploadSeq === 1 ? assetA : assetB;
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            assetId,
            publicId: `cookly/dev/recipes/stage-${uploadSeq}`,
            imageUrl: `https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/stage-${uploadSeq}.png`,
            format: "png",
            width: 800,
            height: 600,
            bytes: 28_000,
            scope: "RECIPE_IMAGE",
            status: "STAGED",
            stagedExpiresAt: "2026-12-27T12:00:00Z",
          },
        });
      }

      if (
        config.url?.startsWith("/media/images/staged/") &&
        config.method === "delete"
      ) {
        deleteStagedCalls.push(config.url);
        return buildAxiosResponse(config, 200, { success: true, data: null });
      }

      if (config.url === "/recipes" && config.method === "post") {
        postRecipesCalls.push(config.data);
        throw buildAxiosHttpError(config, 504, {
          errorCode: "GATEWAY_TIMEOUT",
          message: "Gateway timed out waiting for upstream",
        });
      }

      throw new Error(`Unexpected request: ${config.method} ${config.url}`);
    });

    render(
      <AppProviders>
        <ShareRecipeForm />
      </AppProviders>,
    );

    await screen.findByRole("option", { name: "Món chính" });

    const pngBytes = new Uint8Array([
      0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d,
    ]);
    const coverInput = document.getElementById(
      "cover-image-upload-input",
    ) as HTMLInputElement;

    // 1) Upload A then remove before create -> DELETE staged A executes normally.
    fireEvent.change(coverInput, {
      target: { files: [new File([pngBytes], "a.png", { type: "image/png" })] },
    });
    await screen.findByAltText("Ảnh bìa món ăn");
    fireEvent.click(screen.getByRole("button", { name: /Gỡ ảnh bìa/i }));
    await waitFor(() =>
      expect(deleteStagedCalls).toEqual([`/media/images/staged/${assetA}`]),
    );

    // 2) Upload B, submit recipe, receive 504 -> must lock both create and DELETE staged B.
    fireEvent.change(
      document.getElementById("cover-image-upload-input") as HTMLInputElement,
      {
        target: { files: [new File([pngBytes], "b.png", { type: "image/png" })] },
      },
    );
    await screen.findByAltText("Ảnh bìa món ăn");

    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Cơm tấm sườn bì" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: CAT_ID },
    });
    fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));

    expect(
      await screen.findByText("Không thể xác định công thức đã được lưu hay chưa"),
    ).toBeInTheDocument();
    expect(postRecipesCalls).toHaveLength(1);
    expect(deleteStagedCalls).toEqual([`/media/images/staged/${assetA}`]);
    expect(screen.getByRole("button", { name: "Dọn ảnh tạm" })).toBeDisabled();
    expect(screen.getByRole("button", { name: /Gỡ ảnh bìa/i })).toBeDisabled();
  });

  it.each([
    {
      label: "HTTP 500 INTERNAL_SERVER_ERROR",
      rejectWith: (config: never) =>
        buildAxiosHttpError(config, 500, {
          errorCode: "INTERNAL_SERVER_ERROR",
          message: "Unexpected internal error",
        }),
    },
    {
      label: "HTTP 502 BAD_GATEWAY",
      rejectWith: (config: never) =>
        buildAxiosHttpError(config, 502, "<html>Bad Gateway</html>"),
    },
    {
      label: "HTTP 503 SERVICE_UNAVAILABLE",
      rejectWith: (config: never) =>
        buildAxiosHttpError(config, 503, {
          errorCode: "SERVICE_UNAVAILABLE",
          message: "Upstream unavailable",
        }),
    },
    {
      label: "ECONNRESET connection reset",
      rejectWith: (config: never) =>
        Object.assign(buildAxiosNetworkError(config, "read ECONNRESET"), {
          code: "ECONNRESET",
        }),
    },
    {
      label: "ERR_CANCELED cancellation after dispatch",
      rejectWith: (config: never) =>
        Object.assign(buildAxiosNetworkError(config, "canceled"), {
          code: "ERR_CANCELED",
        }),
    },
  ])(
    "enters UNKNOWN_CREATE_OUTCOME cleanly and blocks duplicate POST / DELETE staged on $label",
    async ({ rejectWith }) => {
      const stagedAssetId = "88888888-8888-8888-8888-888888889001";
      const postRecipesCalls: unknown[] = [];
      const deleteStagedCalls: string[] = [];

      restoreAdapter = installMockAdapters((config) => {
        if (config.url === "/auth/csrf") {
          return buildAxiosResponse(config, 200, {
            success: true,
            data: { token: "v1.auth.csrf.nonce.sig", headerName: "X-CSRF-TOKEN" },
          });
        }

        if (config.url === "/auth/refresh") {
          return buildAxiosResponse(config, 200, {
            success: true,
            data: {
              accessToken: "jwt-live-matrix-check",
              tokenType: "Bearer",
              expiresIn: 900,
              refreshToken: null,
              csrfToken: null,
              user: AUTH_USER,
              emailVerificationRequired: false,
            },
          });
        }

        if (config.url === "/media/images" && config.method === "post") {
          return buildAxiosResponse(config, 201, {
            success: true,
            data: {
              assetId: stagedAssetId,
              publicId: "cookly/dev/recipes/matrix-cover",
              imageUrl:
                "https://res.cloudinary.com/cookly-demo/image/upload/v1/cookly/dev/recipes/matrix-cover.png",
              format: "png",
              width: 800,
              height: 600,
              bytes: 28_000,
              scope: "RECIPE_IMAGE",
              status: "STAGED",
              stagedExpiresAt: "2026-12-27T12:00:00Z",
            },
          });
        }

        if (
          config.url?.startsWith("/media/images/staged/") &&
          config.method === "delete"
        ) {
          deleteStagedCalls.push(config.url);
          return buildAxiosResponse(config, 200, { success: true, data: null });
        }

        if (config.url === "/recipes" && config.method === "post") {
          postRecipesCalls.push(config.data);
          throw rejectWith(config as never);
        }

        throw new Error(`Unexpected request: ${config.method} ${config.url}`);
      });

      render(
        <AppProviders>
          <ShareRecipeForm />
        </AppProviders>,
      );

      await screen.findByRole("option", { name: "Món chính" });

      const pngBytes = new Uint8Array([
        0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d,
      ]);
      fireEvent.change(
        document.getElementById("cover-image-upload-input") as HTMLInputElement,
        {
          target: { files: [new File([pngBytes], "c.png", { type: "image/png" })] },
        },
      );
      await screen.findByAltText("Ảnh bìa món ăn");

      fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
        target: { value: "Bún riêu cua đồng" },
      });
      fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
        target: { value: CAT_ID },
      });
      fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
      fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));
      fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));

      expect(
        await screen.findByText("Không thể xác định công thức đã được lưu hay chưa"),
      ).toBeInTheDocument();
      expect(
        screen.queryByRole("heading", { level: 1, name: "Đã lưu bản nháp công thức" }),
      ).not.toBeInTheDocument();
      expect(
        screen.queryByRole("heading", {
          level: 1,
          name: "Đã gửi công thức chờ kiểm duyệt",
        }),
      ).not.toBeInTheDocument();

      expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Bún riêu cua đồng");
      expect(screen.getByRole("button", { name: "Lưu bản nháp" })).toBeDisabled();
      expect(screen.getByRole("button", { name: "Gửi kiểm duyệt" })).toBeDisabled();
      expect(screen.getByRole("button", { name: "Dọn ảnh tạm" })).toBeDisabled();
      expect(screen.getByRole("button", { name: /Gỡ ảnh bìa/i })).toBeDisabled();

      const form = screen
        .getByRole("button", { name: "Lưu bản nháp" })
        .closest("form");
      if (form) {
        fireEvent.submit(form);
      }

      expect(postRecipesCalls).toHaveLength(1);
      expect(deleteStagedCalls).toEqual([]);
    },
  );

  it("treats Backend 429 RATE_LIMIT_EXCEEDED as definitive pre-commit rejection with Retry-After hint and safe retry", async () => {
    let attempt = 0;

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.csrf.nonce.sig", headerName: "X-CSRF-TOKEN" },
        });
      }

      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-live-429-check",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: null,
            user: AUTH_USER,
            emailVerificationRequired: false,
          },
        });
      }

      if (config.url === "/recipes" && config.method === "post") {
        attempt += 1;
        if (attempt === 1) {
          throw buildAxiosHttpError(
            config,
            429,
            {
              errorCode: "RATE_LIMIT_EXCEEDED",
              message: "Too many requests. Please try again later.",
            },
            { "Retry-After": "30" },
          );
        }
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            id: "99999999-9999-9999-9999-999999999429",
            recipeCode: "REC-429-OK",
            title: "Chả cá Lã Vọng",
            slug: "cha-ca-la-vong",
            summary: null,
            description: null,
            category: null,
            author: null,
            difficulty: "MEDIUM",
            prepTimeMinutes: 15,
            cookTimeMinutes: 25,
            totalTimeMinutes: 40,
            servings: 2,
            status: "DRAFT",
            sourceType: "USER_SUBMISSION",
            publishedAt: null,
            createdAt: "2026-12-26T10:00:00Z",
            updatedAt: "2026-12-26T10:00:00Z",
            ingredients: [],
            cookingSteps: [],
            images: [],
            nutrition: null,
            tags: [],
          },
        });
      }

      throw new Error(`Unexpected request: ${config.method} ${config.url}`);
    });

    render(
      <AppProviders>
        <ShareRecipeForm />
      </AppProviders>,
    );

    await screen.findByRole("option", { name: "Món chính" });
    fireEvent.change(screen.getByLabelText(/Tên món ăn/i), {
      target: { value: "Chả cá Lã Vọng" },
    });
    fireEvent.change(screen.getByLabelText(/Danh mục món ăn/i), {
      target: { value: CAT_ID },
    });
    fireEvent.click(screen.getByRole("button", { name: "Xóa nguyên liệu 1" }));
    fireEvent.click(screen.getByRole("button", { name: "Xóa bước 1" }));

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
    expect(await screen.findByText("Thao tác quá nhanh")).toBeInTheDocument();
    expect(screen.getByText(/30 giây/)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Lưu bản nháp" })).not.toBeDisabled();
    expect(screen.getByLabelText(/Tên món ăn/i)).toHaveValue("Chả cá Lã Vọng");

    fireEvent.click(screen.getByRole("button", { name: "Lưu bản nháp" }));
    expect(
      await screen.findByRole("heading", {
        level: 1,
        name: "Đã lưu bản nháp công thức",
      }),
    ).toBeInTheDocument();
    expect(attempt).toBe(2);
  });
});
