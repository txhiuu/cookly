import type { AxiosProgressEvent } from "axios";
import { afterEach, describe, expect, it } from "vitest";
import { BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  buildAxiosHttpError,
  buildAxiosNetworkError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";
import {
  buildAdminImportListQueryString,
  cancelRecipeImport,
  confirmRecipeImport,
  DEFAULT_IMPORT_TEMPLATE_FILENAME,
  downloadImportTemplate,
  extractTemplateFilenameFromHeaders,
  fetchImportBatchDetail,
  fetchImportBatches,
  IMPORT_MAX_ARCHIVE_BYTES,
  mapImportApiError,
  previewRecipeImport,
  validateImportArchiveFile,
} from "./admin-imports-api";
import type {
  ImportBatchDetailResponse,
  ImportBatchResultPayload,
  ImportBatchSummaryResponse,
} from "./types";

const SAMPLE_DETAIL: ImportBatchDetailResponse = {
  batchId: "batch-1111-1111-1111-111111111111",
  status: "PREVIEWED",
  originalFilename: "cookly_recipes_import.zip",
  archiveSha256: "a".repeat(64),
  archiveSizeBytes: 24_576,
  totalRecipes: 2,
  createCount: 1,
  updateCount: 1,
  errorItemCount: 0,
  validCount: 2,
  warningCount: 1,
  errorCount: 0,
  canConfirm: true,
  uploadedById: "admin-1",
  uploadedByEmail: "admin@cookly.vn",
  confirmedById: null,
  confirmedByEmail: null,
  expiresAt: "2026-12-31T10:00:00Z",
  confirmedAt: null,
  completedAt: null,
  cancelledAt: null,
  failureReason: null,
  version: 0,
  createdAt: "2026-12-30T10:00:00Z",
  updatedAt: "2026-12-30T10:00:00Z",
  globalErrors: [],
  items: [
    {
      id: "item-1",
      rowNumber: 2,
      recipeCode: "REC-PHO-NEW",
      title: "Phở bò tái chín",
      action: "CREATE",
      status: "VALID",
      targetRecipeId: null,
      targetRecipeVersion: null,
      targetStatus: "PENDING_REVIEW",
      ingredientCount: 8,
      cookingStepCount: 4,
      imageCount: 2,
      errors: [],
      warnings: [],
    },
  ],
  result: null,
};

describe("admin-imports-api", () => {
  let restoreAdapter: (() => void) | null = null;

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
  });

  it("validates client archive UX preconditions accurately (.zip only, non-empty, <= 50 MiB)", () => {
    expect(validateImportArchiveFile(null).ok).toBe(false);

    const xlsxFile = new File(["excel"], "cookly_recipes.xlsx", {
      type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    });
    const xlsxRes = validateImportArchiveFile(xlsxFile);
    expect(xlsxRes.ok).toBe(false);
    expect(xlsxRes.errorMessage).toContain(".zip");

    const emptyZip = new File([], "empty.zip", { type: "application/zip" });
    expect(validateImportArchiveFile(emptyZip).ok).toBe(false);

    const oversizedZip = new File(["x"], "huge.zip", { type: "application/zip" });
    Object.defineProperty(oversizedZip, "size", {
      value: IMPORT_MAX_ARCHIVE_BYTES + 1,
    });
    expect(validateImportArchiveFile(oversizedZip).ok).toBe(false);

    const validZip = new File(["PK\u0003\u0004dummy"], "cookly_recipes_import.zip", {
      type: "application/zip",
    });
    expect(validateImportArchiveFile(validZip)).toEqual({ ok: true });
  });

  it("builds safe sorted query string matching Backend whitelist", () => {
    const qs = buildAdminImportListQueryString({
      status: "PREVIEWED",
      page: 2,
      size: 20,
      sort: "errorCount,desc",
    });
    expect(qs).toContain("status=PREVIEWED");
    expect(qs).toContain("page=2");
    expect(qs).toContain("size=20");
    expect(qs).toContain("sort=errorCount%2Cdesc");
    expect(qs).toContain("sort=id%2Casc");

    const fallback = buildAdminImportListQueryString({
      sort: "maliciousSql;DROP TABLE",
      page: -5,
      size: 500,
    });
    expect(fallback).toContain("page=0");
    expect(fallback).toContain("size=10");
    expect(fallback).toContain("sort=createdAt%2Cdesc");
  });

  it("downloads official XLSX template with blob handling and parses Content-Disposition filename", async () => {
    expect(
      extractTemplateFilenameFromHeaders({
        "content-disposition": 'attachment; filename="cookly_recipes_template.xlsx"',
      }),
    ).toBe("cookly_recipes_template.xlsx");

    expect(
      extractTemplateFilenameFromHeaders({
        "content-disposition": "attachment; filename=evil.exe",
      }),
    ).toBe(DEFAULT_IMPORT_TEMPLATE_FILENAME);

    restoreAdapter = installMockAdapters((config) => {
      expect(config.url).toBe("/admin/imports/template");
      expect(config.responseType).toBe("blob");
      const blob = new Blob(["PK-xlsx-mock"], {
        type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      });
      return buildAxiosResponse(config, 200, blob, {
        "content-disposition": 'attachment; filename="cookly_recipes_template.xlsx"',
        "content-type":
          "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      });
    });

    const result = await downloadImportTemplate();
    expect(result.filename).toBe("cookly_recipes_template.xlsx");
    expect(result.sizeBytes).toBeGreaterThan(0);
  });

  it("uploads single ZIP via FormData to /preview and emits upload progress", async () => {
    const progressValues: number[] = [];
    const zipFile = new File(["PK\u0003\u0004zipcontent"], "cookly_recipes_import.zip", {
      type: "application/zip",
    });

    restoreAdapter = installMockAdapters((config) => {
      expect(config.method?.toUpperCase()).toBe("POST");
      expect(config.url).toBe("/admin/imports/preview");
      expect(config.data).toBeInstanceOf(FormData);
      const fd = config.data as FormData;
      expect(fd.getAll("file")).toHaveLength(1);
      config.onUploadProgress?.({ loaded: 50, total: 100 } as AxiosProgressEvent);
      config.onUploadProgress?.({ loaded: 100, total: 100 } as AxiosProgressEvent);
      return buildAxiosResponse(config, 200, {
        success: true,
        data: SAMPLE_DETAIL,
      });
    });

    const detail = await previewRecipeImport(zipFile, {
      onUploadProgress: (pct) => progressValues.push(pct),
    });

    expect(progressValues).toEqual([50, 100]);
    expect(detail.batchId).toBe(SAMPLE_DETAIL.batchId);
    expect(detail.canConfirm).toBe(true);
  });

  it("executes confirm without inventing body fields, supports cancel, list and detail fetch", async () => {
    const summaryRow: ImportBatchSummaryResponse = {
      batchId: SAMPLE_DETAIL.batchId,
      status: "PREVIEWED",
      originalFilename: SAMPLE_DETAIL.originalFilename,
      archiveSha256: SAMPLE_DETAIL.archiveSha256,
      archiveSizeBytes: SAMPLE_DETAIL.archiveSizeBytes,
      totalRecipes: 2,
      validCount: 2,
      warningCount: 1,
      errorCount: 0,
      globalErrorCount: 0,
      canConfirm: true,
      uploadedById: "admin-1",
      uploadedByEmail: "admin@cookly.vn",
      confirmedById: null,
      confirmedByEmail: null,
      expiresAt: SAMPLE_DETAIL.expiresAt,
      confirmedAt: null,
      completedAt: null,
      cancelledAt: null,
      failureReason: null,
      version: 0,
      createdAt: SAMPLE_DETAIL.createdAt,
      updatedAt: SAMPLE_DETAIL.updatedAt,
    };

    const resultPayload: ImportBatchResultPayload = {
      batchId: SAMPLE_DETAIL.batchId,
      status: "COMPLETED",
      createdCount: 1,
      updatedCount: 1,
      errorItemCount: 0,
      confirmedAt: "2026-12-30T10:05:00Z",
      completedAt: "2026-12-30T10:05:02Z",
      items: [
        {
          rowNumber: 2,
          recipeCode: "REC-PHO-NEW",
          action: "CREATE",
          recipeId: "rec-1",
          slug: "pho-bo-tai-chin",
          recipeStatus: "PENDING_REVIEW",
          version: 0,
          uploadedImageCount: 2,
        },
      ],
    };

    restoreAdapter = installMockAdapters((config) => {
      if (
        config.method?.toUpperCase() === "POST" &&
        config.url === `/admin/imports/${SAMPLE_DETAIL.batchId}/confirm`
      ) {
        expect(config.data).toBeUndefined();
        return buildAxiosResponse(config, 200, {
          success: true,
          data: resultPayload,
        });
      }
      if (
        config.method?.toUpperCase() === "DELETE" &&
        config.url === `/admin/imports/${SAMPLE_DETAIL.batchId}`
      ) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            ...SAMPLE_DETAIL,
            status: "CANCELLED",
            canConfirm: false,
            cancelledAt: "2026-12-30T10:06:00Z",
          },
        });
      }
      if (
        config.method?.toUpperCase() === "GET" &&
        config.url?.startsWith("/admin/imports?")
      ) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [summaryRow],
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
        config.url === `/admin/imports/${SAMPLE_DETAIL.batchId}`
      ) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: SAMPLE_DETAIL,
        });
      }
      throw new Error(`Unexpected request: ${config.method} ${config.url}`);
    });

    const confirmed = await confirmRecipeImport(SAMPLE_DETAIL.batchId);
    expect(confirmed.createdCount).toBe(1);

    const cancelled = await cancelRecipeImport(SAMPLE_DETAIL.batchId);
    expect(cancelled.status).toBe("CANCELLED");

    const list = await fetchImportBatches();
    expect(list.items).toHaveLength(1);

    const detail = await fetchImportBatchDetail(SAMPLE_DETAIL.batchId);
    expect(detail.items[0]?.recipeCode).toBe("REC-PHO-NEW");
  });

  it("maps critical backend errors and confirm network drops accurately", () => {
    const mediaErr = buildAxiosHttpError({} as never, 503, {
      errorCode: BACKEND_ERROR_CODES.MEDIA_STORAGE_DISABLED,
      message: "Cloudinary disabled",
    });
    const mappedMedia = mapImportApiError(mediaErr, "confirm");
    expect(mappedMedia.isMediaDisabled).toBe(true);
    expect(mappedMedia.shouldRefetchBatch).toBe(true);

    const leaseErr = buildAxiosHttpError({} as never, 409, {
      errorCode: BACKEND_ERROR_CODES.IMPORT_CONFIRM_LEASE_EXPIRED,
      message: "Lease expired",
    });
    const mappedLease = mapImportApiError(leaseErr, "confirm");
    expect(mappedLease.requiresReupload).toBe(true);
    expect(mappedLease.shouldRefetchBatch).toBe(true);

    const netDrop = buildAxiosNetworkError({} as never);
    const mappedNet = mapImportApiError(netDrop, "confirm");
    expect(mappedNet.isAmbiguousConfirmOutcome).toBe(true);
    expect(mappedNet.shouldRefetchBatch).toBe(true);

    const rateErr = buildAxiosHttpError(
      {} as never,
      429,
      {
        errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
        message: "Too many import previews",
      },
      { "retry-after": "45" },
    );
    const mappedRate = mapImportApiError(rateErr, "upload");
    expect(mappedRate.isRateLimited).toBe(true);
    expect(mappedRate.retryAfterSeconds).toBe(45);
  });
});
