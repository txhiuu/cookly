import { describe, expect, it } from "vitest";
import { ApiError, BACKEND_ERROR_CODES } from "@/lib/errors";
import {
  evaluatePasswordPolicy,
  loginFormSchema,
  mapAuthApiError,
  registerFormSchema,
  sanitizeAuthRedirectPath,
  toLoginPayload,
  toRegisterPayload,
} from "./auth-schemas";

describe("Auth Schemas, Sanitizers & Error Mapping", () => {
  it("validates login schema and trims email without altering password characters", () => {
    const valid = loginFormSchema.safeParse({
      email: "  chef@cookly.vn ",
      password: "  ChefPass123  ",
    });

    expect(valid.success).toBe(true);
    expect(
      toLoginPayload({
        email: "  chef@cookly.vn ",
        password: "  ChefPass123  ",
      }),
    ).toEqual({
      email: "chef@cookly.vn",
      password: "  ChefPass123  ",
    });

    expect(
      loginFormSchema.safeParse({ email: "not-an-email", password: "Pass1234" })
        .success,
    ).toBe(false);
    expect(
      loginFormSchema.safeParse({ email: "chef@cookly.vn", password: "   " })
        .success,
    ).toBe(false);
  });

  it("enforces Backend password policy, optional username, and confirmPassword match on register", () => {
    expect(evaluatePasswordPolicy("Cookly123").isValid).toBe(true);
    expect(evaluatePasswordPolicy("cookly123").isValid).toBe(false);
    expect(evaluatePasswordPolicy("COOKLY123").isValid).toBe(false);
    expect(evaluatePasswordPolicy("CooklyOnly").isValid).toBe(false);
    expect(evaluatePasswordPolicy("Coo12").isValid).toBe(false);
    expect(evaluatePasswordPolicy("Cookly123\u0007").isValid).toBe(false);

    const noUsername = registerFormSchema.safeParse({
      fullName: "  Nguyễn Minh  ",
      email: " minh@cookly.vn ",
      username: "   ",
      password: "Password123",
      confirmPassword: "Password123",
    });
    expect(noUsername.success).toBe(true);
    expect(
      toRegisterPayload({
        fullName: "  Nguyễn Minh  ",
        email: " minh@cookly.vn ",
        username: "   ",
        password: "Password123",
        confirmPassword: "Password123",
      }),
    ).toEqual({
      fullName: "Nguyễn Minh",
      email: "minh@cookly.vn",
      password: "Password123",
    });

    const invalidUsername = registerFormSchema.safeParse({
      fullName: "Nguyễn Minh",
      email: "minh@cookly.vn",
      username: "ab",
      password: "Password123",
      confirmPassword: "Password123",
    });
    expect(invalidUsername.success).toBe(false);

    const mismatch = registerFormSchema.safeParse({
      fullName: "Nguyễn Minh",
      email: "minh@cookly.vn",
      username: "minh_cookly",
      password: "Password123",
      confirmPassword: "Password999",
    });
    expect(mismatch.success).toBe(false);
    if (!mismatch.success) {
      expect(
        mismatch.error.issues.some((i) => i.path.includes("confirmPassword")),
      ).toBe(true);
    }
  });

  it("sanitizes auth redirect targets and blocks external or protocol-relative URLs", () => {
    expect(sanitizeAuthRedirectPath("/explore?difficulty=EASY")).toBe(
      "/explore?difficulty=EASY",
    );
    expect(sanitizeAuthRedirectPath("/recipes/pho-bo#steps")).toBe(
      "/recipes/pho-bo#steps",
    );
    expect(sanitizeAuthRedirectPath("https://evil.com/phish")).toBe("/profile");
    expect(sanitizeAuthRedirectPath("//evil.com")).toBe("/profile");
    expect(sanitizeAuthRedirectPath("/\\evil.com")).toBe("/profile");
    expect(sanitizeAuthRedirectPath("/%2f/evil.com")).toBe("/profile");
    expect(sanitizeAuthRedirectPath("javascript:alert(1)")).toBe("/profile");
    expect(sanitizeAuthRedirectPath("/login?redirect=/profile")).toBe(
      "/profile",
    );
    expect(sanitizeAuthRedirectPath("/register")).toBe("/profile");
  });

  it("maps Backend fieldErrors, rate limits, credentials, and network errors safely", () => {
    const validationErr = new ApiError({
      status: 400,
      errorCode: BACKEND_ERROR_CODES.VALIDATION_ERROR,
      message: "Validation failed",
      fieldErrors: [
        { field: "email", message: "Email sai định dạng" },
        { field: "username", message: "Username không hợp lệ" },
      ],
    });
    const mappedValidation = mapAuthApiError(validationErr, "register");
    expect(mappedValidation.fieldErrors.email).toBe("Email sai định dạng");
    expect(mappedValidation.fieldErrors.username).toBe("Username không hợp lệ");

    const rateLimitErr = new ApiError({
      status: 429,
      errorCode: BACKEND_ERROR_CODES.RATE_LIMIT_EXCEEDED,
      message: "Too many requests",
      retryAfter: 45,
    });
    const mappedRateLimit = mapAuthApiError(rateLimitErr, "login");
    expect(mappedRateLimit.tone).toBe("warning");
    expect(mappedRateLimit.bannerMessage).toContain("45 giây");

    const credErr = new ApiError({
      status: 401,
      errorCode: BACKEND_ERROR_CODES.INVALID_CREDENTIALS,
      message: "Invalid credentials",
    });
    expect(mapAuthApiError(credErr, "login").bannerMessage).toContain(
      "Email hoặc mật khẩu",
    );

    const netErr = new ApiError({
      status: 0,
      errorCode: BACKEND_ERROR_CODES.NETWORK_ERROR,
      message: "Network Error",
      isNetworkError: true,
    });
    expect(mapAuthApiError(netErr, "login").tone).toBe("warning");
  });
});
