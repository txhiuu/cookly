import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { AxiosResponse, InternalAxiosRequestConfig } from "axios";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AuthProvider } from "@/components/providers/AuthProvider";
import { ToastProvider } from "@/components/ui/toast";
import { resetAuthServiceForTesting } from "@/features/auth/auth-service";
import { resetCsrfManagerForTesting } from "@/features/auth/csrf-service";
import { resetRefreshManagerForTesting } from "@/features/auth/refresh-manager";
import {
  resetAuthStoreForTesting,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import { MAX_MEDIA_FILE_SIZE_BYTES } from "@/features/media/media-api";
import { queryKeys } from "@/lib/query-keys";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin/ingredients");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminAccessGate } from "./AdminAccessGate";
import { AdminIngredientsView } from "./AdminIngredientsView";
import { AdminShell } from "./AdminShell";

const ADMIN_USER: UserResponse = {
  id: "admin-ing-1",
  email: "admin.ing@cookly.vn",
  username: "admin_ing",
  fullName: "Quản trị Nguyên liệu",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-27T08:00:00Z",
  roles: ["USER", "ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-27T08:00:00Z",
};

const ING_BEEF = {
  id: "ing-1111",
  code: "THIT_BO_THAN",
  name: "Thịt bò thăn",
  normalizedName: "thit bo than",
  ingredientGroup: "MEAT_SEAFOOD",
  defaultUnit: "gram",
  allowedUnits: ["gram", "kg", "lạng"],
  imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/attached_beef.jpg",
  imagePublicId: "cookly/dev/ingredients/attached_beef",
  active: true,
  createdAt: "2026-12-20T08:00:00Z",
  updatedAt: "2026-12-26T09:15:00Z",
};

const ING_GARLIC = {
  id: "ing-2222",
  code: "TOI_TA",
  name: "Tỏi tía",
  normalizedName: "toi tia",
  ingredientGroup: "SPICE",
  defaultUnit: "tép",
  allowedUnits: ["tép", "củ", "gram"],
  imageUrl: null,
  imagePublicId: null,
  active: false,
  createdAt: "2026-12-21T08:00:00Z",
  updatedAt: "2026-12-25T10:00:00Z",
};

const PNG_MAGIC = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

function makePngFile(name = "ing.png", sizeOverride?: number): File {
  const file = new File([PNG_MAGIC.slice().buffer], name, { type: "image/png" });
  if (typeof sizeOverride === "number") {
    Object.defineProperty(file, "size", { value: sizeOverride });
  }
  return file;
}

function parseRequestBody<T = Record<string, unknown>>(data: unknown): T {
  if (typeof data === "string") {
    return JSON.parse(data) as T;
  }
  return (data ?? {}) as T;
}

describe("WP04-D2B AdminIngredientsView Integration", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    vi.useRealTimers();
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin/ingredients");
    document.body.style.overflow = "";
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    vi.useRealTimers();
    document.body.style.overflow = "";
    restoreAdapter?.();
    restoreAdapter = null;
  });

  function installAuthenticatedAdminMocks(
    handler: (
      config: InternalAxiosRequestConfig,
    ) => AxiosResponse | Promise<AxiosResponse>,
    activeUser: UserResponse = ADMIN_USER,
  ) {
    setSession({
      accessToken: `jwt-${activeUser.id}`,
      user: activeUser,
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
            accessToken: `jwt-${activeUser.id}`,
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.csrf.sig",
            user: activeUser,
            emailVerificationRequired: false,
          },
        });
      }
      if (config.url === "/auth/logout") {
        return buildAxiosResponse(config, 200, {
          success: true,
          message: "Logged out",
        });
      }
      return handler(config);
    });
  }

  function renderIngredientsPage(queryClient = new QueryClient()) {
    return {
      queryClient,
      ...render(
        <QueryClientProvider client={queryClient}>
          <AuthProvider>
            <ToastProvider>
              <AdminAccessGate>
                <AdminShell>
                  <AdminIngredientsView />
                </AdminShell>
              </AdminAccessGate>
            </ToastProvider>
          </AuthProvider>
        </QueryClientProvider>,
      ),
    };
  }

  it(
    "handles initial ErrorState retry, 1-char and >100-char search guards without API calls, pg_trgm sort lock & inactive unlock, group filter, and pagination",
    async () => {
    const requestedUrls: string[] = [];
    let failFirstLoad = true;

    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      requestedUrls.push(url);
      if (url.startsWith("/admin/ingredients?")) {
        if (failFirstLoad) {
          failFirstLoad = false;
          throw buildAxiosHttpError(config, 500, {
            errorCode: "INTERNAL_SERVER_ERROR",
            message: "Database hiccup",
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [ING_BEEF, ING_GARLIC],
          meta: {
            page: url.includes("page=1") ? 1 : 0,
            size: 10,
            totalElements: 12,
            totalPages: 2,
            hasNext: !url.includes("page=1"),
          },
        });
      }
      return buildAxiosResponse(config, 404, { success: false });
    });

    renderIngredientsPage();

    // Error state and working Retry button
    await screen.findByText("Không thể hoàn tất thao tác nguyên liệu");
    fireEvent.click(screen.getByRole("button", { name: "Thử lại" }));

    await screen.findAllByText("Thịt bò thăn");
    expect(screen.getAllByText("thit bo than").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("THIT_BO_THAN").length).toBeGreaterThanOrEqual(1);
    expect(screen.getAllByText("Thịt & Hải sản").length).toBeGreaterThanOrEqual(1);

    // 1-character search guard -> shows guidance AND fires ZERO API calls
    const countBeforeOneChar = requestedUrls.length;
    const searchInput = screen.getByLabelText("Từ khóa tìm kiếm");
    fireEvent.change(searchInput, { target: { value: "b" } });
    expect(
      screen.getByText(/Nhập từ 2 ký tự trở lên để tìm/i),
    ).toBeInTheDocument();

    await act(async () => {
      await new Promise((r) => setTimeout(r, 380));
    });
    expect(requestedUrls.length).toBe(countBeforeOneChar);

    // >100-character search guard -> shows alert, aria-invalid="true", fires ZERO API calls
    fireEvent.change(searchInput, { target: { value: "x".repeat(101) } });
    expect(searchInput).toHaveAttribute("aria-invalid", "true");
    expect(
      screen.getByText(/Từ khóa tìm kiếm tối đa 100 ký tự/i),
    ).toBeInTheDocument();
    await act(async () => {
      await new Promise((r) => setTimeout(r, 380));
    });
    expect(requestedUrls.length).toBe(countBeforeOneChar);

    // Valid 2-character search -> triggers debounced API call & locks Sort selector to pg_trgm mode
    const sortSelect = screen.getByLabelText("Sắp xếp") as HTMLSelectElement;
    expect(sortSelect).not.toBeDisabled();

    fireEvent.change(searchInput, { target: { value: "  bò  " } });
    await waitFor(() => {
      expect(
        requestedUrls.some((url) => url.includes("q=b%C3%B2")),
      ).toBe(true);
    });

    expect(sortSelect).toBeDisabled();
    expect(sortSelect.value).toBe("__pg_trgm__");
    expect(
      screen.getByText(/Độ khớp tìm kiếm \(pg_trgm\)/i, { selector: "strong" }),
    ).toBeInTheDocument();

    // Switching Trạng thái -> "inactive" (active=false) MUST unlock Sort selector cleanly
    const activeSelect = screen.getByLabelText("Trạng thái");
    fireEvent.change(activeSelect, { target: { value: "inactive" } });
    await waitFor(() => {
      expect(
        requestedUrls.some(
          (url) =>
            url.includes("q=b%C3%B2") &&
            url.includes("active=false") &&
            url.includes("sort=name%2Casc"),
        ),
      ).toBe(true);
    });
    expect(sortSelect).not.toBeDisabled();

    // Group filter uses real Backend enum code
    const groupSelect = screen.getByLabelText("Nhóm nguyên liệu");
    expect(within(groupSelect).getAllByRole("option")).toHaveLength(13); // ALL + 12 enum groups
    fireEvent.change(groupSelect, { target: { value: "MEAT_SEAFOOD" } });
    await waitFor(() => {
      expect(
        requestedUrls.some((url) => url.includes("ingredientGroup=MEAT_SEAFOOD")),
      ).toBe(true);
    });

    // Pagination Next -> page=1
    fireEvent.click(screen.getByRole("button", { name: "Sau" }));
    await waitFor(() => {
      expect(requestedUrls.some((url) => url.includes("page=1"))).toBe(true);
    });
  },
  15_000,
  );

  it("validates fields, previews normalizedName, enforces defaultUnit first on payload, maps 409 conflicts inline, and guards dirty discard with focus restore", async () => {
    const queryClient = new QueryClient();
    await queryClient.prefetchQuery({
      queryKey: queryKeys.admin.dashboard(),
      queryFn: async () => ({ cached: true }),
    });

    const createPayloads: Array<Record<string, unknown>> = [];
    let forceDuplicateConflict = true;

    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      const method = (config.method ?? "GET").toUpperCase();

      if (method === "GET" && url.startsWith("/admin/ingredients?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [ING_BEEF],
          meta: { page: 0, size: 10, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (method === "POST" && url === "/admin/ingredients") {
        const body = parseRequestBody(config.data);
        createPayloads.push(body);
        if (forceDuplicateConflict) {
          forceDuplicateConflict = false;
          throw buildAxiosHttpError(config, 409, {
            errorCode: "INGREDIENT_NAME_ALREADY_EXISTS",
            message: "Duplicate normalizedName",
          });
        }
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            id: "ing-created-1",
            code: String(body.code).toUpperCase(),
            name: body.name,
            normalizedName: "ot hiem do",
            ingredientGroup: body.ingredientGroup,
            defaultUnit: body.defaultUnit,
            allowedUnits: body.allowedUnits,
            imageUrl: null,
            imagePublicId: null,
            active: true,
            createdAt: "2026-12-27T10:00:00Z",
            updatedAt: "2026-12-27T10:00:00Z",
          },
        });
      }
      return buildAxiosResponse(config, 404, { success: false });
    });

    renderIngredientsPage(queryClient);
    await screen.findAllByText("Thịt bò thăn");

    const createBtn = screen.getByRole("button", { name: "Tạo nguyên liệu" });
    createBtn.focus();
    fireEvent.click(createBtn);

    const dialog = await screen.findByRole("dialog", {
      name: "Tạo nguyên liệu chuẩn mới",
    });

    // Required defaultUnit validation triggers when empty
    fireEvent.change(within(dialog).getByLabelText(/Mã nguyên liệu/i), {
      target: { value: "ot_hiem_do" },
    });
    fireEvent.change(within(dialog).getByLabelText(/Tên nguyên liệu/i), {
      target: { value: "  Ớt hiểm   Đỏ  " },
    });
    expect(within(dialog).getByText("ot hiem do")).toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole("button", { name: "Tạo nguyên liệu" }));
    await screen.findByText("Đơn vị mặc định không được để trống.");

    // Fill defaultUnit "gram", blur to register, add "kg", then change defaultUnit to "quả"
    // -> preserves "gram" & "kg" while putting "quả" FIRST!
    const defaultUnitInput = within(dialog).getByLabelText(/Đơn vị mặc định/i);
    fireEvent.change(defaultUnitInput, { target: { value: "gram" } });
    fireEvent.blur(defaultUnitInput);

    const unitTagInput = within(dialog).getByPlaceholderText(
      "VD: kg, lạng, thìa canh...",
    );
    fireEvent.change(unitTagInput, { target: { value: "kg" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Thêm đơn vị" }));

    fireEvent.change(defaultUnitInput, { target: { value: "quả" } });
    fireEvent.blur(defaultUnitInput);

    fireEvent.change(within(dialog).getByLabelText(/Nhóm nguyên liệu/i), {
      target: { value: "VEGETABLE" },
    });

    // Submit -> hits 409 INGREDIENT_NAME_ALREADY_EXISTS inline on Name field & banner
    fireEvent.click(within(dialog).getByRole("button", { name: "Tạo nguyên liệu" }));
    await waitFor(() => {
      expect(
        within(dialog).getAllByText(
          "Tên chuẩn hóa không dấu đã trùng với một nguyên liệu hoặc tên đồng nghĩa đang tồn tại.",
        ).length,
      ).toBeGreaterThanOrEqual(2);
    });
    expect(within(dialog).getByLabelText(/Tên nguyên liệu/i)).toHaveAttribute(
      "aria-invalid",
      "true",
    );

    // Verify dirty drawer Escape -> ConfirmDialog -> second Escape preserves form -> retry save succeeds
    fireEvent.keyDown(document, { key: "Escape" });
    const confirmDirty = await screen.findByRole("alertdialog", {
      name: "Hủy các thay đổi chưa lưu?",
    });
    fireEvent.keyDown(document, { key: "Escape" });
    expect(confirmDirty).not.toBeInTheDocument();

    fireEvent.click(within(dialog).getByRole("button", { name: "Tạo nguyên liệu" }));
    await waitFor(() => {
      expect(screen.queryByRole("dialog")).toBeNull();
    });

    expect(createPayloads).toHaveLength(2);
    expect(createPayloads[1]).toMatchObject({
      code: "ot_hiem_do",
      name: "Ớt hiểm Đỏ",
      ingredientGroup: "VEGETABLE",
      defaultUnit: "quả",
      allowedUnits: ["quả", "gram", "kg"],
    });
    expect(
      queryClient.getQueryState(queryKeys.admin.dashboard())?.isInvalidated,
    ).toBe(true);

    // Re-open dirty and confirm discard restores focus cleanly to createBtn
    fireEvent.click(createBtn);
    const secondDialog = await screen.findByRole("dialog", {
      name: "Tạo nguyên liệu chuẩn mới",
    });
    fireEvent.change(within(secondDialog).getByLabelText(/Mã nguyên liệu/i), {
      target: { value: "TEMP" },
    });
    fireEvent.keyDown(document, { key: "Escape" });
    const discardDialog = await screen.findByRole("alertdialog", {
      name: "Hủy các thay đổi chưa lưu?",
    });
    fireEvent.click(within(discardDialog).getByRole("button", { name: "Hủy thay đổi" }));
    await waitFor(() => {
      expect(screen.queryByRole("dialog")).toBeNull();
    });
    expect(document.activeElement).toBe(createBtn);
  });

  it("enforces complete INGREDIENT_IMAGE lifecycle: 503 handling, validation, save retry retain, cancel discard, edit ATTACHED preservation & replacement", async () => {
    const uploadCalls: Array<{ scope: FormDataEntryValue | null }> = [];
    const discardedIds: string[] = [];
    const updatePayloads: Array<Record<string, unknown>> = [];
    let failSaveWith400 = true;
    let failUpload503 = true;

    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      const method = (config.method ?? "GET").toUpperCase();

      if (method === "GET" && url.startsWith("/admin/ingredients?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [ING_BEEF],
          meta: { page: 0, size: 10, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (method === "GET" && url === `/admin/ingredients/${ING_BEEF.id}`) {
        return buildAxiosResponse(config, 200, { success: true, data: ING_BEEF });
      }
      if (method === "POST" && url === "/media/images") {
        const fd = config.data as FormData;
        uploadCalls.push({ scope: fd.get("scope") });
        if (failUpload503) {
          failUpload503 = false;
          throw buildAxiosHttpError(config, 503, {
            errorCode: "MEDIA_STORAGE_DISABLED",
            message: "Media storage is disabled",
          });
        }
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            assetId: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            publicId: "cookly/dev/ingredients/staged_new",
            imageUrl:
              "https://res.cloudinary.com/demo/image/upload/v1/staged_new.png",
            format: "png",
            width: 600,
            height: 600,
            bytes: 3456,
            scope: "INGREDIENT_IMAGE",
            status: "STAGED",
            stagedExpiresAt: "2026-12-27T12:00:00Z",
          },
        });
      }
      if (method === "DELETE" && url.startsWith("/media/images/staged/")) {
        discardedIds.push(url.split("/").pop() ?? "");
        return buildAxiosResponse(config, 200, { success: true });
      }
      if (method === "PUT" && url === `/admin/ingredients/${ING_BEEF.id}`) {
        const body = parseRequestBody(config.data);
        updatePayloads.push(body);
        if (failSaveWith400) {
          failSaveWith400 = false;
          throw buildAxiosHttpError(config, 400, {
            errorCode: "VALIDATION_ERROR",
            message: "Invalid name",
            fieldErrors: [{ field: "name", message: "Tên không hợp lệ" }],
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            ...ING_BEEF,
            imageUrl: body.imageUrl,
            imagePublicId: body.imagePublicId,
            updatedAt: "2026-12-27T11:30:00Z",
          },
        });
      }
      return buildAxiosResponse(config, 404, { success: false });
    });

    renderIngredientsPage();
    await screen.findAllByText("Thịt bò thăn");

    // 1. Open Edit with existing ATTACHED image -> close clean -> zero DELETE /staged
    const editBtn = screen.getAllByRole("button", {
      name: "Sửa nguyên liệu Thịt bò thăn",
    })[0];
    fireEvent.click(editBtn);
    let dialog = await screen.findByRole("dialog", {
      name: /Chỉnh sửa nguyên liệu: THIT_BO_THAN/i,
    });
    expect(within(dialog).getByText("Ảnh đã gắn (ATTACHED)")).toBeInTheDocument();

    // Client validation rejects SVG & oversized files before upload API
    const fileInput = within(dialog).getByLabelText("Chọn tệp ảnh nguyên liệu");
    const svgFile = new File(["<svg/>"], "bad.svg", { type: "image/svg+xml" });
    fireEvent.change(fileInput, { target: { files: [svgFile] } });
    await within(dialog).findByText(/Chỉ hỗ trợ định dạng ảnh JPEG, PNG hoặc WebP tĩnh/i);

    const bigFile = makePngFile("huge.png", MAX_MEDIA_FILE_SIZE_BYTES + 10);
    fireEvent.change(fileInput, { target: { files: [bigFile] } });
    await within(dialog).findByText(/vượt quá giới hạn tối đa 5 MB/i);
    expect(uploadCalls).toHaveLength(0);

    // Cancel edit -> ATTACHED asset MUST NOT be discarded
    fireEvent.click(within(dialog).getByRole("button", { name: "Hủy" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(discardedIds).toHaveLength(0);

    // 2. Re-open Edit -> test real 503 Media Storage Disabled preserves existing image & form state
    fireEvent.click(editBtn);
    dialog = await screen.findByRole("dialog");
    const fileInput2 = within(dialog).getByLabelText("Chọn tệp ảnh nguyên liệu");
    fireEvent.change(fileInput2, { target: { files: [makePngFile()] } });
    await within(dialog).findByText("Media storage is disabled");
    expect(within(dialog).getByText("Ảnh đã gắn (ATTACHED)")).toBeInTheDocument();
    expect(uploadCalls).toEqual([{ scope: "INGREDIENT_IMAGE" }]);

    // 3. Retry upload -> succeeds -> staged image replaces preview -> Save fails 400 -> STAGED asset RETAINED -> retry PUT succeeds without DELETE /staged
    fireEvent.change(fileInput2, { target: { files: [makePngFile("ok.png")] } });
    await within(dialog).findByText("Ảnh tạm (STAGED)");

    fireEvent.click(within(dialog).getByRole("button", { name: "Lưu thay đổi" }));
    await within(dialog).findByText("Tên không hợp lệ");
    // Crucial safety invariant: failed save MUST NOT delete staged asset
    expect(discardedIds).toHaveLength(0);

    fireEvent.click(within(dialog).getByRole("button", { name: "Lưu thay đổi" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(discardedIds).toHaveLength(0);
    expect(updatePayloads[1]).toMatchObject({
      imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/staged_new.png",
      imagePublicId: "cookly/dev/ingredients/staged_new",
    });

    // 4. Open Edit -> upload staged asset -> discard via cancel -> MUST delete staged asset once
    fireEvent.click(editBtn);
    dialog = await screen.findByRole("dialog");
    const fileInput3 = within(dialog).getByLabelText("Chọn tệp ảnh nguyên liệu");
    fireEvent.change(fileInput3, { target: { files: [makePngFile("orphan.png")] } });
    await within(dialog).findByText("Ảnh tạm (STAGED)");

    fireEvent.keyDown(document, { key: "Escape" });
    const confirmDiscard = await screen.findByRole("alertdialog", {
      name: "Hủy các thay đổi chưa lưu?",
    });
    fireEvent.click(within(confirmDiscard).getByRole("button", { name: "Hủy thay đổi" }));
    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(discardedIds).toEqual(["aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"]);
  });

  it("separates status toggle from soft delete, handles 409 INGREDIENT_IN_USE with Tắt hiển thị ngay, and escalates 403", async () => {
    const patchCalls: Array<boolean> = [];
    const deleteCalls: string[] = [];
    let forceForbiddenOnToggle = false;

    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      const method = (config.method ?? "GET").toUpperCase();

      if (method === "GET" && url.startsWith("/admin/ingredients?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [ING_BEEF, ING_GARLIC],
          meta: { page: 0, size: 10, totalElements: 2, totalPages: 1, hasNext: false },
        });
      }
      if (method === "PATCH" && url.endsWith("/status")) {
        if (forceForbiddenOnToggle) {
          throw buildAxiosHttpError(config, 403, {
            errorCode: "FORBIDDEN",
            message: "ROLE_ADMIN revoked",
          });
        }
        const body = parseRequestBody<{ active: boolean }>(config.data);
        patchCalls.push(body.active);
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { ...ING_BEEF, active: body.active },
        });
      }
      if (method === "DELETE" && url === `/admin/ingredients/${ING_BEEF.id}`) {
        deleteCalls.push(ING_BEEF.id);
        throw buildAxiosHttpError(config, 409, {
          errorCode: "INGREDIENT_IN_USE",
          message: "Ingredient cannot be deleted while referenced by active recipes",
        });
      }
      return buildAxiosResponse(config, 404, { success: false });
    });

    renderIngredientsPage();
    await screen.findAllByText("Thịt bò thăn");

    // Soft Delete -> 409 INGREDIENT_IN_USE keeps ConfirmDialog open & disables confirm button
    fireEvent.click(
      screen.getAllByRole("button", {
        name: "Xóa mềm nguyên liệu Thịt bò thăn",
      })[0],
    );
    const confirmDialog = await screen.findByRole("alertdialog", {
      name: "Xác nhận xóa mềm nguyên liệu",
    });
    expect(
      within(confirmDialog).getByText(/không hỗ trợ Khôi phục \(Restore\)/i),
    ).toBeInTheDocument();

    const confirmBtn = within(confirmDialog).getByRole("button", {
      name: "Xác nhận xóa mềm",
    });
    fireEvent.click(confirmBtn);

    await within(confirmDialog).findByText(
      "Không thể xóa mềm nguyên liệu đang được sử dụng",
    );
    expect(deleteCalls).toEqual([ING_BEEF.id]);
    expect(confirmBtn).toBeDisabled();

    // Tắt hiển thị ngay invokes PATCH /status { active: false } and closes dialog
    fireEvent.click(
      within(confirmDialog).getByRole("button", { name: "Tắt hiển thị ngay" }),
    );
    await waitFor(() => expect(screen.queryByRole("alertdialog")).toBeNull());
    expect(patchCalls).toEqual([false]);

    // 403 escalation renders AdminForbiddenView
    forceForbiddenOnToggle = true;
    fireEvent.click(
      screen.getAllByRole("button", { name: "Ẩn nguyên liệu Thịt bò thăn" })[0],
    );
    await screen.findByText("HTTP 403 — FORBIDDEN");
  });

  it("supports Admin AliasTagInput CRUD, prevents canonical/duplicate collisions, and maps 409 INGREDIENT_ALIAS_CONFLICT", async () => {
    const savedBodies: Array<Record<string, unknown>> = [];
    let simulateConflict = true;

    const ingPineapple = {
      id: "ing-dua-1",
      code: "DUA_THOM",
      name: "Dứa",
      normalizedName: "dua",
      ingredientGroup: "VEGETABLE_FRUIT",
      defaultUnit: "quả",
      allowedUnits: ["quả", "gram"],
      aliases: ["Khóm"],
      imageUrl: null,
      imagePublicId: null,
      active: true,
      createdAt: "2026-12-20T08:00:00Z",
      updatedAt: "2026-12-26T09:15:00Z",
    };

    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      const method = (config.method ?? "GET").toUpperCase();

      if (method === "GET" && url.startsWith("/admin/ingredients?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [ingPineapple],
          meta: { page: 0, size: 10, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (method === "GET" && url === `/admin/ingredients/${ingPineapple.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: ingPineapple,
        });
      }
      if (method === "PUT" && url === `/admin/ingredients/${ingPineapple.id}`) {
        const body = parseRequestBody<Record<string, unknown>>(config.data);
        savedBodies.push(body);
        if (simulateConflict) {
          simulateConflict = false;
          throw buildAxiosHttpError(config, 409, {
            errorCode: "INGREDIENT_ALIAS_CONFLICT",
            message: "Alias 'Thơm' is already used",
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            ...ingPineapple,
            aliases: Array.isArray(body.aliases) ? (body.aliases as string[]) : [],
          },
        });
      }
      return buildAxiosResponse(config, 404, { success: false });
    });

    renderIngredientsPage();
    await screen.findAllByText("Dứa");
    expect(screen.getAllByText("Khóm").length).toBeGreaterThan(0);

    fireEvent.click(
      screen.getAllByRole("button", { name: "Sửa nguyên liệu Dứa" })[0],
    );
    const dialog = await screen.findByRole("dialog");
    const aliasList = within(dialog).getByRole("list", {
      name: /Danh sách tên gọi khác của nguyên liệu/i,
    });
    await within(aliasList).findByText("Khóm");

    const aliasInput = within(dialog).getByPlaceholderText(/Thơm, Khóm/i);
    // Rejects own canonical name locally
    fireEvent.change(aliasInput, { target: { value: "dua" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Thêm đồng nghĩa" }));
    await within(dialog).findByText(/trùng với tên chính/i);

    // Adds valid alias "Thơm"
    fireEvent.change(aliasInput, { target: { value: "Thơm" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Thêm đồng nghĩa" }));
    await within(aliasList).findByText("Thơm");

    // 409 conflict keeps drawer open & surfaces inline alias error
    fireEvent.click(within(dialog).getByRole("button", { name: "Lưu thay đổi" }));
    await waitFor(() => {
      expect(
        within(dialog).getAllByText(/đã thuộc về nguyên liệu khác đang tồn tại/i)
          .length,
      ).toBeGreaterThanOrEqual(2);
    });
    expect(screen.getByRole("dialog")).toBeInTheDocument();

    // Retry with valid non-conflicting alias succeeds
    fireEvent.click(within(dialog).getByRole("button", { name: "Xóa tên đồng nghĩa Thơm" }));
    fireEvent.change(aliasInput, { target: { value: "Thơm ngọt" } });
    fireEvent.click(within(dialog).getByRole("button", { name: "Thêm đồng nghĩa" }));
    fireEvent.click(within(dialog).getByRole("button", { name: "Lưu thay đổi" }));

    await waitFor(() => expect(screen.queryByRole("dialog")).toBeNull());
    expect(savedBodies[1]?.aliases).toEqual(["Khóm", "Thơm ngọt"]);
  });
});
