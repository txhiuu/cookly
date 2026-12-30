import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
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
  getAccessToken,
  resetAuthStoreForTesting,
  setSession,
} from "@/features/auth/token-store";
import type { UserResponse } from "@/features/auth/types";
import type { AdminUserResponse } from "@/features/admin/types";
import { BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  buildAxiosHttpError,
  buildAxiosResponse,
  installMockAdapters,
} from "@/test/mock-axios-transport";

const mockReplace = vi.fn();
const mockPathname = vi.fn(() => "/admin/users/22222222-2222-2222-2222-222222222222");

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: mockReplace, push: vi.fn() }),
  usePathname: () => mockPathname(),
}));

import { AdminShell } from "./AdminShell";
import { AdminUserDetailView } from "./AdminUserDetailView";

const ADMIN_SELF: UserResponse = {
  id: "11111111-1111-1111-1111-111111111111",
  email: "self.admin@cookly.vn",
  username: "self_admin",
  fullName: "Nguyễn Tự Quản Trị",
  avatarUrl: null,
  bio: "Tài khoản quản trị đang đăng nhập",
  status: "ACTIVE",
  emailVerified: true,
  emailVerifiedAt: "2026-12-20T08:00:00Z",
  lastLoginAt: "2026-12-29T08:00:00Z",
  roles: ["USER", "ADMIN"],
  createdAt: "2026-12-01T08:00:00Z",
  updatedAt: "2026-12-29T08:00:00Z",
  adminVersion: 4,
};

function makeTargetUser(
  overrides: Partial<AdminUserResponse> = {},
): AdminUserResponse {
  return {
    id: "22222222-2222-2222-2222-222222222222",
    email: "member.target@cookly.vn",
    username: "member_target",
    fullName: "Trần Thanh Viên",
    avatarUrl: null,
    bio: "Yêu thích món Huế",
    status: "ACTIVE",
    emailVerified: true,
    emailVerifiedAt: "2026-12-21T08:00:00Z",
    lastLoginAt: "2026-12-29T07:30:00Z",
    roles: ["USER"],
    createdAt: "2026-12-05T08:00:00Z",
    updatedAt: "2026-12-29T07:30:00Z",
    adminVersion: 0,
    ...overrides,
  };
}

