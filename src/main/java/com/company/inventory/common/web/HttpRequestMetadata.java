package com.company.inventory.common.web;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Extracts sanitized request metadata without trusting unverified forwarding headers.
 */
public final class HttpRequestMetadata {

    private static final int MAX_USER_AGENT_LENGTH = 512;

    private HttpRequestMetadata() {
    }

    public static String clientIp(HttpServletRequest request) {
        if (request == null || request.getRemoteAddr() == null) {
            return "unknown";
        }
        String addr = request.getRemoteAddr().trim();
        return addr.length() > 64 ? addr.substring(0, 64) : addr;
    }

    public static String userAgent(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        String ua = request.getHeader("User-Agent");
        if (ua == null || ua.isBlank()) {
            return null;
        }
        String trimmed = ua.trim();
        return trimmed.length() > MAX_USER_AGENT_LENGTH ? trimmed.substring(0, MAX_USER_AGENT_LENGTH) : trimmed;
    }
}

