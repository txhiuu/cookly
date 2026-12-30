const FOCUSABLE_SELECTOR = [
  "button:not([disabled])",
  "a[href]",
  "input:not([disabled])",
  "select:not([disabled])",
  "textarea:not([disabled])",
  '[tabindex]:not([tabindex="-1"])',
].join(", ");

const activeOverlayStack: symbol[] = [];

export function pushActiveOverlay(token: symbol): void {
  if (!activeOverlayStack.includes(token)) {
    activeOverlayStack.push(token);
  }
}

export function removeActiveOverlay(token: symbol): void {
  const idx = activeOverlayStack.lastIndexOf(token);
  if (idx !== -1) {
    activeOverlayStack.splice(idx, 1);
  }
}

export function isTopActiveOverlay(token: symbol): boolean {
  return (
    activeOverlayStack.length > 0 &&
    activeOverlayStack[activeOverlayStack.length - 1] === token
  );
}

export function getFocusableElements(container: HTMLElement): HTMLElement[] {
  return Array.from(
    container.querySelectorAll<HTMLElement>(FOCUSABLE_SELECTOR),
  ).filter(
    (el) =>
      el.getAttribute("aria-hidden") !== "true" &&
      !el.closest('[aria-hidden="true"]'),
  );
}

/**
 * Shared Tab/Shift+Tab containment inside the topmost modal/drawer surface.
 */
export function trapOverlayFocus(
  event: KeyboardEvent,
  container: HTMLElement | null,
): void {
  if (event.key !== "Tab" || !container) {
    return;
  }

  const focusables = getFocusableElements(container);
  if (focusables.length === 0) {
    event.preventDefault();
    return;
  }

  const first = focusables[0];
  const last = focusables[focusables.length - 1];
  const active = document.activeElement;

  if (!container.contains(active)) {
    event.preventDefault();
    (event.shiftKey ? last : first).focus();
    return;
  }

  if (event.shiftKey && active === first) {
    event.preventDefault();
    last.focus();
  } else if (!event.shiftKey && active === last) {
    event.preventDefault();
    first.focus();
  }
}