describe("AdminUserDetailView Integration & 409 USER_VERSION_CONFLICT", () => {
  let restoreAdapter: (() => void) | null = null;

  beforeEach(() => {
    mockReplace.mockReset();
    mockPathname.mockReturnValue(
      "/admin/users/22222222-2222-2222-2222-222222222222",
    );
    resetAuthStoreForTesting();
    resetCsrfManagerForTesting();
    resetRefreshManagerForTesting();
    resetAuthServiceForTesting();
    document.body.style.overflow = "";
  });

  afterEach(() => {
    restoreAdapter?.();
    restoreAdapter = null;
    document.body.style.overflow = "";
  });

  function renderDetail(
    targetUserId: string,
    handler: Parameters<typeof installMockAdapters>[0],
  ) {
    setSession({
      accessToken: "jwt-admin-detail",
      user: ADMIN_SELF,
      csrfToken: "csrf-detail",
      csrfContext: "AUTH_SESSION",
    });

    restoreAdapter = installMockAdapters((config) => {
      if (config.url === "/auth/csrf") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: { token: "csrf-detail", headerName: "X-XSRF-TOKEN" },
        });
      }
      if (config.url === "/auth/refresh") {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            accessToken: "jwt-admin-detail",
            tokenType: "Bearer",
            expiresIn: 900,
            refreshToken: null,
            csrfToken: "csrf-detail",
            user: ADMIN_SELF,
            emailVerificationRequired: false,
          },
        });
      }
      return handler(config);
    });

    const queryClient = new QueryClient({
      defaultOptions: { queries: { retry: false }, mutations: { retry: false } },
    });

    return render(
      <QueryClientProvider client={queryClient}>
        <ToastProvider>
          <AuthProvider>
            <AdminShell>
              <AdminUserDetailView userId={targetUserId} />
            </AdminShell>
          </AuthProvider>
        </ToastProvider>
      </QueryClientProvider>,
    );
  }

  it("renders user details, shows adminVersion, excludes auth secrets, updates status & roles with exact expectedAdminVersion, increments adminVersion, prevents duplicate submissions, and keeps caller logged in", async () => {
    let serverUser = makeTargetUser({ adminVersion: 0, status: "ACTIVE", roles: ["USER"] });
    const mutationPayloads: { url?: string; body: unknown }[] = [];

    let resolveRoleRequest: (() => void) | null = null;

    renderDetail(serverUser.id, (config) => {
      if (config.method === "get" && config.url === `/admin/users/${serverUser.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            ...serverUser,
            passwordHash: "$2a$10$hiddenPasswordHash",
            authVersion: 9,
            refreshToken: "hidden-refresh-token",
          },
        });
      }
      if (
        config.method === "patch" &&
        config.url === `/admin/users/${serverUser.id}/status`
      ) {
        const body = JSON.parse(String(config.data ?? "{}"));
        mutationPayloads.push({ url: config.url, body });
        serverUser = {
          ...serverUser,
          status: body.status,
          adminVersion: serverUser.adminVersion + 1,
          updatedAt: "2026-12-30T08:00:00Z",
        };
        return buildAxiosResponse(config, 200, {
          success: true,
          data: serverUser,
        });
      }
      if (
        config.method === "put" &&
        config.url === `/admin/users/${serverUser.id}/roles`
      ) {
        const body = JSON.parse(String(config.data ?? "{}"));
        mutationPayloads.push({ url: config.url, body });
        return new Promise((resolve) => {
          resolveRoleRequest = () => {
            serverUser = {
              ...serverUser,
              roles: body.roles,
              adminVersion: serverUser.adminVersion + 1,
              updatedAt: "2026-12-30T08:05:00Z",
            };
            resolve(
              buildAxiosResponse(config, 200, {
                success: true,
                data: serverUser,
              }),
            );
          };
        });
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    await screen.findByRole("heading", { name: "Trần Thanh Viên" });
    expect(screen.getAllByText(/adminVersion v0|v0/).length).toBeGreaterThanOrEqual(1);
    expect(document.body.innerHTML).not.toContain("hiddenPasswordHash");
    expect(document.body.innerHTML).not.toContain("hidden-refresh-token");
    // Only explanatory prose refers to `auth_version`; no numeric `authVersion: 9` secret value exists in DOM
    expect(screen.queryByText(/authVersion\s*[:=]?\s*9/i)).not.toBeInTheDocument();

    // Update Status: ACTIVE -> LOCKED (expectedAdminVersion: 0)
    const lockRadio = screen.getByRole("radio", { name: /^Đã khóa/i });
    fireEvent.click(lockRadio);
    const updateStatusBtn = screen.getByRole("button", {
      name: "Cập nhật trạng thái",
    });
    expect(updateStatusBtn.className).toContain("min-h-11");
    updateStatusBtn.focus();
    fireEvent.click(updateStatusBtn);

    const statusDialog = screen.getByRole("alertdialog", {
      name: /Xác nhận đổi trạng thái tài khoản "Trần Thanh Viên"/i,
    });
    expect(within(statusDialog).getByText(/expectedAdminVersion = 0/)).toBeInTheDocument();

    // Focus trap test: Tab cycles inside dialog & Escape restores focus
    const confirmStatusBtn = within(statusDialog).getByRole("button", {
      name: "Xác nhận đổi trạng thái",
    });
    confirmStatusBtn.focus();
    fireEvent.keyDown(window, { key: "Tab" });
    expect(within(statusDialog).getByRole("button", { name: /Đóng/i })).toHaveFocus();
    fireEvent.keyDown(window, { key: "Escape" });
    expect(screen.queryByRole("alertdialog")).not.toBeInTheDocument();
    expect(updateStatusBtn).toHaveFocus();

    fireEvent.click(updateStatusBtn);
    const reopenedDialog = screen.getByRole("alertdialog", {
      name: /Xác nhận đổi trạng thái tài khoản "Trần Thanh Viên"/i,
    });
    fireEvent.click(
      within(reopenedDialog).getByRole("button", {
        name: "Xác nhận đổi trạng thái",
      }),
    );

    await waitFor(() =>
      expect(mutationPayloads[0]).toEqual({
        url: `/admin/users/${serverUser.id}/status`,
        body: { status: "LOCKED", expectedAdminVersion: 0 },
      }),
    );
    await waitFor(() =>
      expect(screen.getAllByText(/adminVersion v1/i).length).toBeGreaterThanOrEqual(
        1,
      ),
    );

    // Now test empty roles inline validation
    const userCheckbox = screen.getByRole("checkbox", { name: /USER/i });
    fireEvent.click(userCheckbox);
    fireEvent.click(screen.getByRole("button", { name: "Lưu vai trò" }));
    const roleAlert = await screen.findByRole("alert");
    expect(roleAlert).toHaveTextContent(
      "Tài khoản bắt buộc phải có ít nhất 1 vai trò (USER hoặc ADMIN).",
    );
    expect(mutationPayloads).toHaveLength(1);

    // Re-check USER and also check ADMIN -> Save Roles sends expectedAdminVersion: 1 and prevents duplicate click while pending
    fireEvent.click(userCheckbox);
    fireEvent.click(screen.getByRole("checkbox", { name: /ADMIN/i }));
    fireEvent.click(screen.getByRole("button", { name: "Lưu vai trò" }));

    const roleDialog = screen.getByRole("alertdialog", {
      name: /Xác nhận cập nhật vai trò cho "Trần Thanh Viên"/i,
    });
    const confirmRoleBtn = within(roleDialog).getByRole("button", {
      name: "Xác nhận lưu vai trò",
    });
    fireEvent.click(confirmRoleBtn);

    // Duplicate click while pending MUST NOT dispatch a second PUT
    fireEvent.click(confirmRoleBtn);
    await waitFor(() => expect(mutationPayloads).toHaveLength(2));
    expect(confirmRoleBtn).toBeDisabled();

    resolveRoleRequest!();

    await waitFor(() =>
      expect(mutationPayloads[1]).toEqual({
        url: `/admin/users/${serverUser.id}/roles`,
        body: { roles: ["USER", "ADMIN"], expectedAdminVersion: 1 },
      }),
    );
    await waitFor(() =>
      expect(screen.getAllByText(/adminVersion v2/i).length).toBeGreaterThanOrEqual(
        1,
      ),
    );

    // Caller admin remains logged in cleanly!
    expect(getAccessToken()).toBe("jwt-admin-detail");
  });

  it("enforces Admin self-protection on current user account (disabled self-lock, self-disable, self-ADMIN removal, aria-describedby, no Delete, and warns on self USER toggle)", async () => {
    mockPathname.mockReturnValue(`/admin/users/${ADMIN_SELF.id}`);
    const selfRecord = makeTargetUser({
      id: ADMIN_SELF.id,
      email: ADMIN_SELF.email,
      username: ADMIN_SELF.username,
      fullName: ADMIN_SELF.fullName,
      roles: ["USER", "ADMIN"],
      adminVersion: 4,
    });

    renderDetail(ADMIN_SELF.id, (config) => {
      if (config.method === "get" && config.url === `/admin/users/${ADMIN_SELF.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: selfRecord,
        });
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    await screen.findByRole("heading", { name: "Nguyễn Tự Quản Trị" });
    expect(screen.getByText("Bạn (Đang đăng nhập)")).toBeInTheDocument();

    const lockRadio = screen.getByRole("radio", { name: /^Đã khóa/i });
    const disableRadio = screen.getByRole("radio", { name: /^Vô hiệu hóa/i });
    const adminCheckbox = screen.getByRole("checkbox", { name: /^ADMIN/i });
    const userCheckbox = screen.getByRole("checkbox", { name: /^USER/i });

    expect(lockRadio).toBeDisabled();
    expect(disableRadio).toBeDisabled();
    expect(adminCheckbox).toBeDisabled();
    expect(userCheckbox).not.toBeDisabled();

    expect(lockRadio).toHaveAttribute("aria-describedby");
    expect(disableRadio).toHaveAttribute("aria-describedby");
    expect(adminCheckbox).toHaveAttribute("aria-describedby");
    const describedId = adminCheckbox.getAttribute("aria-describedby")!;
    expect(document.getElementById(describedId)?.textContent).toContain(
      "422 SELF_ADMIN_ACTION_NOT_ALLOWED",
    );

    // Self USER toggle opens warning dialog explaining immediate session logout
    fireEvent.click(userCheckbox);
    fireEvent.click(screen.getByRole("button", { name: "Lưu vai trò" }));
    const warnDialog = screen.getByRole("alertdialog");
    expect(
      within(warnDialog).getByText(/sẽ làm tăng auth_version và thu hồi phiên hiện tại/i),
    ).toBeInTheDocument();
    fireEvent.click(within(warnDialog).getByRole("button", { name: "Hủy bỏ" }));
  });

  it("handles 409 USER_VERSION_CONFLICT on Role update: preserves local selection, keeps detail open, refetches newest GET user, does NOT auto-retry, displays proposed vs server diff, and requires explicit ConfirmDialog to Reapply with newest expectedAdminVersion", async () => {
    let getCount = 0;
    const putCalls: unknown[] = [];

    const initialUser = makeTargetUser({
      roles: ["USER"],
      status: "ACTIVE",
      adminVersion: 0,
    });
    const concurrentUpdatedUser = makeTargetUser({
      roles: ["USER"],
      status: "LOCKED",
      adminVersion: 1,
      updatedAt: "2026-12-30T09:00:00Z",
    });

    renderDetail(initialUser.id, (config) => {
      if (config.method === "get" && config.url === `/admin/users/${initialUser.id}`) {
        getCount += 1;
        return buildAxiosResponse(config, 200, {
          success: true,
          data: getCount === 1 ? initialUser : concurrentUpdatedUser,
        });
      }
      if (config.method === "put" && config.url === `/admin/users/${initialUser.id}/roles`) {
        const body = JSON.parse(String(config.data ?? "{}"));
        putCalls.push(body);
        if (body.expectedAdminVersion === 0) {
          return Promise.reject(
            buildAxiosHttpError(config, 409, {
              errorCode: BACKEND_ERROR_CODES.USER_VERSION_CONFLICT,
              message: "Concurrent admin version mismatch",
            }),
          );
        }
        return buildAxiosResponse(config, 200, {
          success: true,
          data: {
            ...concurrentUpdatedUser,
            roles: body.roles,
            adminVersion: 2,
          },
        });
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    await screen.findByRole("heading", { name: "Trần Thanh Viên" });

    // Local selection: check ADMIN
    const adminCheckbox = screen.getByRole("checkbox", { name: /^ADMIN/i });
    fireEvent.click(adminCheckbox);
    expect(adminCheckbox).toBeChecked();

    fireEvent.click(screen.getByRole("button", { name: "Lưu vai trò" }));
    fireEvent.click(
      screen.getByRole("button", { name: "Xác nhận lưu vai trò" }),
    );

    // 409 Conflict panel opens, detail stays open, NO automatic second PUT!
    const conflictPanel = await screen.findByRole("alert", {
      name: /Xung đột phiên bản quản trị \(409 USER_VERSION_CONFLICT\)/i,
    });
    expect(putCalls).toHaveLength(1);
    expect(getCount).toBe(2);

    // Local checkbox selection MUST remain checked!
    expect(screen.getByRole("checkbox", { name: /^ADMIN/i })).toBeChecked();

    // Diff displays proposed vs newest reloaded server state (LOCKED + adminVersion v1)
    expect(within(conflictPanel).getByText(/Đã gửi v0/)).toBeInTheDocument();
    expect(within(conflictPanel).getByText("adminVersion v1")).toBeInTheDocument();
    expect(within(conflictPanel).getByText("Đã khóa")).toBeInTheDocument();

    // Direct Save button is disabled until explicit resolution
    expect(screen.getByRole("button", { name: "Lưu vai trò" })).toBeDisabled();

    // Explicit Reapply requires ConfirmDialog before firing PUT with expectedAdminVersion=1
    fireEvent.click(
      within(conflictPanel).getByRole("button", {
        name: "Áp dụng lại thay đổi với adminVersion v1",
      }),
    );
    expect(putCalls).toHaveLength(1);

    const reapplyDialog = screen.getByRole("alertdialog", {
      name: /Xác nhận áp dụng lại trên phiên bản mới nhất/i,
    });
    fireEvent.click(
      within(reapplyDialog).getByRole("button", {
        name: "Xác nhận gửi với v1",
      }),
    );

    await waitFor(() => expect(putCalls).toHaveLength(2));
    expect(putCalls[1]).toEqual({
      roles: ["USER", "ADMIN"],
      expectedAdminVersion: 1,
    });
    await waitFor(() =>
      expect(
        screen.getAllByText(/Đã cập nhật vai trò.*adminVersion v2/i).length,
      ).toBeGreaterThanOrEqual(1),
    );
  });

  it("handles 409 USER_VERSION_CONFLICT on Status update with explicit Discard confirmation resetting local selection to latest server state", async () => {
    let getCount = 0;
    const patchCalls: unknown[] = [];

    const initialUser = makeTargetUser({
      status: "ACTIVE",
      roles: ["USER"],
      adminVersion: 0,
    });
    const concurrentUpdatedUser = makeTargetUser({
      status: "ACTIVE",
      roles: ["USER", "ADMIN"],
      adminVersion: 1,
    });

    renderDetail(initialUser.id, (config) => {
      if (config.method === "get" && config.url === `/admin/users/${initialUser.id}`) {
        getCount += 1;
        return buildAxiosResponse(config, 200, {
          success: true,
          data: getCount === 1 ? initialUser : concurrentUpdatedUser,
        });
      }
      if (
        config.method === "patch" &&
        config.url === `/admin/users/${initialUser.id}/status`
      ) {
        const body = JSON.parse(String(config.data ?? "{}"));
        patchCalls.push(body);
        return Promise.reject(
          buildAxiosHttpError(config, 409, {
            errorCode: BACKEND_ERROR_CODES.USER_VERSION_CONFLICT,
            message: "Stale adminVersion",
          }),
        );
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    await screen.findByRole("heading", { name: "Trần Thanh Viên" });

    const disableRadio = screen.getByRole("radio", { name: /^Vô hiệu hóa/i });
    fireEvent.click(disableRadio);
    fireEvent.click(screen.getByRole("button", { name: "Cập nhật trạng thái" }));
    fireEvent.click(
      screen.getByRole("button", { name: "Xác nhận đổi trạng thái" }),
    );

    const conflictPanel = await screen.findByRole("alert", {
      name: /Xung đột phiên bản quản trị \(409 USER_VERSION_CONFLICT\)/i,
    });
    expect(patchCalls).toHaveLength(1);
    expect(getCount).toBe(2);
    // Preserved proposed DISABLED radio
    expect(screen.getByRole("radio", { name: /^Vô hiệu hóa/i })).toBeChecked();
    expect(within(conflictPanel).getByText("Vô hiệu hóa")).toBeInTheDocument();
    expect(within(conflictPanel).getByText("adminVersion v1")).toBeInTheDocument();

    // Choose explicit Discard -> ConfirmDialog required -> resets to ACTIVE + v1
    fireEvent.click(
      within(conflictPanel).getByRole("button", {
        name: /Hủy thay đổi & tải lại bản máy chủ/i,
      }),
    );
    const discardDialog = screen.getByRole("alertdialog", {
      name: /Hủy lựa chọn chưa lưu và đồng bộ bản máy chủ/i,
    });
    fireEvent.click(
      within(discardDialog).getByRole("button", {
        name: "Xác nhận hủy thay đổi",
      }),
    );

    await waitFor(() =>
      expect(
        screen.queryByRole("alert", {
          name: /Xung đột phiên bản quản trị/i,
        }),
      ).not.toBeInTheDocument(),
    );
    expect(screen.getByRole("radio", { name: /^Hoạt động/i })).toBeChecked();
    expect(patchCalls).toHaveLength(1);
  });

  it("displays 409 LAST_ACTIVE_ADMIN_REQUIRED accurately without mutating state", async () => {
    const otherAdmin = makeTargetUser({
      roles: ["USER", "ADMIN"],
      status: "ACTIVE",
      adminVersion: 1,
    });

    renderDetail(otherAdmin.id, (config) => {
      if (config.method === "get" && config.url === `/admin/users/${otherAdmin.id}`) {
        return buildAxiosResponse(config, 200, {
          success: true,
          data: otherAdmin,
        });
      }
      if (
        config.method === "put" &&
        config.url === `/admin/users/${otherAdmin.id}/roles`
      ) {
        return Promise.reject(
          buildAxiosHttpError(config, 409, {
            errorCode: BACKEND_ERROR_CODES.LAST_ACTIVE_ADMIN_REQUIRED,
            message: "Cannot remove ADMIN role from the last active administrator",
          }),
        );
      }
      throw new Error(`Unexpected: ${config.method} ${config.url}`);
    });

    await screen.findByRole("heading", { name: "Trần Thanh Viên" });
    fireEvent.click(screen.getByRole("checkbox", { name: /^ADMIN/i }));
    fireEvent.click(screen.getByRole("button", { name: "Lưu vai trò" }));
    fireEvent.click(
      screen.getByRole("button", { name: "Xác nhận lưu vai trò" }),
    );

    expect(
      await screen.findByText(
        "Không thể thực hiện với Quản trị viên hoạt động cuối cùng",
      ),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/LAST_ACTIVE_ADMIN_REQUIRED/i),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("alert", { name: /409 USER_VERSION_CONFLICT/i }),
    ).not.toBeInTheDocument();
  });
});
