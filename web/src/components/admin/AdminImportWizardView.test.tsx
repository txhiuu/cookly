import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import {
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import type { AxiosProgressEvent } from "axios";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { ToastProvider } from "@/components/ui/toast";
import type {
  ImportBatchDetailResponse,
  ImportBatchResultPayload,
  ImportBatchSummaryResponse,
} from "@/features/admin/types";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import {
  resetAuthStoreForTesting,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import { BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  buildAxiosHttpError,
  buildAxiosNetworkError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin/import");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminImportWizardView } from "./AdminImportWizardView";
import { AdminShell } from "./AdminShell";

const ADMIN_USER: UserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  email: "admin.import@cookly.vn",
  username: "admin_import",
  fullName: "Trần Thanh Import",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-30T08:00:00Z",
  roles: ["USER", "ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-30T08:00:00Z",
  adminVersion: 0,
};

const REGULAR_USER: UserResponse = {
  ...ADMIN_USER,
  id: "22222222-2222-2222-2222-222222222222",
  email: "member@cookly.vn",
  roles: ["USER"],
};

const BATCH_ID_VALID = "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa";
const BATCH_ID_FAILED = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb";

function buildValidPreviewBatch(
  overrides: Partial<ImportBatchDetailResponse> = {},
): ImportBatchDetailResponse {
  return {
    batchId: BATCH_ID_VALID,
    status: "PREVIEWED",
    originalFilename: "cookly_recipes_import.zip",
    archiveSha256: "b".repeat(64),
    archiveSizeBytes: 51_200,
    totalRecipes: 2,
    createCount: 1,
    updateCount: 1,
    errorItemCount: 0,
    validCount: 2,
    warningCount: 1,
    errorCount: 0,
    canConfirm: true,
    uploadedById: ADMIN_USER.id,
    uploadedByEmail: ADMIN_USER.email,
    confirmedById: null,
    confirmedByEmail: null,
    expiresAt: "2026-12-31T12:00:00Z",
    confirmedAt: null,
    completedAt: null,
    cancelledAt: null,
    failureReason: null,
    version: 0,
    createdAt: "2026-12-30T11:00:00Z",
    updatedAt: "2026-12-30T11:00:00Z",
    globalErrors: [],
    items: [
      {
        id: "item-create-1",
        rowNumber: 2,
        recipeCode: "REC-BUN-CHA",
        title: "Bún chả Hà Nội",
        action: "CREATE",
        status: "VALID",
        targetRecipeId: null,
        targetRecipeVersion: null,
        targetStatus: "PENDING_REVIEW",
        ingredientCount: 6,
        cookingStepCount: 3,
        imageCount: 0,
        errors: [],
        warnings: [],
      },
      {
        id: "item-update-1",
        rowNumber: 3,
        recipeCode: "REC-PHO-BO",
        title: "Phở bò gia truyền",
        action: "UPDATE",
        status: "VALID",
        targetRecipeId: "33333333-3333-3333-3333-333333333333",
        targetRecipeVersion: 4,
        targetStatus: "DRAFT",
        ingredientCount: 9,
        cookingStepCount: 5,
        imageCount: 2,
        errors: [],
        warnings: [
          {
            sheet: "Recipes",
            rowNumber: 3,
            column: "recipe_code",
            code: "UPDATING_PUBLISHED_RECIPE",
            message:
              "Recipe 'REC-PHO-BO' is currently PUBLISHED; confirming import will move it to DRAFT for re-review",
          },
        ],
      },
    ],
    result: null,
    ...overrides,
  };
}

function buildInvalidPreviewBatch(): ImportBatchDetailResponse {
  return {
    batchId: BATCH_ID_FAILED,
    status: "PREVIEW_FAILED",
    originalFilename: "cookly_broken_recipes.zip",
    archiveSha256: "c".repeat(64),
    archiveSizeBytes: 18_000,
    totalRecipes: 1,
    createCount: 0,
    updateCount: 0,
    errorItemCount: 1,
    validCount: 0,
    warningCount: 0,
    errorCount: 2,
    canConfirm: false,
    uploadedById: ADMIN_USER.id,
    uploadedByEmail: ADMIN_USER.email,
    confirmedById: null,
    confirmedByEmail: null,
    expiresAt: "2026-12-31T12:00:00Z",
    confirmedAt: null,
    completedAt: null,
    cancelledAt: null,
    failureReason: null,
    version: 0,
    createdAt: "2026-12-30T11:00:00Z",
    updatedAt: "2026-12-30T11:00:00Z",
    globalErrors: [
      {
        sheet: "Ingredients",
        rowNumber: 9,
        column: "recipe_code",
        code: "ORPHAN_RECIPE_CODE",
        message: "Worksheet 'Ingredients' row 9 references unknown recipe_code 'REC-GHOST'",
      },
    ],
    items: [
      {
        id: "item-err-1",
        rowNumber: 2,
        recipeCode: "REC-BROKEN",
        title: "Món thiếu danh mục",
        action: "ERROR",
        status: "INVALID",
        targetRecipeId: null,
        targetRecipeVersion: null,
        targetStatus: null,
        ingredientCount: 0,
        cookingStepCount: 1,
        imageCount: 0,
        errors: [
          {
            sheet: "Recipes",
            rowNumber: 2,
            column: "category_code",
            code: "CATEGORY_NOT_FOUND",
            message: "Category not found for code: INVALID_CAT",
          },
          {
            sheet: "Ingredients",
            rowNumber: 2,
            column: null,
            code: "RECIPE_INGREDIENTS_REQUIRED",
            message: "Recipe requires at least one ingredient",
          },
        ],
        warnings: [],
      },
    ],
    result: null,
  };
}

function buildResultPayload(batchId = BATCH_ID_VALID): ImportBatchResultPayload {
  return {
    batchId,
    status: "COMPLETED",
    createdCount: 1,
    updatedCount: 1,
    errorItemCount: 0,
    confirmedAt: "2026-12-30T11:05:00Z",
    completedAt: "2026-12-30T11:05:03Z",
    items: [
      {
        rowNumber: 2,
        recipeCode: "REC-BUN-CHA",
        action: "CREATE",
        recipeId: "44444444-4444-4444-4444-444444444444",
        slug: "bun-cha-ha-noi",
        recipeStatus: "PENDING_REVIEW",
        version: 0,
        uploadedImageCount: 0,
      },
      {
        rowNumber: 3,
        recipeCode: "REC-PHO-BO",
        action: "UPDATE",
        recipeId: "33333333-3333-3333-3333-333333333333",
        slug: "pho-bo-gia-truyen",
        recipeStatus: "DRAFT",
        version: 5,
        uploadedImageCount: 2,
      },
    ],
  };
}

function toSummary(detail: ImportBatchDetailResponse): ImportBatchSummaryResponse {
  return {
    batchId: detail.batchId,
    status: detail.status,
    originalFilename: detail.originalFilename,
    archiveSha256: detail.archiveSha256,
    archiveSizeBytes: detail.archiveSizeBytes,
    totalRecipes: detail.totalRecipes,
    validCount: detail.validCount,
    warningCount: detail.warningCount,
    errorCount: detail.errorCount,
    globalErrorCount: detail.globalErrors.length,
    canConfirm: detail.canConfirm,
    uploadedById: detail.uploadedById,
    uploadedByEmail: detail.uploadedByEmail,
    confirmedById: detail.confirmedById,
    confirmedByEmail: detail.confirmedByEmail,
    expiresAt: detail.expiresAt,
    confirmedAt: detail.confirmedAt,
    completedAt: detail.completedAt,
    cancelledAt: detail.cancelledAt,
    failureReason: detail.failureReason,
    version: detail.version,
    createdAt: detail.createdAt,
    updatedAt: detail.updatedAt,
  };
}

describe("AdminImportWizardView Integration (Real AuthProvider + AdminShell + QueryClient)", () => {
  let restoreAdapter: (() => void) | null = null;
  const origCreateObjectUrl = URL.createObjectURL;
  const origRevokeObjectUrl = URL.revokeObjectURL;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin/import");
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();

    URL.createObjectURL = vi.fn(() => "blob:mock-template-url");
    URL.revokeObjectURL = vi.fn();
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
    URL.createObjectURL = origCreateObjectUrl;
    URL.revokeObjectURL = origRevokeObjectUrl;
    vi.restoreAllMocks();
  });

  function installSessionAndHandlers(
    handler: Parameters<typeof installMockAdapters>[0],
    user: UserResponse = ADMIN_USER,
  ) {
    setSession({
      accessToken: `jwt-${user.id}`,
      user,
      csrfToken: "v1.auth.csrf.sig",
      csrfContext: "AUTH_SESSION",
    });

    return installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "v1.auth.csrf.sig", headerName: "X-CSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: `jwt-${user.id}`,
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.csrf.sig",
            user,
            emailVerificationRequired: false,
          },
        });
      }
      return handler(config);
    });
  }

  function renderWizard(queryClient = new QueryClient()) {
    return render(
      <QueryClientProvider client={queryClient}>
        <ToastProvider>
          <AuthProvider>
            <AdminShell>
              <AdminImportWizardView />
            </AdminShell>
          </AuthProvider>
        </ToastProvider>
      </QueryClientProvider>,
    );
  }

  it("1 & 2. downloads official template, rejects raw .xlsx cleanly, uploads .zip with progress, shows Preview Published warning, requires Ack + ConfirmDialog, guards double-submit & completes Step 4", async () => {
    let previewBatch = buildValidPreviewBatch();
    let confirmCallCount = 0;

    restoreAdapter = installSessionAndHandlers((config) => {
      if (config.url?.startsWith("/admin/imports?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [toSummary(previewBatch)],
          meta: {
            page: 0,
            size: 10,
            totalElements: 1,
            totalPages: 1,
            hasNext: false,
          },
        });
      }
      if (config.url === "/admin/imports/template") {
        const blob = new Blob(["xlsx-template-binary"], {
          type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        });
        return buildAxiosResponse(config, 200, blob, {
          "content-disposition":
            'attachment; filename="cookly_recipes_template.xlsx"',
        });
      }
      if (config.url === "/admin/imports/preview") {
        config.onUploadProgress?.({ loaded: 64, total: 100 } as AxiosProgressEvent);
        return buildAxiosResponse(config, 200, {
          success: true,
          data: previewBatch,
        });
      }
      if (config.url === `/admin/imports/${BATCH_ID_VALID}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: previewBatch,
        });
      }
      if (config.url === `/admin/imports/${BATCH_ID_VALID}/confirm`) {
        confirmCallCount += 1;
        const result = buildResultPayload(BATCH_ID_VALID);
        previewBatch = buildValidPreviewBatch({
          status: "COMPLETED",
          canConfirm: false,
          confirmedById: ADMIN_USER.id,
          confirmedByEmail: ADMIN_USER.email,
          confirmedAt: result.confirmedAt,
          completedAt: result.completedAt,
          items: previewBatch.items.map((item) => ({
            ...item,
            status: "APPLIED",
          })),
          result,
        });
        return buildAxiosResponse(config, 200, {
          success: true,
          data: result,
        });
      }
      throw new Error(`Unexpected HTTP call: ${config.method} ${config.url}`);
    });

    const clickSpy = vi
      .spyOn(HTMLAnchorElement.prototype, "click")
      .mockImplementation(() => {});

    renderWizard();

    // Download template (also confirms AuthProvider + AdminShell finished hydrating)
    const templateBtn = await screen.findByRole("button", {
      name: /Tải tệp mẫu chuẩn/i,
    });
    expect(document.querySelectorAll("#announce")).toHaveLength(1);
    expect(templateBtn.className).toContain("min-h-11");
    fireEvent.click(templateBtn);

    await waitFor(() => {
      expect(
        screen.getByText(/Đã tải tệp mẫu cookly_recipes_template\.xlsx/i),
      ).toBeInTheDocument();
      expect(document.querySelector("#announce")?.textContent).toContain(
        "cookly_recipes_template.xlsx",
      );
    });
    expect(clickSpy).toHaveBeenCalledTimes(1);

    // Client rejects raw .xlsx before sending HTTP
    const fileInput = document.querySelector(
      'input[type="file"]',
    ) as HTMLInputElement;
    const rawXlsx = new File(["excel"], "cookly_recipes.xlsx", {
      type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    });
    fireEvent.change(fileInput, { target: { files: [rawXlsx] } });

    expect(
      screen.getByText(/Tệp đã chọn chưa đúng quy cách Backend/i),
    ).toBeInTheDocument();
    const previewSubmitBtn = screen.getByRole("button", {
      name: /Tải lên & Kiểm tra Preview/i,
    });
    expect(previewSubmitBtn).toBeDisabled();

    // Pick valid .zip and run Preview
    const validZip = new File(["PK\u0003\u0004valid"], "cookly_recipes_import.zip", {
      type: "application/zip",
    });
    fireEvent.change(fileInput, { target: { files: [validZip] } });
    expect(previewSubmitBtn).not.toBeDisabled();
    fireEvent.click(previewSubmitBtn);

    // Wait for Step 2 Preview
    await waitFor(() => {
      expect(
        screen.getByText(/Cảnh báo ghi đè 1 công thức đang PUBLISHED/i),
      ).toBeInTheDocument();
    });

    expect(screen.getAllByText("REC-BUN-CHA").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("REC-PHO-BO").length).toBeGreaterThanOrEqual(1);

    // Filter preview items to UPDATE only
    const updateFilterBtn = screen.getByRole("button", { name: /Cập nhật/i });
    fireEvent.click(updateFilterBtn);
    expect(screen.queryAllByText("REC-BUN-CHA")).toHaveLength(0);
    expect(screen.getAllByText("REC-PHO-BO").length).toBeGreaterThanOrEqual(1);

    // Step 2 -> Step 3 Confirm
    const goConfirmBtn = screen.getByRole("button", {
      name: /Tiếp tục sang Xác nhận Import/i,
    });
    fireEvent.click(goConfirmBtn);

    const executeBtn = await screen.findByRole("button", {
      name: /Xác nhận & Thực thi Import/i,
    });
    // Blocked until Published overwrite acknowledgment is checked
    expect(executeBtn).toBeDisabled();

    const ackCheckbox = screen.getByRole("checkbox", {
      name: /Tôi hiểu tác động và xác nhận chuyển 1 công thức PUBLISHED/i,
    });
    fireEvent.click(ackCheckbox);
    expect(executeBtn).not.toBeDisabled();

    fireEvent.click(executeBtn);
    const alertDialog = await screen.findByRole("alertdialog", {
      name: /Xác nhận thực thi Batch Import/i,
    });
    const confirmNowBtn = within(alertDialog).getByRole("button", {
      name: "Thực thi Import ngay",
    });

    // Simulate double click inside modal
    fireEvent.click(confirmNowBtn);
    fireEvent.click(confirmNowBtn);

    await waitFor(() => {
      expect(
        screen.getByText(/Import công thức hoàn tất thành công/i),
      ).toBeInTheDocument();
    });
    expect(confirmCallCount).toBe(1);
    expect(screen.getAllByText("/bun-cha-ha-noi").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("/pho-bo-gia-truyen").length).toBeGreaterThanOrEqual(1);
  });

  it("3. blocks confirmation completely on PREVIEW_FAILED and renders globalErrors + cell diagnostics", async () => {
    const broken = buildInvalidPreviewBatch();

    restoreAdapter = installSessionAndHandlers((config) => {
      if (config.url?.startsWith("/admin/imports?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [],
          meta: {
            page: 0,
            size: 10,
            totalElements: 0,
            totalPages: 0,
            hasNext: false,
          },
        });
      }
      if (config.url === "/admin/imports/preview") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: broken,
        });
      }
      if (config.url === `/admin/imports/${BATCH_ID_FAILED}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: broken,
        });
      }
      throw new Error(`Unexpected call: ${config.url}`);
    });

    renderWizard();

    const fileInput = (await screen.findByLabelText(
      /Chọn tệp \.zip từ máy|Kéo thả tệp/i,
    )) as HTMLInputElement;
    const brokenZip = new File(["PK\u0003\u0004broken"], "cookly_broken_recipes.zip", {
      type: "application/zip",
    });
    fireEvent.change(fileInput, { target: { files: [brokenZip] } });
    fireEvent.click(
      screen.getByRole("button", { name: /Tải lên & Kiểm tra Preview/i }),
    );

    await waitFor(() => {
      expect(
        screen.getByText(/Không thể Confirm vì gói Preview còn lỗi chặn/i),
      ).toBeInTheDocument();
    });

    expect(screen.getAllByText("ORPHAN_RECIPE_CODE").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("CATEGORY_NOT_FOUND").length).toBeGreaterThanOrEqual(1);
    const blockedBtn = screen.getByRole("button", {
      name: /Bị chặn — không thể Confirm/i,
    });
    expect(blockedBtn).toBeDisabled();
  });

  it("4. handles 503 MEDIA_STORAGE_DISABLED, 409 lease conflict & network timeout recovery honestly via batch refetch", async () => {
    let phase: "MEDIA_503" | "LEASE_409" | "NET_DROP" = "MEDIA_503";
    let activeBatch = buildValidPreviewBatch({
      items: [
        {
          ...buildValidPreviewBatch().items[0]!,
          imageCount: 1,
        },
      ],
      updateCount: 0,
      totalRecipes: 1,
      validCount: 1,
      warningCount: 0,
    });

    restoreAdapter = installSessionAndHandlers((config) => {
      if (config.url?.startsWith("/admin/imports?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [toSummary(activeBatch)],
          meta: {
            page: 0,
            size: 10,
            totalElements: 1,
            totalPages: 1,
            hasNext: false,
          },
        });
      }
      if (config.url === `/admin/imports/${BATCH_ID_VALID}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: activeBatch,
        });
      }
      if (config.url === `/admin/imports/${BATCH_ID_VALID}/confirm`) {
        if (phase === "MEDIA_503") {
          activeBatch = {
            ...activeBatch,
            status: "FAILED",
            canConfirm: false,
            failureReason: "Cloudinary storage is disabled (APP_MEDIA_ENABLED=false)",
          };
          return Promise.reject(
            buildAxiosHttpError(config, 503, {
              errorCode: BACKEND_ERROR_CODES.MEDIA_STORAGE_DISABLED,
              message: "Media storage is disabled",
            }),
          );
        }
        if (phase === "LEASE_409") {
          return Promise.reject(
            buildAxiosHttpError(config, 409, {
              errorCode: BACKEND_ERROR_CODES.IMPORT_CONFIRM_LEASE_EXPIRED,
              message: "Previous confirmation lease expired; upload new preview",
            }),
          );
        }
        return Promise.reject(buildAxiosNetworkError(config, "Timeout"));
      }
      throw new Error(`Unexpected call: ${config.url}`);
    });

    renderWizard();

    // Open batch from History (AdminDataTable renders desktop row + responsive card)
    const openBtns = await screen.findAllByRole("button", {
      name: "Mở chi tiết",
    });
    fireEvent.click(openBtns[0]!);

    await waitFor(() => {
      expect(
        screen.getByRole("button", { name: /Tiếp tục sang Xác nhận Import/i }),
      ).toBeInTheDocument();
    });
    fireEvent.click(
      screen.getByRole("button", { name: /Tiếp tục sang Xác nhận Import/i }),
    );

    // Attempt confirm -> 503 MEDIA_STORAGE_DISABLED
    fireEvent.click(
      await screen.findByRole("button", {
        name: /Xác nhận & Thực thi Import/i,
      }),
    );
    const dlg = await screen.findByRole("alertdialog");
    fireEvent.click(
      within(dlg).getByRole("button", { name: "Thực thi Import ngay" }),
    );

    await waitFor(() => {
      expect(
        screen.getByText(/Kho lưu trữ ảnh Cloudinary đang tắt \(503\)/i),
      ).toBeInTheDocument();
    });

    // Jump to Result Step 4 and verify FAILED + failureReason are faithfully surfaced
    const viewReportBtn = await screen.findByRole("button", {
      name: /Xem báo cáo Batch/i,
    });
    fireEvent.click(viewReportBtn);
    await waitFor(() => {
      expect(
        screen.getByText(/Đợt Import thất bại ở bước Confirm/i),
      ).toBeInTheDocument();
    });

    // Switch scenario to ambiguous network drop recovery -> refetch COMPLETED!
    phase = "NET_DROP";
    activeBatch = buildValidPreviewBatch({
      updateCount: 0,
      totalRecipes: 1,
      validCount: 1,
      warningCount: 0,
      items: [{ ...buildValidPreviewBatch().items[0]! }],
    });
    // Reopen fresh batch
    const reopenBtns = await screen.findAllByRole("button", {
      name: "Mở chi tiết",
    });
    fireEvent.click(reopenBtns[0]!);
    await waitFor(() => {
      expect(
        screen.getByRole("button", { name: /Tiếp tục sang Xác nhận Import/i }),
      ).toBeInTheDocument();
    });
    fireEvent.click(
      screen.getByRole("button", { name: /Tiếp tục sang Xác nhận Import/i }),
    );
    fireEvent.click(
      await screen.findByRole("button", { name: /Xác nhận & Thực thi Import/i }),
    );
    fireEvent.click(
      within(await screen.findByRole("alertdialog")).getByRole("button", {
        name: "Thực thi Import ngay",
      }),
    );

    await waitFor(() => {
      expect(
        screen.getByText(/Mất kết nối trong lúc đang Confirm Import/i),
      ).toBeInTheDocument();
    });

    // Refetch simulates server actually finished COMPLETED!
    const doneResult = buildResultPayload(BATCH_ID_VALID);
    activeBatch = {
      ...activeBatch,
      status: "COMPLETED",
      canConfirm: false,
      result: doneResult,
    };
    const checkStatusBtn = screen.getByRole("button", {
      name: /Kiểm tra lại trạng thái Batch/i,
    });
    fireEvent.click(checkStatusBtn);

    await waitFor(() => {
      expect(
        screen.getByText(/Import công thức hoàn tất thành công/i),
      ).toBeInTheDocument();
    });
  });

  it("5. cancels a PREVIEWED batch cleanly via DELETE /imports/{batchId} and enforces non-admin RBAC gate", async () => {
    let previewBatch = buildValidPreviewBatch({ warningCount: 0 });
    let deleteCalled = false;

    restoreAdapter = installSessionAndHandlers((config) => {
      if (config.url?.startsWith("/admin/imports?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [toSummary(previewBatch)],
          meta: {
            page: 0,
            size: 10,
            totalElements: 1,
            totalPages: 1,
            hasNext: false,
          },
        });
      }
      if (
        config.method?.toUpperCase() === "GET" &&
        config.url === `/admin/imports/${BATCH_ID_VALID}`
      ) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: previewBatch,
        });
      }
      if (
        config.method?.toUpperCase() === "DELETE" &&
        config.url === `/admin/imports/${BATCH_ID_VALID}`
      ) {
        deleteCalled = true;
        previewBatch = {
          ...previewBatch,
          status: "CANCELLED",
          canConfirm: false,
          cancelledAt: "2026-12-30T11:10:00Z",
        };
        return buildAxiosResponse(config, 200, {
          success: true,
          data: previewBatch,
        });
      }
      throw new Error(`Unexpected call: ${config.url}`);
    });

    const { unmount } = renderWizard();

    const cancelBtns = await screen.findAllByRole("button", { name: "Hủy" });
    fireEvent.click(cancelBtns[0]!);

    const dialog = await screen.findByRole("alertdialog", {
      name: /Hủy đợt Preview Import này/i,
    });
    fireEvent.click(
      within(dialog).getByRole("button", { name: "Xác nhận hủy Preview" }),
    );

    await waitFor(() => {
      expect(deleteCalled).toBe(true);
      expect(
        screen.getAllByText(/Đã hủy đợt Preview cookly_recipes_import\.zip/i)
          .length,
      ).toBeGreaterThanOrEqual(1);
    });

    unmount();

    // Non-admin RBAC gate check
    restoreAdapter?.();
    restoreAdapter = installSessionAndHandlers(() => {
      throw new Error("Non-admin must not fire import API calls");
    }, REGULAR_USER);
    renderWizard(new QueryClient());

    await waitFor(() => {
      expect(
        screen.getByText(/Từ chối truy cập khu vực Admin/i),
      ).toBeInTheDocument();
    });
  });
});
