package com.cookly.auth.security;

import com.cookly.user.entity.UserStatus;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Produces standardized HTTP 403 JSON ErrorResponse payloads for authorization denials.
 */
@Component
public class CooklyAccessDeniedHandler implements AccessDeniedHandler {

    private final SecurityErrorResponseWriter errorResponseWriter;

    public CooklyAccessDeniedHandler(SecurityErrorResponseWriter errorResponseWriter) {
        this.errorResponseWriter = errorResponseWriter;
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.getPrincipal() instanceof CooklyUserPrincipal principal
                && !principal.isActiveAccount()) {
            if (principal.getStatus() == UserStatus.LOCKED) {
                errorResponseWriter.write(
                        request,
                        response,
                        HttpServletResponse.SC_FORBIDDEN,
                        JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_LOCKED,
                        "User account is locked"
                );
                return;
            }
            errorResponseWriter.write(
                    request,
                    response,
                    HttpServletResponse.SC_FORBIDDEN,
                    JwtAuthenticationFilter.ERROR_CODE_ACCOUNT_DISABLED,
                    "User account is disabled"
            );
            return;
        }

        errorResponseWriter.write(
                request,
                response,
                HttpServletResponse.SC_FORBIDDEN,
                "FORBIDDEN",
                "You do not have permission to access this resource"
        );
    }
}
