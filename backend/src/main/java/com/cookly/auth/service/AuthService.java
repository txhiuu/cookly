package com.cookly.auth.service;

import com.cookly.auth.dto.ChangePasswordRequest;
import com.cookly.auth.dto.EmailVerificationResponse;
import com.cookly.auth.dto.ForgotPasswordRequest;
import com.cookly.auth.dto.GoogleLoginRequest;
import com.cookly.auth.dto.LoginRequest;
import com.cookly.auth.dto.RegisterRequest;
import com.cookly.auth.dto.ResendVerificationRequest;
import com.cookly.auth.dto.ResetPasswordRequest;
import com.cookly.auth.dto.VerifyEmailRequest;
import com.cookly.auth.entity.DevicePlatform;
import com.cookly.user.dto.UserResponse;

import java.util.UUID;

/**
 * Core authentication and session lifecycle boundary shared across Web and Mobile.
 */
public interface AuthService {

    AuthSessionResult register(
            RegisterRequest request,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata
    );

    AuthSessionResult login(
            LoginRequest request,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata
    );

    AuthSessionResult loginWithGoogle(
            GoogleLoginRequest request,
            DevicePlatform devicePlatform,
            ClientRequestMetadata metadata
    );

    AuthSessionResult refresh(
            String rawRefreshToken,
            DevicePlatform devicePlatform,
            UUID expectedWebSessionFamilyId,
            ClientRequestMetadata metadata
    );

    void logout(
            UUID currentUserId,
            String rawRefreshToken,
            DevicePlatform devicePlatform,
            UUID expectedWebSessionFamilyId
    );

    int logoutAll(UUID currentUserId);

    UserResponse getCurrentUser(UUID currentUserId);

    EmailVerificationResponse verifyEmail(VerifyEmailRequest request);

    void resendVerificationEmail(ResendVerificationRequest request);

    void forgotPassword(ForgotPasswordRequest request);

    void resetPassword(ResetPasswordRequest request);

    void changePassword(UUID currentUserId, ChangePasswordRequest request);
}
