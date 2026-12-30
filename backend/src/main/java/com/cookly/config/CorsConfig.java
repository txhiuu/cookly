package com.cookly.config;

import com.cookly.auth.security.CookieCsrfValidationFilter;
import com.cookly.auth.security.OriginAllowlistValidator;
import com.cookly.auth.security.SecurityErrorResponseWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpResponse;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.DefaultCorsProcessor;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import java.io.IOException;
import java.util.List;

/**
 * Cross-Origin Resource Sharing configuration driven by environment variables.
 */
@Configuration
public class CorsConfig {

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins:http://localhost:3000}") String allowedOrigins
    ) {
        CorsConfiguration config = new CorsConfiguration();
        List<String> origins = OriginAllowlistValidator.parseAllowedOrigins(allowedOrigins);
        config.setAllowedOrigins(origins);
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                "Accept",
                "If-Match",
                "X-Requested-With",
                "X-CSRF-TOKEN",
                "X-Client-Platform"
        ));
        config.setExposedHeaders(List.of("Retry-After", "Content-Disposition", "ETag"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    /**
     * Registers CorsFilter for Spring Security with standardized JSON ErrorResponse rejections.
     * Servlet auto-registration is disabled so CorsFilter runs strictly once inside SecurityFilterChain.
     */
    @Bean(name = "corsFilter")
    public CorsFilter corsFilter(
            CorsConfigurationSource corsConfigurationSource,
            ObjectProvider<SecurityErrorResponseWriter> errorResponseWriterProvider
    ) {
        CorsFilter filter = new CorsFilter(corsConfigurationSource);
        SecurityErrorResponseWriter writer = errorResponseWriterProvider.getIfAvailable();
        if (writer != null) {
            filter.setCorsProcessor(new JsonErrorCorsProcessor(writer));
        }
        return filter;
    }

    @Bean
    @ConditionalOnBean(name = "corsFilter")
    public FilterRegistrationBean<CorsFilter> corsFilterRegistration(CorsFilter corsFilter) {
        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(corsFilter);
        registration.setEnabled(false);
        return registration;
    }

    private static final class JsonErrorCorsProcessor extends DefaultCorsProcessor {

        private static final ThreadLocal<HttpServletRequest> CURRENT_REQUEST = new ThreadLocal<>();

        private final SecurityErrorResponseWriter errorResponseWriter;

        private JsonErrorCorsProcessor(SecurityErrorResponseWriter errorResponseWriter) {
            this.errorResponseWriter = errorResponseWriter;
        }

        @Override
        public boolean processRequest(
                CorsConfiguration configuration,
                HttpServletRequest request,
                HttpServletResponse response
        ) throws IOException {
            CURRENT_REQUEST.set(request);
            try {
                return super.processRequest(configuration, request, response);
            } finally {
                CURRENT_REQUEST.remove();
            }
        }

        @Override
        protected void rejectRequest(ServerHttpResponse serverResponse) throws IOException {
            HttpServletRequest request = CURRENT_REQUEST.get();
            if (request != null && serverResponse instanceof ServletServerHttpResponse servletResponse) {
                errorResponseWriter.write(
                        request,
                        servletResponse.getServletResponse(),
                        HttpServletResponse.SC_FORBIDDEN,
                        CookieCsrfValidationFilter.ERROR_CODE_ORIGIN_NOT_ALLOWED,
                        "Request origin is not permitted"
                );
                return;
            }
            super.rejectRequest(serverResponse);
        }
    }
}
