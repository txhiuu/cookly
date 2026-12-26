import type {
  AuthPublicSnapshot,
  CsrfContextType,
  UserResponse,
} from "./types";

const DEFAULT_CSRF_HEADER_NAME = "X-CSRF-TOKEN";

const GUEST_SERVER_SNAPSHOT: AuthPublicSnapshot = Object.freeze({
  user: null,
  isAuthenticated: false,
  isHydrating: true,
});

interface MutableAuthMemoryState {
  accessToken: string | null;
  csrfToken: string | null;
  csrfHeaderName: string;
  csrfContext: CsrfContextType | null;
  user: UserResponse | null;
  isHydrating: boolean;
}

const state: MutableAuthMemoryState = {
  accessToken: null,
  csrfToken: null,
  csrfHeaderName: DEFAULT_CSRF_HEADER_NAME,
  csrfContext: null,
  user: null,
  isHydrating: true,
};

let cachedSnapshot: AuthPublicSnapshot = Object.freeze({
  user: null,
  isAuthenticated: false,
  isHydrating: true,
});

let sessionEpoch = 0;

const listeners = new Set<() => void>();

function isBrowserRuntime(): boolean {
  return typeof window !== "undefined";
}

function assertBrowserRuntime(action: string): void {
  if (!isBrowserRuntime()) {
    throw new Error(
      `Auth token store (${action}) can only execute in a browser runtime.`,
    );
  }
}

function syncPublicSnapshot(): void {
  const nextAuthenticated = Boolean(state.accessToken && state.user);
  if (
    cachedSnapshot.user === state.user &&
    cachedSnapshot.isAuthenticated === nextAuthenticated &&
    cachedSnapshot.isHydrating === state.isHydrating
  ) {
    return;
  }

  cachedSnapshot = Object.freeze({
    user: state.user,
    isAuthenticated: nextAuthenticated,
    isHydrating: state.isHydrating,
  });

  for (const listener of listeners) {
    listener();
  }
}

export function getAccessToken(): string | null {
  if (!isBrowserRuntime()) {
    return null;
  }
  return state.accessToken;
}

export function setAccessToken(token: string | null): void {
  assertBrowserRuntime("setAccessToken");
  state.accessToken = token && token.trim() ? token.trim() : null;
  syncPublicSnapshot();
}

export function getCsrfToken(): string | null {
  if (!isBrowserRuntime()) {
    return null;
  }
  return state.csrfToken;
}

export function getCsrfHeaderName(): string {
  return state.csrfHeaderName || DEFAULT_CSRF_HEADER_NAME;
}

export function getCsrfContext(): CsrfContextType | null {
  if (!isBrowserRuntime()) {
    return null;
  }
  return state.csrfContext;
}

export function setCsrfToken(
  token: string | null,
  headerName?: string | null,
  context?: CsrfContextType | null,
): void {
  assertBrowserRuntime("setCsrfToken");
  state.csrfToken = token && token.trim() ? token.trim() : null;
  state.csrfHeaderName =
    headerName && headerName.trim()
      ? headerName.trim()
      : DEFAULT_CSRF_HEADER_NAME;
  state.csrfContext = state.csrfToken ? (context ?? state.csrfContext) : null;
}

export function setSessionUser(user: UserResponse | null): void {
  assertBrowserRuntime("setSessionUser");
  state.user = user;
  syncPublicSnapshot();
}

export interface SetSessionInput {
  accessToken: string;
  user: UserResponse;
  csrfToken?: string | null;
  csrfHeaderName?: string | null;
  csrfContext?: CsrfContextType | null;
}

export function setSession(input: SetSessionInput): void {
  assertBrowserRuntime("setSession");
  state.accessToken = input.accessToken.trim();
  state.user = input.user;

  if (typeof input.csrfToken === "string" && input.csrfToken.trim()) {
    state.csrfToken = input.csrfToken.trim();
    state.csrfContext = input.csrfContext ?? "AUTH_SESSION";
  } else if (input.csrfContext && state.csrfToken) {
    state.csrfContext = input.csrfContext;
  }

  if (typeof input.csrfHeaderName === "string" && input.csrfHeaderName.trim()) {
    state.csrfHeaderName = input.csrfHeaderName.trim();
  }

  syncPublicSnapshot();
}

export function getSessionEpoch(): number {
  return sessionEpoch;
}

export function bumpSessionEpoch(): number {
  sessionEpoch += 1;
  return sessionEpoch;
}

export function clearSession(): void {
  if (!isBrowserRuntime()) {
    return;
  }
  sessionEpoch += 1;
  state.accessToken = null;
  state.csrfToken = null;
  state.csrfHeaderName = DEFAULT_CSRF_HEADER_NAME;
  state.csrfContext = null;
  state.user = null;
  syncPublicSnapshot();
}

export function setHydrating(hydrating: boolean): void {
  assertBrowserRuntime("setHydrating");
  state.isHydrating = hydrating;
  syncPublicSnapshot();
}

export function getSnapshot(): AuthPublicSnapshot {
  if (!isBrowserRuntime()) {
    return GUEST_SERVER_SNAPSHOT;
  }
  return cachedSnapshot;
}

export function getServerSnapshot(): AuthPublicSnapshot {
  return GUEST_SERVER_SNAPSHOT;
}

export function subscribe(listener: () => void): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export function resetAuthStoreForTesting(): void {
  sessionEpoch = 0;
  state.accessToken = null;
  state.csrfToken = null;
  state.csrfHeaderName = DEFAULT_CSRF_HEADER_NAME;
  state.csrfContext = null;
  state.user = null;
  state.isHydrating = true;
  cachedSnapshot = Object.freeze({
    user: null,
    isAuthenticated: false,
    isHydrating: true,
  });
}
