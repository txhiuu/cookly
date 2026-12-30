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
import { queryKeys } from "@/lib/query-keys";
import { MAX_MEDIA_FILE_SIZE_BYTES } from "@/features/media/media-api";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin/categories");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminAccessGate } from "./AdminAccessGate";
import { AdminCategoriesView } from "./AdminCategoriesView";
import { AdminShell } from "./AdminShell";

const ADMIN_USER: UserResponse = {
  id: "admin-cat-1",
  email: "admin.cat@cookly.vn",
  username: "admin_cat",
  fullName: "Quản trị Danh mục",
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

const CAT_SOUP = {
  id: "cat-1111",
  code: "MON_NUOC",
  name: "Món nước",
  slug: "mon-nuoc",
  description: "Phở, bún, hủ tiếu",
  imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/attached_soup.jpg",
  imagePublicId: "cookly/dev/categories/attached_soup",
  sortOrder: 1,
  active: true,
  createdAt: "2026-12-20T08:00:00Z",
  updatedAt: "2026-12-26T09:15:00Z",
};

const CAT_INACTIVE = {
  id: "cat-2222",
  code: "DO_CHAY",
  name: "Món chay",
  slug: "mon-chay",
  description: null,
  imageUrl: null,
  imagePublicId: null,
  sortOrder: 2,
  active: false,
  createdAt: "2026-12-21T08:00:00Z",
  updatedAt: "2026-12-25T10:00:00Z",
};

const PNG_MAGIC = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

function makePngFile(name = "cat.png", sizeOverride?: number): File {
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

describe("WP04-D2A AdminCategoriesView Integration", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    vi.useRealTimers();
    mockReplace.mockReset();
    mockPathname.mockReturnValue("/admin/categories");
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

  function renderCategoriesPage(queryClient = new QueryClient()) {
    return {
      queryClient,
      ...render(
        <QueryClientProvider client={queryClient}>
          <AuthProvider>
            <ToastProvider>
              <AdminAccessGate>
                <AdminShell>
                  <AdminCategoriesView />
                </AdminShell>
              </AdminAccessGate>
            </ToastProvider>
          </AuthProvider>
        </QueryClientProvider>,
      ),
    };
  }

  it(
    "handles list queries, whitespace-trimmed debounced search, active filter, whitelist sort, and pagination",
    async () => {
    const requestedUrls: string[] = [];

    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      requestedUrls.push(url);
      if (url.startsWith("/admin/categories?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_SOUP, CAT_INACTIVE],
          meta: {
            page: url.includes("page=1") ? 1 : 0,
            size: 10,
            totalElements: 12,
            totalPages: 2,
            hasNext: !url.includes("page=1"),
          },
        });
      }
      throw new Error(`Unexpected call: ${url}`);
    });

    renderCategoriesPage();

    await waitFor(() =>
      expect(screen.getAllByText("Món nước").length).toBeGreaterThanOrEqual(1),
    );
    expect(requestedUrls[0]).toContain("sort=sortOrder%2Casc&sort=name%2Casc");
    expect(requestedUrls[0]).not.toContain("active=");

    // Touch targets on action buttons adhere to min-h-11
    const createBtn = screen.getByRole("button", { name: /^Tạo danh mục$/i });
    expect(createBtn.className).toContain("min-h-11");

    // Search with whitespace trim and debounce (no duplicate request when trimmed value unchanged)
    const searchInput = screen.getByLabelText("Từ khóa tìm kiếm");
    const countBeforeSearch = requestedUrls.length;
    fireEvent.change(searchInput, { target: { value: "   Món   nước  " } });
    await waitFor(() =>
      expect(requestedUrls.some((u) => u.includes("q=M%C3%B3n+n%C6%B0%E1%BB%9Bc"))).toBe(
        true,
      ),
    );
    const countAfterTrimmedSearch = requestedUrls.length;
    expect(countAfterTrimmedSearch).toBe(countBeforeSearch + 1);

    // Changing only trailing spaces does NOT fire a duplicate query
    fireEvent.change(searchInput, { target: { value: "Món nước   " } });
    await act(async () => {
      await new Promise((r) => setTimeout(r, 360));
    });
    expect(requestedUrls.length).toBe(countAfterTrimmedSearch);

    // Active filter sends active=false and resets page=0
    fireEvent.change(screen.getByLabelText("Trạng thái"), {
      target: { value: "inactive" },
    });
    await waitFor(() =>
      expect(
        requestedUrls.some((u) => u.includes("active=false") && u.includes("page=0")),
      ).toBe(true),
    );

    // Whitelist sort change
    fireEvent.change(screen.getByLabelText("Sắp xếp"), {
      target: { value: "updatedAt,desc" },
    });
    await waitFor(() =>
      expect(requestedUrls.some((u) => u.includes("sort=updatedAt%2Cdesc"))).toBe(true),
    );

    // Pagination page=1 & page size change
    fireEvent.click(screen.getByRole("button", { name: "Trang 2" }));
    await waitFor(() =>
      expect(requestedUrls.some((u) => u.includes("page=1"))).toBe(true),
    );

    fireEvent.change(screen.getByLabelText("Số dòng mỗi trang"), {
      target: { value: "20" },
    });
    await waitFor(() =>
      expect(requestedUrls.some((u) => u.includes("size=20") && u.includes("page=0"))).toBe(
        true,
      ),
    );
  },
  15_000,
);

  it("validates create form inline, maps 409 conflicts to exact fields, preserves dirty close guard, and invalidates dashboard cache on save", async () => {
    const queryClient = new QueryClient();
    queryClient.setQueryData(queryKeys.admin.dashboardSummary(ADMIN_USER.id, 5), {
      stub: true,
    });
    const invalidateSpy = vi.spyOn(queryClient, "invalidateQueries");

    let attempt = 0;
    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      const method = (config.method ?? "get").toLowerCase();
      if (method === "get" && url.startsWith("/admin/categories?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_SOUP],
          meta: { page: 0, size: 10, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (method === "post" && url === "/admin/categories") {
        attempt += 1;
        if (attempt === 1) {
          throw buildAxiosHttpError(config, 409, {
            status: 409,
            errorCode: "CATEGORY_CODE_ALREADY_EXISTS",
            message: "Category code already exists",
          });
        }
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            id: "cat-new-1",
            code: "MON_KHO_NEW",
            name: "Món kho",
            slug: "mon-kho-server",
            description: "Các món kho",
            imageUrl: null,
            imagePublicId: null,
            sortOrder: 4,
            active: true,
            createdAt: "2026-12-27T10:00:00Z",
            updatedAt: "2026-12-27T10:00:00Z",
          },
        });
      }
      throw new Error(`Unexpected call: ${method} ${url}`);
    });

    renderCategoriesPage(queryClient);
    await waitFor(() =>
      expect(screen.getAllByText("Món nước").length).toBeGreaterThanOrEqual(1),
    );

    fireEvent.click(screen.getByRole("button", { name: /^Tạo danh mục$/i }));
    const drawer = screen.getByRole("dialog", { name: "Tạo danh mục món ăn mới" });
    const scope = within(drawer);

    const codeInput = scope.getByLabelText(/Mã danh mục/i);
    const nameInput = scope.getByLabelText(/Tên danh mục/i);
    const descInput = scope.getByLabelText(/Mô tả/i);
    const sortInput = scope.getByLabelText(/Thứ tự sắp xếp/i);

    expect(scope.getByText("0 / 2000")).toBeInTheDocument();

    // Client validation check: bad code, empty name, negative sortOrder -> inline field errors & aria-invalid
    fireEvent.change(codeInput, { target: { value: "_bad!" } });
    fireEvent.change(sortInput, { target: { value: "-2" } });
    fireEvent.click(scope.getByRole("button", { name: "Tạo danh mục" }));

    await waitFor(() => {
      expect(codeInput).toHaveAttribute("aria-invalid", "true");
      expect(nameInput).toHaveAttribute("aria-invalid", "true");
      expect(sortInput).toHaveAttribute("aria-invalid", "true");
    });
    expect(codeInput.getAttribute("aria-describedby")).toContain("-error");

    // Check slug preview + character counter
    fireEvent.change(codeInput, { target: { value: "mon_kho_1" } });
    fireEvent.change(nameInput, { target: { value: "Món kho đậm vị" } });
    fireEvent.change(descInput, { target: { value: "Các món kho" } });
    fireEvent.change(sortInput, { target: { value: "4" } });

    expect(scope.getByText("mon-kho-dam-vi")).toBeInTheDocument();
    expect(scope.getByText("11 / 2000")).toBeInTheDocument();

    // Dirty drawer close confirmation guard
    fireEvent.click(scope.getByRole("button", { name: "Hủy" }));
    const dirtyAlert = screen.getByRole("alertdialog", {
      name: "Hủy các thay đổi chưa lưu?",
    });
    fireEvent.click(
      within(dirtyAlert).getByRole("button", { name: "Quay lại chỉnh sửa" }),
    );
    expect(screen.getByRole("dialog", { name: "Tạo danh mục món ăn mới" })).toBeInTheDocument();

    // First submit returns 409 CATEGORY_CODE_ALREADY_EXISTS mapped to code input
    fireEvent.click(scope.getByRole("button", { name: "Tạo danh mục" }));
    await waitFor(() =>
      expect(
        scope.getAllByText(/Mã danh mục đã tồn tại ở một danh mục chưa bị xóa mềm/i)
          .length,
      ).toBeGreaterThanOrEqual(1),
    );
    expect(codeInput).toHaveAttribute("aria-invalid", "true");

    // Fix code & retry -> succeeds and invalidates both categories and dashboard queries
    fireEvent.change(codeInput, { target: { value: "MON_KHO_NEW" } });
    fireEvent.click(scope.getByRole("button", { name: "Tạo danh mục" }));

    await waitFor(() =>
      expect(
        screen.queryByRole("dialog", { name: "Tạo danh mục món ăn mới" }),
      ).not.toBeInTheDocument(),
    );
    expect(invalidateSpy).toHaveBeenCalledWith({
      queryKey: queryKeys.admin.dashboard(),
    });
    expect(invalidateSpy).toHaveBeenCalledWith({
      queryKey: queryKeys.admin.categories(ADMIN_USER.id),
    });
  });

  it(
    "enforces complete CATEGORY_IMAGE staging lifecycle across upload, failure retry, discard, cancel, edit ATTACHED, and replacement",
    async () => {
    let uploadCounter = 0;
    const discardCalls: string[] = [];
    let failCreateOnce = true;
    const updatePayloads: unknown[] = [];

    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      const method = (config.method ?? "get").toLowerCase();

      if (method === "get" && url.startsWith("/admin/categories?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_SOUP],
          meta: { page: 0, size: 10, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (method === "get" && url === `/admin/categories/${CAT_SOUP.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: CAT_SOUP,
        });
      }
      if (method === "post" && url === "/media/images") {
        uploadCounter += 1;
        const assetUuid = `${uploadCounter}1111111-1111-4111-8111-11111111111${uploadCounter}`;
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            assetId: assetUuid,
            publicId: `cookly/dev/categories/staged_${uploadCounter}`,
            imageUrl: `https://res.cloudinary.com/demo/image/upload/v1/staged_${uploadCounter}.png`,
            format: "png",
            width: 600,
            height: 600,
            bytes: 12000,
            scope: "CATEGORY_IMAGE",
            status: "STAGED",
            stagedExpiresAt: "2026-12-28T00:00:00Z",
          },
        });
      }
      if (method === "delete" && url.startsWith("/media/images/staged/")) {
        discardCalls.push(url.replace("/media/images/staged/", ""));
        return buildAxiosResponse(config, 200, { success: true, message: "Deleted" });
      }
      if (method === "post" && url === "/admin/categories") {
        if (failCreateOnce) {
          failCreateOnce = false;
          throw buildAxiosHttpError(config, 500, {
            status: 500,
            errorCode: "INTERNAL_SERVER_ERROR",
            message: "Transient DB issue",
          });
        }
        const body = parseRequestBody<Record<string, unknown>>(config.data);
        expect(body.imagePublicId).toBe("cookly/dev/categories/staged_2");
        expect(body.imageUrl).toBe(
          "https://res.cloudinary.com/demo/image/upload/v1/staged_2.png",
        );
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            ...CAT_SOUP,
            id: "cat-created-media",
            code: "CAT_MEDIA",
            name: "Danh mục có ảnh",
            imageUrl: body.imageUrl,
            imagePublicId: body.imagePublicId,
          },
        });
      }
      if (method === "put" && url === `/admin/categories/${CAT_SOUP.id}`) {
        const body = parseRequestBody<Record<string, unknown>>(config.data);
        updatePayloads.push(body);
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { ...CAT_SOUP, ...body },
        });
      }
      throw new Error(`Unexpected call: ${method} ${url}`);
    });

    renderCategoriesPage();
    await waitFor(() =>
      expect(screen.getAllByText("Món nước").length).toBeGreaterThanOrEqual(1),
    );

    // 1. Open Create Drawer -> reject oversized file cleanly
    fireEvent.click(screen.getByRole("button", { name: /^Tạo danh mục$/i }));
    const createDrawer = screen.getByRole("dialog", { name: "Tạo danh mục món ăn mới" });
    const createScope = within(createDrawer);
    const fileInput = createScope.getByLabelText("Chọn tệp ảnh danh mục");

    fireEvent.change(fileInput, {
      target: { files: [makePngFile("big.png", MAX_MEDIA_FILE_SIZE_BYTES + 10)] },
    });
    await waitFor(() =>
      expect(createScope.getByText(/vượt quá giới hạn tối đa 5 MB/i)).toBeInTheDocument(),
    );
    expect(uploadCounter).toBe(0);

    // 2. Upload STAGED #1 -> remove staged #1 calls DELETE /staged/1111... ONCE
    fireEvent.change(fileInput, { target: { files: [makePngFile("one.png")] } });
    await waitFor(() =>
      expect(createScope.getByText("Ảnh tạm (STAGED)")).toBeInTheDocument(),
    );
    fireEvent.click(createScope.getByRole("button", { name: "Gỡ ảnh" }));
    await waitFor(() => expect(discardCalls).toEqual(["11111111-1111-4111-8111-111111111111"]));

    // 3. Upload STAGED #2 -> fill fields -> save fails 500 -> STAGED #2 MUST NOT be discarded
    fireEvent.change(fileInput, { target: { files: [makePngFile("two.png")] } });
    await waitFor(() =>
      expect(createScope.getByText("Ảnh tạm (STAGED)")).toBeInTheDocument(),
    );
    fireEvent.change(createScope.getByLabelText(/Mã danh mục/i), {
      target: { value: "CAT_MEDIA" },
    });
    fireEvent.change(createScope.getByLabelText(/Tên danh mục/i), {
      target: { value: "Danh mục có ảnh" },
    });

    fireEvent.click(createScope.getByRole("button", { name: "Tạo danh mục" }));
    await waitFor(() =>
      expect(
        createScope.getByText("Không thể hoàn tất thao tác danh mục"),
      ).toBeInTheDocument(),
    );
    // Staged #2 NOT discarded on save failure so retry keeps working!
    expect(discardCalls).toHaveLength(1);

    // Retry Create -> succeeds and claims #2; closing Drawer does NOT call DELETE on #2!
    fireEvent.click(createScope.getByRole("button", { name: "Tạo danh mục" }));
    await waitFor(() =>
      expect(
        screen.queryByRole("dialog", { name: "Tạo danh mục món ăn mới" }),
      ).not.toBeInTheDocument(),
    );
    expect(discardCalls).toHaveLength(1);

    // 4. Open Edit Drawer on CAT_SOUP (has existing ATTACHED image) -> Gỡ ảnh MUST NOT call DELETE /staged
    const editBtn = screen.getAllByRole("button", { name: "Sửa danh mục Món nước" })[0];
    fireEvent.click(editBtn);
    const editDrawer = screen.getByRole("dialog", {
      name: /Chỉnh sửa danh mục: MON_NUOC/i,
    });
    const editScope = within(editDrawer);
    await waitFor(() =>
      expect(editScope.getByText("Ảnh đã gắn (ATTACHED)")).toBeInTheDocument(),
    );

    // Upload replacement STAGED #3 over existing ATTACHED image, then cancel Drawer -> discards ONLY #3, never #attached!
    const editFileInput = editScope.getByLabelText("Chọn tệp ảnh danh mục");
    fireEvent.change(editFileInput, { target: { files: [makePngFile("three.png")] } });
    await waitFor(() =>
      expect(editScope.getByText("Ảnh tạm (STAGED)")).toBeInTheDocument(),
    );
    fireEvent.click(editScope.getByRole("button", { name: "Hủy" }));
    fireEvent.click(
      within(
        screen.getByRole("alertdialog", { name: "Hủy các thay đổi chưa lưu?" }),
      ).getByRole("button", { name: "Hủy thay đổi" }),
    );
    await waitFor(() =>
      expect(discardCalls).toEqual([
        "11111111-1111-4111-8111-111111111111",
        "31111111-1111-4111-8111-111111111113",
      ]),
    );

    // 5. Re-open Edit Drawer on CAT_SOUP -> remove existing ATTACHED image & save -> zero DELETE /staged, PUT payload nulls imageUrl/imagePublicId
    fireEvent.click(editBtn);
    const editDrawer2 = screen.getByRole("dialog", {
      name: /Chỉnh sửa danh mục: MON_NUOC/i,
    });
    const editScope2 = within(editDrawer2);
    fireEvent.click(editScope2.getByRole("button", { name: "Gỡ ảnh" }));
    expect(discardCalls).toHaveLength(2);
    fireEvent.click(editScope2.getByRole("button", { name: "Lưu thay đổi" }));

    await waitFor(() => expect(updatePayloads).toHaveLength(1));
    expect(updatePayloads[0]).toMatchObject({
      code: "MON_NUOC",
      imageUrl: null,
      imagePublicId: null,
    });
    expect(discardCalls).toHaveLength(2);
  },
  15_000,
);

  it(
    "separates status toggle from soft delete, handles 409 CATEGORY_IN_USE with Tắt hiển thị ngay, and escalates 403",
    async () => {
    const patchPayloads: Array<{ url: string; active: boolean }> = [];
    let deleteCount = 0;

    restoreAdapter = installAuthenticatedAdminMocks((config) => {
      const url = config.url ?? "";
      const method = (config.method ?? "get").toLowerCase();

      if (method === "get" && url.startsWith("/admin/categories?")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_SOUP, CAT_INACTIVE],
          meta: { page: 0, size: 10, totalElements: 2, totalPages: 1, hasNext: false },
        });
      }
      if (method === "delete" && url === `/admin/categories/${CAT_SOUP.id}`) {
        deleteCount += 1;
        throw buildAxiosHttpError(config, 409, {
          status: 409,
          errorCode: "CATEGORY_IN_USE",
          message: "Category cannot be deleted while referenced by active recipes",
        });
      }
      if (method === "delete" && url === `/admin/categories/${CAT_INACTIVE.id}`) {
        deleteCount += 1;
        return buildAxiosResponse(config, 200, {
          success: true,
          message: "Category deleted successfully",
        });
      }
      if (method === "patch" && url.endsWith("/status")) {
        const body = parseRequestBody<{ active: boolean }>(config.data);
        patchPayloads.push({ url, active: body.active });
        if (url.includes(CAT_INACTIVE.id)) {
          throw buildAxiosHttpError(config, 403, {
            status: 403,
            errorCode: "FORBIDDEN",
            message: "Denied",
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { ...CAT_SOUP, active: body.active },
        });
      }
      throw new Error(`Unexpected call: ${method} ${url}`);
    });

    renderCategoriesPage();
    await waitFor(() =>
      expect(screen.getAllByText("Món nước").length).toBeGreaterThanOrEqual(1),
    );

    // 1. Delete CAT_SOUP -> opens ConfirmDialog -> 409 CATEGORY_IN_USE -> Tắt hiển thị ngay calls PATCH /status
    fireEvent.click(
      screen.getAllByRole("button", { name: "Xóa mềm danh mục Món nước" })[0],
    );
    const deleteDialog = screen.getByRole("alertdialog", {
      name: "Xác nhận xóa mềm danh mục",
    });
    expect(within(deleteDialog).getByText(/không hỗ trợ Khôi phục/i)).toBeInTheDocument();

    fireEvent.click(
      within(deleteDialog).getByRole("button", { name: "Xác nhận xóa mềm" }),
    );
    await waitFor(() =>
      expect(
        within(deleteDialog).getByText(/Không thể xóa mềm danh mục đang được sử dụng/i),
      ).toBeInTheDocument(),
    );
    // Blind retry button disabled when CATEGORY_IN_USE is active
    expect(
      within(deleteDialog).getByRole("button", { name: "Xác nhận xóa mềm" }),
    ).toBeDisabled();

    fireEvent.click(
      within(deleteDialog).getByRole("button", { name: "Tắt hiển thị ngay" }),
    );
    await waitFor(() =>
      expect(patchPayloads).toContainEqual({
        url: `/admin/categories/${CAT_SOUP.id}/status`,
        active: false,
      }),
    );

    // 2. Delete CAT_INACTIVE succeeds
    fireEvent.click(
      screen.getAllByRole("button", { name: "Xóa mềm danh mục Món chay" })[0],
    );
    fireEvent.click(
      within(
        screen.getByRole("alertdialog", { name: "Xác nhận xóa mềm danh mục" }),
      ).getByRole("button", { name: "Xác nhận xóa mềm" }),
    );
    await waitFor(() => expect(deleteCount).toBe(2));

    // 3. 403 Forbidden from status toggle immediately transitions AdminAccessGate to AdminForbiddenView
    fireEvent.click(
      screen.getAllByRole("button", { name: "Hiện danh mục Món chay" })[0],
    );
    await waitFor(() =>
      expect(screen.getByText(/HTTP 403 — FORBIDDEN/i)).toBeInTheDocument(),
    );
  },
  15_000,
);
});
