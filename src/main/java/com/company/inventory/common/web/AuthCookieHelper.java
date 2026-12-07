package com.company.inventory.common.web;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.config.SecurityProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Centralizes HttpOnly refresh cookie and CSRF cookie lifecycle operations across
 * internal authentication and isolated customer portal authentication endpoints.
 */
@Component
public class AuthCookieHelper {

    private final SecurityProperties securityProperties;
    private final ObjectProvider<CsrfTokenRepository> csrfTokenRepositoryProvider;

    public AuthCookieHelper(
            SecurityProperties securityProperties,
            ObjectProvider<CsrfTokenRepository> csrfTokenRepositoryProvider
    ) {
        this.securityProperties = securityProperties;
        this.csrfTokenRepositoryProvider = csrfTokenRepositoryProvider;
    }

    public void setInternalRefreshCookie(HttpServletResponse response, String rawRefreshToken, long maxAgeSeconds) {
        writeRefreshCookie(
                response,
                securityProperties.cookie().internalRefreshCookieName(),
                ApiPaths.AUTH_BASE,
                rawRefreshToken,
                maxAgeSeconds
        );
    }

    public void clearInternalRefreshCookie(HttpServletResponse response) {
        writeRefreshCookie(
                response,
                securityProperties.cookie().internalRefreshCookieName(),
                ApiPaths.AUTH_BASE,
                "",
                0L
        );
    }

    public void setPortalRefreshCookie(HttpServletResponse response, String rawRefreshToken, long maxAgeSeconds) {
        writeRefreshCookie(
                response,
                securityProperties.cookie().portalRefreshCookieName(),
                ApiPaths.CUSTOMER_PORTAL_BASE + "/auth",
                rawRefreshToken,
                maxAgeSeconds
        );
    }

    public void clearPortalRefreshCookie(HttpServletResponse response) {
        writeRefreshCookie(
                response,
                securityProperties.cookie().portalRefreshCookieName(),
                ApiPaths.CUSTOMER_PORTAL_BASE + "/auth",
                "",
                0L
        );
    }

    public Optional<String> extractInternalRefreshCookie(HttpServletRequest request) {
        return extractCookie(request, securityProperties.cookie().internalRefreshCookieName());
    }

    public Optional<String> extractPortalRefreshCookie(HttpServletRequest request) {
        return extractCookie(request, securityProperties.cookie().portalRefreshCookieName());
    }

    public String rotateCsrfToken(HttpServletRequest request, HttpServletResponse response) {
        CsrfTokenRepository repo = csrfTokenRepositoryProvider.getIfAvailable();
        if (repo == null) {
            return null;
        }
        CsrfToken token = repo.generateToken(request);
        repo.saveToken(token, request, response);
        return token.getToken();
    }

    public void clearCsrfToken(HttpServletRequest request, HttpServletResponse response) {
        CsrfTokenRepository repo = csrfTokenRepositoryProvider.getIfAvailable();
        if (repo != null) {
            repo.saveToken(null, request, response);
        }
    }

    private void writeRefreshCookie(
            HttpServletResponse response,
            String cookieName,
            String path,
            String value,
            long maxAgeSeconds
    ) {
        ResponseCookie cookie = ResponseCookie.from(cookieName, value)
                .httpOnly(true)
                .secure(securityProperties.cookie().secure())
                .sameSite(securityProperties.cookie().sameSite())
                .path(path)
                .maxAge(Duration.ofSeconds(Math.max(0L, maxAgeSeconds)))
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    private Optional<String> extractCookie(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isBlank()) {
                return Optional.of(cookie.getValue());
            }
        }
        return Optional.empty();
    }
}

