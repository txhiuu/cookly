"use client";

import { usePathname } from "next/navigation";
import { Suspense, type ReactNode } from "react";

export interface SiteLayoutChromeProps {
  header: ReactNode;
  footer: ReactNode;
  children: ReactNode;
}

export function isAdminStudioPath(pathname: string | null | undefined): boolean {
  if (!pathname) {
    return false;
  }
  return pathname === "/admin" || pathname.startsWith("/admin/");
}

function PublicOnlyChromeSlot({ children }: { children: ReactNode }) {
  const pathname = usePathname();
  if (isAdminStudioPath(pathname)) {
    return null;
  }
  return <>{children}</>;
}

/**
 * Separates the standalone Admin Studio chrome (`/admin/**`) from the public
 * Website header and footer while keeping RootLayout children outside `usePathname()`
 * so Next.js 16 `cacheComponents` static/streaming boundaries stay unblocked.
 */
export function SiteLayoutChrome({
  header,
  footer,
  children,
}: SiteLayoutChromeProps) {
  return (
    <>
      <Suspense fallback={null}>
        <PublicOnlyChromeSlot>{header}</PublicOnlyChromeSlot>
      </Suspense>
      <main id="main-content" tabIndex={-1} className="flex-1 focus:outline-none">
        {children}
      </main>
      <Suspense fallback={null}>
        <PublicOnlyChromeSlot>{footer}</PublicOnlyChromeSlot>
      </Suspense>
    </>
  );
}
