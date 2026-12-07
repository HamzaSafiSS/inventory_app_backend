package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.ApplicationException;
import com.company.inventory.common.web.CompanyContextFilter;
import com.company.inventory.common.web.CorrelationIdFilter;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.tenant.application.ActorType;
import com.company.inventory.tenant.application.TenantContext;
import com.company.inventory.tenant.application.TenantContextHolder;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Authenticates Bearer JWT access tokens, validates active sessions/accounts/memberships,
 * binds Spring Security authorities, and populates {@link TenantContextHolder} with cleanup.
 */
class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final PrincipalAuthenticationResolver resolver;
    private final ObjectMapper objectMapper;

    JwtAuthenticationFilter(PrincipalAuthenticationResolver resolver, ObjectMapper objectMapper) {
        this.resolver = resolver;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        try {
            String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (authHeader != null && authHeader.startsWith(BEARER_PREFIX)) {
                String rawToken = authHeader.substring(BEARER_PREFIX.length()).trim();
                if (!rawToken.isEmpty()) {
                    UUID requestedCompanyId = CompanyContextFilter.extractRequestedCompanyId(request).orElse(null);
                    AuthenticatedPrincipal principal = resolver.resolveFromBearerToken(
                            rawToken,
                            requestedCompanyId,
                            request.getRequestURI(),
                            HttpRequestMetadata.clientIp(request)
                    );

                    List<GrantedAuthority> authorities = buildAuthorities(principal);
                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(principal, null, authorities);
                    SecurityContextHolder.getContext().setAuthentication(authentication);

                    ActorType actorType = ActorType.valueOf(principal.actorType());
                    String correlationId = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
                    TenantContextHolder.set(new TenantContext(
                            principal.activeCompanyId(),
                            principal.principalId(),
                            actorType,
                            correlationId
                    ));
                }
            }

            filterChain.doFilter(request, response);
        } catch (ApplicationException ex) {
            SecurityContextHolder.clearContext();
            TenantContextHolder.clear();
            response.setStatus(ex.getStatus().value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            objectMapper.writeValue(
                    response.getWriter(),
                    ApiResponse.error(ex.getErrorCode(), ex.getMessage())
            );
        } finally {
            TenantContextHolder.clear();
            SecurityContextHolder.clearContext();
        }
    }

    private List<GrantedAuthority> buildAuthorities(AuthenticatedPrincipal principal) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ACTOR_" + principal.actorType()));
        for (String role : principal.roles()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
        }
        for (String permission : principal.permissions()) {
            authorities.add(new SimpleGrantedAuthority(permission));
        }
        return authorities;
    }
}

