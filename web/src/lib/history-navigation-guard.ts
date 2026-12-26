export type PopStateGuardHandler = (event: PopStateEvent) => void;

let slotInstalled = false;
let activePopStateGuard: PopStateGuardHandler | null = null;

function dispatchToActiveGuard(event: PopStateEvent): void {
  activePopStateGuard?.(event);
}

/**
 * Installs a single passive capture-phase `popstate` delegator on `window`
 * during root provider hydration (before Next.js AppRouter registers its own
 * `window.addEventListener('popstate')` listener), so descendant routes can
 * block `AT_TARGET` history restoration cleanly even in browsers without
 * Navigation API.
 */
export function installEarlyPopStateGuardSlot(): () => void {
  if (typeof window === "undefined" || slotInstalled) {
    return () => {};
  }
  slotInstalled = true;
  window.addEventListener("popstate", dispatchToActiveGuard, true);
  return () => {
    window.removeEventListener("popstate", dispatchToActiveGuard, true);
    slotInstalled = false;
  };
}

/**
 * Registers an active `popstate` guard for protected form workflows.
 * Uses the pre-AppRouter early slot when mounted under AppProviders/RootLayout,
 * or falls back directly to `window` capture registration in standalone renders.
 */
export function registerActivePopStateGuard(
  handler: PopStateGuardHandler,
): () => void {
  if (typeof window === "undefined") {
    return () => {};
  }

  if (slotInstalled) {
    activePopStateGuard = handler;
    return () => {
      if (activePopStateGuard === handler) {
        activePopStateGuard = null;
      }
    };
  }

  window.addEventListener("popstate", handler, true);
  return () => {
    window.removeEventListener("popstate", handler, true);
  };
}
