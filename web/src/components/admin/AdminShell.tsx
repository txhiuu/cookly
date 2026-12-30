"use client";

import { usePathname } from "next/navigation";
import { useCallback, useId, useRef, useState, type ReactNode } from "react";
import { useAuth } from "@/components/providers/AuthProvider";
import { AdminAccessGate, useAdminSession } from "./AdminAccessGate";
import { AdminLiveAnnouncerProvider } from "./admin-recipe-ui";
import { getAdminBreadcrumbTitle } from "./AdminNavConfig";
import {
  AdminDesktopSidebar,
  AdminNavigationDrawer,
} from "./AdminSidebar";
import { AdminTopbar } from "./AdminTopbar";

function AdminShellLayout({ children }: { children: ReactNode }) {
  const pathname = usePathname();
  const { user } = useAdminSession();
  const { logout } = useAuth();

  const [drawerOpen, setDrawerOpen] = useState(false);
  const [isLoggingOut, setIsLoggingOut] = useState(false);

  const drawerId = useId();
  const menuButtonRef = useRef<HTMLButtonElement | null>(null);

  const handleOpenDrawer = useCallback(() => {
    setDrawerOpen(true);
  }, []);

  const handleCloseDrawer = useCallback(() => {
    setDrawerOpen(false);
  }, []);

  const handleLogout = useCallback(async () => {
    if (isLoggingOut) {
      return;
    }
    setIsLoggingOut(true);
    try {
      await logout();
      setDrawerOpen(false);
    } finally {
      setIsLoggingOut(false);
    }
  }, [isLoggingOut, logout]);

  const breadcrumbTitle = getAdminBreadcrumbTitle(pathname);

  return (
    <div className="flex min-h-screen w-full bg-background text-text-primary">
      <AdminDesktopSidebar
        user={user}
        isLoggingOut={isLoggingOut}
        onLogout={() => void handleLogout()}
      />

      <AdminNavigationDrawer
        id={drawerId}
        isOpen={drawerOpen}
        onClose={handleCloseDrawer}
        triggerRef={menuButtonRef}
        user={user}
        isLoggingOut={isLoggingOut}
        onLogout={() => void handleLogout()}
      />

      <div className="flex min-w-0 flex-1 flex-col">
        <AdminTopbar
          user={user}
          breadcrumbTitle={breadcrumbTitle}
          drawerOpen={drawerOpen}
          drawerId={drawerId}
          menuButtonRef={menuButtonRef}
          onOpenDrawer={handleOpenDrawer}
          isLoggingOut={isLoggingOut}
          onLogout={() => void handleLogout()}
        />

        <div className="mx-auto w-full max-w-[1320px] flex-1 px-4 py-6 sm:px-6 sm:py-7 lg:px-8 lg:py-8">
          {children}
        </div>
      </div>
    </div>
  );
}

export function AdminShell({ children }: { children: ReactNode }) {
  return (
    <AdminAccessGate>
      <AdminLiveAnnouncerProvider>
        <AdminShellLayout>{children}</AdminShellLayout>
      </AdminLiveAnnouncerProvider>
    </AdminAccessGate>
  );
}
