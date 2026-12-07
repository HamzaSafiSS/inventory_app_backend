package com.company.inventory.common.web;

import com.company.inventory.common.api.ApiResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Optional;
import java.util.UUID;

/**
 * Parses and validates the syntax of optional {@code X-Company-Id} headers according to Phase 2.5 Section 4.
 * A valid header is recorded strictly as unverified request context; membership authorization
 * and tenant isolation enforcement are executed in Phase 6+ application security filters.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class CompanyContextFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper;

    public CompanyContextFilter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String rawCompanyId = request.getHeader(HttpHeaderConstants.COMPANY_ID_HEADER);
        if (rawCompanyId != null && !rawCompanyId.isBlank()) {
            try {
                UUID parsed = UUID.fromString(rawCompanyId.trim());
                request.setAttribute(HttpHeaderConstants.REQUESTED_COMPANY_ID_ATTRIBUTE, parsed);
            } catch (IllegalArgumentException _) {
                response.setStatus(HttpStatus.BAD_REQUEST.value());
                response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                objectMapper.writeValue(
                        response.getWriter(),
                        ApiResponse.error(
                                "INVALID_COMPANY_HEADER",
                                "Invalid X-Company-Id header format; expected a valid UUID"
                        )
                );
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    public static Optional<UUID> extractRequestedCompanyId(HttpServletRequest request) {
        Object value = request.getAttribute(HttpHeaderConstants.REQUESTED_COMPANY_ID_ATTRIBUTE);
        if (value instanceof UUID uuid) {
            return Optional.of(uuid);
        }
        return Optional.empty();
    }
}

