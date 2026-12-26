import { AxiosError, type InternalAxiosRequestConfig } from "axios";
import { describe, expect, it } from "vitest";
import {
  buildAxiosHttpError,
  buildAxiosNetworkError,
} from "@/test/mock-axios-transport";
import {
  ApiError,
  BACKEND_ERROR_CODES,
  normalizeApiError,
  parseRetryAfterSeconds,
} from "./errors";

const DUMMY_CONFIG = {
  headers: {},
} as unknown as InternalAxiosRequestConfig;

describe("Error normalization & Backend error contracts", () => {
  it("normalizes 400 VALIDATION_ERROR with fieldErrors", () => {
    const raw = buildAxiosHttpError(DUMMY_CONFIG, 400, {
      success: false,
      status: 400,
      errorCode: "VALIDATION_ERROR",
      message: "Request validation failed",
      path: "/api/v1/auth/register",
      fieldErrors: [
        { field: "email", message: "Email must be valid" },
        { field: "password", message: "Too short" },
      ],
    });

    const normalized = normalizeApiError(raw);
    expect(normalized).toBeInstanceOf(ApiError);
    expect(normalized.status).toBe(400);
    expect(normalized.errorCode).toBe(BACKEND_ERROR_CODES.VALIDATION_ERROR);
    expect(normalized.fieldErrors).toHaveLength(2);
    expect(normalized.fieldErrors[0]).toEqual({
      field: "email",
      message: "Email must be valid",
    });
  });

  it("normalizes 401 INVALID_ACCESS_TOKEN and 403 CSRF/account errors cleanly", () => {
    const err401 = normalizeApiError(
      buildAxiosHttpError(DUMMY_CONFIG, 401, {
        success: false,
        status: 401,
        errorCode: "INVALID_ACCESS_TOKEN",
        message: "Invalid or expired access token",
      }),
    );
    expect(err401.status).toBe(401);
    expect(err401.errorCode).toBe("INVALID_ACCESS_TOKEN");

    const errCsrf = normalizeApiError(
      buildAxiosHttpError(DUMMY_CONFIG, 403, {
        success: false,
        status: 403,
        errorCode: "CSRF_TOKEN_INVALID",
        message: "Invalid CSRF token",
      }),
    );
    expect(errCsrf.status).toBe(403);
    expect(errCsrf.errorCode).toBe("CSRF_TOKEN_INVALID");

    const errLocked = normalizeApiError(
      buildAxiosHttpError(DUMMY_CONFIG, 403, {
        success: false,
        status: 403,
        errorCode: "ACCOUNT_LOCKED",
        message: "User account is locked",
      }),
    );
    expect(errLocked.errorCode).toBe("ACCOUNT_LOCKED");
  });

  it("parses 409 REFRESH_CONCURRENT_CONFLICT, 429 Retry-After, 503, and network errors", () => {
    const err409 = normalizeApiError(
      buildAxiosHttpError(DUMMY_CONFIG, 409, {
        status: 409,
        errorCode: "REFRESH_CONCURRENT_CONFLICT",
        message: "Concurrent refresh detected",
      }),
    );
    expect(err409.status).toBe(409);
    expect(err409.errorCode).toBe("REFRESH_CONCURRENT_CONFLICT");

    const err429 = normalizeApiError(
      buildAxiosHttpError(
        DUMMY_CONFIG,
        429,
        {
          status: 429,
          errorCode: "RATE_LIMIT_EXCEEDED",
          message: "Too many requests. Please try again later.",
        },
        { "Retry-After": "45" },
      ),
    );
    expect(err429.status).toBe(429);
    expect(err429.retryAfter).toBe(45);
    expect(parseRetryAfterSeconds({ "retry-after": "12" })).toBe(12);

    const err503 = normalizeApiError(
      buildAxiosHttpError(
        DUMMY_CONFIG,
        503,
        {
          status: 503,
          errorCode: "RATE_LIMITER_UNAVAILABLE",
          message: "Service temporarily unavailable",
        },
        { "x-request-id": "req-abc-123" },
      ),
    );
    expect(err503.status).toBe(503);
    expect(err503.requestId).toBe("req-abc-123");

    const errNet = normalizeApiError(buildAxiosNetworkError(DUMMY_CONFIG));
    expect(errNet.isNetworkError).toBe(true);
    expect(errNet.errorCode).toBe("NETWORK_ERROR");
  });

  it("normalizes AbortController / canceled requests as REQUEST_ABORTED", () => {
    const canceled = new AxiosError(
      "canceled",
      AxiosError.ERR_CANCELED,
      DUMMY_CONFIG,
    );
    const normalized = normalizeApiError(canceled);
    expect(normalized).toBeInstanceOf(ApiError);
    expect(normalized.status).toBe(0);
    expect(normalized.errorCode).toBe("REQUEST_ABORTED");
    expect(normalized.isAborted).toBe(true);
    expect(normalized.isNetworkError).toBe(false);
  });
});
