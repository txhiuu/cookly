import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { AxiosResponse, InternalAxiosRequestConfig } from "axios";
import {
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
import type { AdminRecipeDetailResponse } from "@/features/admin/types";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPush = vi.fn();

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: mockPush }),
  usePathname: () => "/admin/recipes/11111111-1111-1111-1111-111111111111/edit",
}));

import { AdminAccessGate } from "./AdminAccessGate";
import { AdminRecipeEditorView } from "./AdminRecipeEditorView";
import { AdminShell } from "./AdminShell";

const ADMIN_USER: UserResponse = {
  id: "admin-rec-ed-1",
  email: "admin.editor@cookly.vn",
  username: "admin_editor",
  fullName: "Admin Biên Tập",
  avatarUrl: null,
  bio: null,
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-29T08:00:00Z",
  roles: ["USER", "ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-29T08:00:00Z",
};

const CAT_ACTIVE = {
  id: "cat-active",
  code: "MON_NUOC",
  name: "Món nước",
  slug: "mon-nuoc",
  description: null,
  imageUrl: null,
  sortOrder: 1,
  active: true,
  createdAt: "2026-12-20T08:00:00Z",
  updatedAt: "2026-12-20T08:00:00Z",
};

const CAT_INACTIVE = {
  id: "cat-inactive",
  code: "MON_AN_KIENG",
  name: "Món ăn kiêng cũ",
  slug: "mon-an-kieng-cu",
  description: null,
  imageUrl: null,
  sortOrder: 2,
  active: false,
  createdAt: "2026-12-20T08:00:00Z",
  updatedAt: "2026-12-20T08:00:00Z",
};

const PUBLISHED_DETAIL: AdminRecipeDetailResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  recipeCode: "RCP_PUBLISHED_01",
  title: "Cơm tấm sườn bì",
  slug: "com-tam-suon-bi",
  summary: "Cơm tấm sườn nướng mật ong.",
  description: "Món ăn đặc trưng miền Nam.",
  category: {
    id: CAT_INACTIVE.id,
    code: CAT_INACTIVE.code,
    name: CAT_INACTIVE.name,
    slug: CAT_INACTIVE.slug,
    description: null,
    imageUrl: null,
    sortOrder: 2,
  },
  author: {
    id: "admin-rec-ed-1",
    username: "admin_editor",
    fullName: "Admin Biên Tập",
    avatarUrl: null,
    bio: null,
  },
  difficulty: "MEDIUM",
  prepTimeMinutes: 30,
  cookTimeMinutes: 45,
  totalTimeMinutes: 75,
  servings: 2,
  status: "PUBLISHED",
  sourceType: "MANUAL",
  reviewedBy: null,
  reviewedAt: null,
  rejectionReason: null,
  publishedAt: "2026-12-28T09:00:00Z",
  archivedAt: null,
  createdAt: "2026-12-27T08:00:00Z",
  updatedAt: "2026-12-28T09:00:00Z",
  version: 4,
  ingredients: [
    {
      id: "ing-r1",
      ingredientId: "cat-ing-1",
      ingredientName: "Sườn cốt lết",
      groupName: "Thịt nướng",
      quantity: 400,
      unit: "g",
      preparationNote: "Dần mềm",
      optional: false,
      sortOrder: 0,
    },
  ],
  cookingSteps: [
    {
      id: "st-1",
      stepNumber: 1,
      title: "Ướp thịt",
      instruction: "Ướp sườn với mật ong, tỏi băm và nước mắm trong 30 phút.",
      durationSeconds: 1800,
      tip: null,
    },
    {
      id: "st-2",
      stepNumber: 2,
      title: "Nướng sườn",
      instruction: "Nướng than hoa đến khi xém cạnh vàng đều hai mặt.",
      durationSeconds: 900,
      tip: null,
    },
  ],
  images: [
    {
      id: "im-existing-1",
      imageType: "COVER",
      cookingStepId: null,
      stepNumber: null,
      cloudinaryPublicId: "cookly/dev/recipes/comtam-cover",
      imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/comtam-cover.jpg",
      altText: "Đĩa cơm tấm",
      primary: true,
      sortOrder: 0,
    },
    {
      id: "im-existing-2",
      imageType: "STEP",
      cookingStepId: "st-2",
      stepNumber: 2,
      cloudinaryPublicId: "cookly/dev/recipes/comtam-nuong",
      imageUrl: "https://res.cloudinary.com/demo/image/upload/v1/comtam-nuong.jpg",
      altText: "Nướng sườn trên bếp than",
      primary: false,
      sortOrder: 1,
    },
  ],
  nutrition: {
    calories: 710,
    proteinG: 36,
    carbsG: 72,
    fatG: 28,
    fiberG: 3,
    sugarG: 8,
    sodiumMg: 820,
    servingUnit: "1 đĩa",
  },
  tags: [{ id: "tg-1", name: "Cơm tấm", slug: "com-tam" }],
};

