import type { ApiError } from "@/lib/errors";

export type RoleName = "USER" | "ADMIN";
export type UserStatus = "ACTIVE" | "LOCKED" | "DISABLED";
export type DevicePlatform = "WEB" | "IOS" | "ANDROID";
export type CsrfContextType = "PRE_AUTH" | "AUTH_SESSION";

export interface UserResponse {
  id: string;
  email: string;
  username: string | null;
  fullName: string;
  avatarUrl: string | null;
  bio: string | null;
  status: UserStatus;
  emailVerified: boolean;
  emailVerifiedAt: string | null;
  lastLoginAt: string | null;
  roles: RoleName[];
  createdAt: string;
  updatedAt: string;
  adminVersion?: number;
}

export interface CsrfTokenResponse {
  token: string;
  headerName: string;
}

export interface AuthResponse {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  refreshToken: string | null;
  csrfToken: string | null;
  user: UserResponse;
  emailVerificationRequired: boolean;
}

export interface LogoutAllResponse {
  revokedSessions: number;
}

export interface EmailVerificationResponse {
  emailVerified: boolean;
  emailVerifiedAt: string | null;
}

export interface LoginPayload {
  email: string;
  password: string;
}

export interface RegisterPayload {
  email: string;
  username?: string;
  password: string;
  fullName: string;
}

export interface GoogleLoginPayload {
  idToken: string;
}

export interface AuthPublicSnapshot {
  user: UserResponse | null;
  isAuthenticated: boolean;
  isHydrating: boolean;
}

export interface AuthSessionResult {
  user: UserResponse;
  emailVerificationRequired: boolean;
  expiresIn: number;
}

export interface BootstrapSessionResult {
  isAuthenticated: boolean;
  user: UserResponse | null;
  error?: ApiError;
}

export interface LogoutResult {
  serverRevoked: boolean;
  error?: ApiError;
}

export interface LogoutAllResult {
  serverRevoked: boolean;
  revokedSessions?: number;
  error?: ApiError;
}