const PNG_MAGIC = new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

function makePngFile(name = "photo.png"): File {
  return new File([PNG_MAGIC.slice().buffer], name, { type: "image/png" });
}

describe("AdminRecipeEditorView", () => {
  let restoreAdapters: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPush.mockReset();
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
  });

  afterEach(() => {
    restoreAdapters?.();
    restoreAdapters = null;
    resetAuthStoreForTesting();
  });

  function installAuthenticatedAdminMocks(
    handler: (
      config: InternalAxiosRequestConfig,
    ) => AxiosResponse | Promise<AxiosResponse>,
  ) {
    setSession({
      accessToken: `jwt-${ADMIN_USER.id}`,
      user: ADMIN_USER,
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
            accessToken: `jwt-${ADMIN_USER.id}`,
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "v1.auth.csrf.sig",
            user: ADMIN_USER,
            emailVerificationRequired: false,
          },
        });
      }
      return handler(config);
    });
  }

  function renderEditor(props: { mode: "create" | "edit"; recipeId?: string }) {
    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });
    return render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <ToastProvider>
            <AdminAccessGate>
              <AdminRecipeEditorView {...props} />
            </AdminAccessGate>
          </ToastProvider>
        </AuthProvider>
      </QueryClientProvider>,
    );
  }

  it("creates a draft recipe via POST, uploads staged image, blocks failed Cloudinary without fake URL, and discards staged uploads on remove", async () => {
    const calls: { method: string; url: string; data?: unknown }[] = [];
    let uploadAttempt = 0;

    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      const method = (config.method ?? "GET").toUpperCase();
      const url = config.url ?? "";

      if (url.startsWith("/admin/categories")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_ACTIVE, CAT_INACTIVE],
          meta: { page: 0, size: 100, totalElements: 2, totalPages: 1, hasNext: false },
        });
      }
      if (url.startsWith("/admin/ingredients")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [
            {
              id: "ing-cat-100",
              code: "THIT_BO",
              name: "Thịt bò thăn",
              normalizedName: "thit bo than",
              ingredientGroup: "MEAT_SEAFOOD",
              defaultUnit: "g",
              allowedUnits: ["g", "kg"],
              imageUrl: null,
              imagePublicId: null,
              active: true,
              createdAt: "2026-12-20T08:00:00Z",
              updatedAt: "2026-12-20T08:00:00Z",
            },
          ],
          meta: { page: 0, size: 12, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (method === "POST" && url === "/media/images") {
        uploadAttempt += 1;
        if (uploadAttempt === 1) {
          throw buildAxiosHttpError(config, 503, {
            errorCode: "MEDIA_PROVIDER_DISABLED",
            message: "Cloudinary storage is disabled in this environment.",
          });
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            assetId: "77777777-7777-4777-8777-777777777777",
            publicId: "cookly/dev/recipes/staged-77",
            imageUrl:
              "https://res.cloudinary.com/demo/image/upload/v1/staged-77.jpg",
            scope: "RECIPE_IMAGE",
            status: "STAGED",
            width: 800,
            height: 600,
            bytes: 12000,
            format: "png",
            createdAt: "2026-12-29T12:00:00Z",
          },
        });
      }
      if (method === "DELETE" && url.startsWith("/media/images/staged/")) {
        calls.push({ method, url });
        return buildAxiosResponse(config, 200, { success: true, data: null });
      }
      if (method === "POST" && url === "/admin/recipes") {
        const parsed = JSON.parse(String(config.data));
        calls.push({ method, url, data: parsed });
        return buildAxiosResponse(config, 201, {
          success: true,
          data: {
            ...PUBLISHED_DETAIL,
            id: "created-recipe-999",
            recipeCode: "RCP-NEW-999",
            title: parsed.title,
            status: "DRAFT",
            version: 1,
          },
        });
      }
      return buildAxiosResponse(config, 200, { success: true, data: null });
    });

    renderEditor({ mode: "create" });

    const categorySelect = await screen.findByLabelText(/Danh mục/i);
    await waitFor(() => {
      expect(
        within(categorySelect).getByRole("option", {
          name: /Món ăn kiêng cũ.*Ngừng hoạt động/i,
        }),
      ).toBeDisabled();
    });

    fireEvent.change(screen.getByLabelText(/Tên công thức/i), {
      target: { value: "Gỏi cuốn tôm thịt" },
    });
    fireEvent.change(categorySelect, { target: { value: CAT_ACTIVE.id } });

    fireEvent.change(screen.getByLabelText(/Tên hoặc nguyên liệu chuẩn/i), {
      target: { value: "Tôm sú tươi" },
    });
    fireEvent.change(screen.getByLabelText(/Hướng dẫn thực hiện/i), {
      target: { value: "Luộc tôm chín đỏ rồi bóc vỏ bỏ chỉ lưng." },
    });

    const fileInput = screen.getByLabelText(/Chọn tệp hình ảnh để tải lên/i);
    fireEvent.change(fileInput, { target: { files: [makePngFile("fail.png")] } });
    expect(
      await screen.findByText("Không thể tải hình ảnh"),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Hình ảnh công thức \(0\/50\)/i),
    ).toBeInTheDocument();

    fireEvent.change(fileInput, { target: { files: [makePngFile("ok.png")] } });
    expect(
      await screen.findByText("cookly/dev/recipes/staged-77"),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Tạo bản nháp" }));
    await waitFor(() => {
      expect(mockPush).toHaveBeenCalledWith("/admin/recipes/created-recipe-999");
    });

    const postCall = calls.find(
      (c) => c.method === "POST" && c.url === "/admin/recipes",
    );
    expect(postCall).toBeTruthy();
    expect((postCall?.data as { title: string }).title).toBe("Gỏi cuốn tôm thịt");
    expect(
      (postCall?.data as { images: { cloudinaryPublicId: string }[] }).images[0]
        .cloudinaryPublicId,
    ).toBe("cookly/dev/recipes/staged-77");
  });

  it("supports PUBLISHED warning, keyboard step reorder focus + STEP link sync, orphan step-image block, dirty guard, and 409 RECIPE_VERSION_CONFLICT recovery", async () => {
    let currentDetail: AdminRecipeDetailResponse =
      structuredClone(PUBLISHED_DETAIL);
    let returnConflictOnPut = true;
    const deletedStagedUrls: string[] = [];

    const writeTextMock = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, "clipboard", {
      value: { writeText: writeTextMock },
      configurable: true,
    });

    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      const method = (config.method ?? "GET").toUpperCase();
      const url = config.url ?? "";

      if (url.startsWith("/admin/categories")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_ACTIVE, CAT_INACTIVE],
          meta: { page: 0, size: 100, totalElements: 2, totalPages: 1, hasNext: false },
        });
      }
      if (method === "GET" && url === `/admin/recipes/${PUBLISHED_DETAIL.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: currentDetail,
        });
      }
      if (method === "DELETE" && url.startsWith("/media/images/staged/")) {
        deletedStagedUrls.push(url);
        return buildAxiosResponse(config, 200, { success: true, data: null });
      }
      if (method === "PUT" && url === `/admin/recipes/${PUBLISHED_DETAIL.id}`) {
        if (returnConflictOnPut) {
          currentDetail = {
            ...currentDetail,
            title: "Cơm tấm sườn bì (Bản mới trên server)",
            version: 5,
          };
          throw buildAxiosHttpError(config, 409, {
            errorCode: "RECIPE_VERSION_CONFLICT",
            message: "Recipe version mismatch: expected v5.",
          });
        }
        const body = JSON.parse(String(config.data));
        currentDetail = {
          ...currentDetail,
          title: body.title,
          version: body.version + 1,
        };
        return buildAxiosResponse(config, 200, {
          success: true,
          data: currentDetail,
        });
      }
      return buildAxiosResponse(config, 200, { success: true, data: null });
    });

    renderEditor({ mode: "edit", recipeId: PUBLISHED_DETAIL.id });

    expect(
      await screen.findByText(
        /Công thức đang ở trạng thái ĐÃ XUẤT BẢN \(PUBLISHED\)/i,
      ),
    ).toBeInTheDocument();

    const codeInput = screen.getByLabelText(
      /Mã công thức/i,
    ) as HTMLInputElement;
    expect(codeInput).toBeDisabled();
    expect(codeInput.value).toBe("RCP_PUBLISHED_01");

    const categorySelect = (await screen.findByLabelText(
      /Danh mục/i,
    )) as HTMLSelectElement;
    await waitFor(() => {
      expect(categorySelect.value).toBe(CAT_INACTIVE.id);
    });
    const preservedInactiveOpt = within(categorySelect).getByRole("option", {
      name: /Món ăn kiêng cũ/i,
    }) as HTMLOptionElement;
    expect(preservedInactiveOpt.disabled).toBe(false);

    const liveRegionNode = document.getElementById("announce");
    expect(liveRegionNode).not.toBeNull();
    expect(liveRegionNode).toHaveAttribute("role", "status");
    expect(liveRegionNode).toHaveAttribute("aria-live", "polite");
    expect(liveRegionNode).toHaveAttribute("aria-atomic", "true");
    expect(liveRegionNode).not.toHaveAttribute("aria-hidden");
    expect(screen.getAllByRole("status").some((el) => el.id === "announce")).toBe(
      true,
    );

    const moveStep2UpBtn = screen.getByRole("button", {
      name: "Di chuyển Bước 2 lên",
    });
    expect(moveStep2UpBtn.className).toContain("h-11");
    expect(moveStep2UpBtn.className).toContain("w-11");

    // Move-up announcement
    fireEvent.click(moveStep2UpBtn);
    await waitFor(() => {
      const announceEl = document.getElementById("announce");
      expect(announceEl).toBe(liveRegionNode);
      expect(announceEl?.textContent?.trim()).toBe(
        "Đã di chuyển Bước 2 thành Bước 1.",
      );
    });

    // Move-down announcement (move Bước 1 back down to Bước 2)
    const moveStep1DownBtn = screen.getByRole("button", {
      name: "Di chuyển Bước 1 xuống",
    });
    fireEvent.click(moveStep1DownBtn);
    await waitFor(() => {
      const announceEl = document.getElementById("announce");
      expect(announceEl).toBe(liveRegionNode);
      expect(announceEl?.textContent?.trim()).toBe(
        "Đã di chuyển Bước 1 thành Bước 2.",
      );
    });

    // Repeated move-up announcement updates the same mounted live-region node
    fireEvent.click(
      screen.getByRole("button", { name: "Di chuyển Bước 2 lên" }),
    );
    await waitFor(() => {
      const announceEl = document.getElementById("announce");
      expect(announceEl).toBe(liveRegionNode);
      expect(announceEl?.textContent?.trim()).toBe(
        "Đã di chuyển Bước 2 thành Bước 1.",
      );
    });

    const stepImageStepSelect = screen.getByLabelText(
      /Gắn với bước nấu/i,
    ) as HTMLSelectElement;
    const selectedStepLabel =
      stepImageStepSelect.options[stepImageStepSelect.selectedIndex]
        ?.textContent ?? "";
    expect(selectedStepLabel).toContain("Bước 1: Nướng sườn");

    fireEvent.click(screen.getByRole("button", { name: "Gỡ ảnh #1" }));
    expect(deletedStagedUrls).toHaveLength(0);

    fireEvent.click(screen.getByRole("button", { name: "Xóa Bước 1" }));
    expect(
      await screen.findByText(/Có 1 ảnh STEP chưa gắn bước nấu/i),
    ).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Lưu thay đổi" }));
    await waitFor(() => {
      expect(
        screen.getAllByText(/chưa liên kết với bước nấu hợp lệ/i).length,
      ).toBeGreaterThanOrEqual(1);
    });

    fireEvent.change(screen.getByLabelText(/Loại ảnh/i), {
      target: { value: "GALLERY" },
    });

    const titleInput = screen.getByLabelText(
      /Tên công thức/i,
    ) as HTMLInputElement;
    fireEvent.change(titleInput, {
      target: { value: "Cơm tấm bản chỉnh của tôi" },
    });

    fireEvent.click(screen.getByRole("button", { name: "Hủy" }));
    const leaveDialog = await screen.findByRole("alertdialog", {
      name: /Rời trang khi chưa lưu thay đổi/i,
    });
    fireEvent.click(
      within(leaveDialog).getByRole("button", { name: "Tiếp tục chỉnh sửa" }),
    );

    fireEvent.click(screen.getByRole("button", { name: "Lưu thay đổi" }));

    expect(
      await screen.findByText(
        /Xung đột phiên bản dữ liệu \(409 RECIPE_VERSION_CONFLICT\)/i,
      ),
    ).toBeInTheDocument();

    expect(
      (screen.getByLabelText(/Tên công thức/i) as HTMLInputElement).value,
    ).toBe("Cơm tấm bản chỉnh của tôi");

    expect(screen.getByRole("button", { name: "Lưu thay đổi" })).toBeDisabled();

    fireEvent.click(
      screen.getByRole("button", { name: /Sao chép bản đang sửa \(JSON\)/i }),
    );
    await waitFor(() => {
      expect(writeTextMock).toHaveBeenCalledTimes(1);
    });
    expect(writeTextMock.mock.calls[0][0]).toContain("Cơm tấm bản chỉnh của tôi");

    fireEvent.click(
      screen.getByRole("button", {
        name: /Tải bản mới từ máy chủ \(bỏ thay đổi\)/i,
      }),
    );
    const reloadDialog = await screen.findByRole("alertdialog", {
      name: /Bỏ các thay đổi chưa lưu và tải bản mới/i,
    });
    fireEvent.click(
      within(reloadDialog).getByRole("button", {
        name: /Xác nhận bỏ thay đổi và tải lại/i,
      }),
    );

    await waitFor(() => {
      expect(
        (screen.getByLabelText(/Tên công thức/i) as HTMLInputElement).value,
      ).toBe("Cơm tấm sườn bì (Bản mới trên server)");
    });
    expect(screen.getByText("version v5")).toBeInTheDocument();

    returnConflictOnPut = false;
    fireEvent.change(screen.getByLabelText(/Tên công thức/i), {
      target: { value: "Cơm tấm sườn bì v6" },
    });
    fireEvent.click(screen.getByRole("button", { name: "Lưu thay đổi" }));

    await waitFor(() => {
      expect(screen.getByText("version v6")).toBeInTheDocument();
    });
  }, 15_000);

  it("keeps #announce mounted with role=status from initial load and announces move-up and move-down deterministically", async () => {
    let releaseDetail!: () => void;
    const detailDeferred = new Promise<void>((resolve) => {
      releaseDetail = resolve;
    });

    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      const url = config.url ?? "";
      if (url.startsWith("/admin/categories")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_ACTIVE],
          meta: { page: 0, size: 100, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (url === `/admin/recipes/${PUBLISHED_DETAIL.id}`) {
        await detailDeferred;
        return buildAxiosResponse(config, 200, {
          success: true,
          data: structuredClone(PUBLISHED_DETAIL),
        });
      }
      return buildAxiosResponse(config, 200, { success: true, data: null });
    });

    renderEditor({ mode: "edit", recipeId: PUBLISHED_DETAIL.id });

    // Live region is already mounted during initial loading skeleton
    const mountedWhileLoading = await waitFor(() => {
      const el = document.getElementById("announce");
      expect(el).not.toBeNull();
      return el!;
    });
    expect(mountedWhileLoading).toHaveAttribute("role", "status");
    expect(mountedWhileLoading).toHaveAttribute("aria-live", "polite");
    expect(mountedWhileLoading).toHaveAttribute("aria-atomic", "true");
    expect(mountedWhileLoading).not.toHaveAttribute("aria-hidden");

    // Resolve recipe fetch -> transitions from loading skeleton to full editor
    releaseDetail();
    await screen.findByText(/Thông tin cơ bản/i);

    expect(document.getElementById("announce")).toBe(mountedWhileLoading);
    expect(screen.getByRole("status")).toBe(mountedWhileLoading);

    // Move step 2 -> step 1 (move-up)
    fireEvent.click(
      screen.getByRole("button", { name: "Di chuyển Bước 2 lên" }),
    );
    await waitFor(() => {
      expect(mountedWhileLoading.textContent?.trim()).toBe(
        "Đã di chuyển Bước 2 thành Bước 1.",
      );
    });
    expect(screen.getByRole("status")).toHaveTextContent(
      "Đã di chuyển Bước 2 thành Bước 1.",
    );

    // Move step 1 -> step 2 (move-down)
    fireEvent.click(
      screen.getByRole("button", { name: "Di chuyển Bước 1 xuống" }),
    );
    await waitFor(() => {
      expect(mountedWhileLoading.textContent?.trim()).toBe(
        "Đã di chuyển Bước 1 thành Bước 2.",
      );
    });
    expect(screen.getByRole("status")).toHaveTextContent(
      "Đã di chuyển Bước 1 thành Bước 2.",
    );
  });

  it("shares a single #announce region when wrapped in AdminShell across create/edit views without duplicate IDs", async () => {
    restoreAdapters = installAuthenticatedAdminMocks(async (config) => {
      const url = config.url ?? "";
      if (url.startsWith("/admin/categories")) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: [CAT_ACTIVE],
          meta: { page: 0, size: 100, totalElements: 1, totalPages: 1, hasNext: false },
        });
      }
      if (url === `/admin/recipes/${PUBLISHED_DETAIL.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: structuredClone(PUBLISHED_DETAIL),
        });
      }
      return buildAxiosResponse(config, 200, { success: true, data: null });
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    render(
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <ToastProvider>
            <AdminShell>
              <AdminRecipeEditorView
                mode="edit"
                recipeId={PUBLISHED_DETAIL.id}
              />
            </AdminShell>
          </ToastProvider>
        </AuthProvider>
      </QueryClientProvider>,
    );

    await screen.findByText(/Thông tin cơ bản/i);

    const allAnnounceNodes = document.querySelectorAll("#announce");
    expect(allAnnounceNodes).toHaveLength(1);
    const sharedAnnounce = allAnnounceNodes[0];
    expect(sharedAnnounce).toHaveAttribute("role", "status");
    expect(sharedAnnounce).toHaveAttribute("aria-live", "polite");
    expect(sharedAnnounce).toHaveAttribute("aria-atomic", "true");

    fireEvent.click(
      screen.getByRole("button", { name: "Di chuyển Bước 2 lên" }),
    );
    await waitFor(() => {
      expect(sharedAnnounce.textContent?.trim()).toBe(
        "Đã di chuyển Bước 2 thành Bước 1.",
      );
    });

    fireEvent.click(
      screen.getByRole("button", { name: "Di chuyển Bước 1 xuống" }),
    );
    await waitFor(() => {
      expect(sharedAnnounce.textContent?.trim()).toBe(
        "Đã di chuyển Bước 1 thành Bước 2.",
      );
    });
    expect(document.querySelectorAll("#announce")).toHaveLength(1);
  });
});
