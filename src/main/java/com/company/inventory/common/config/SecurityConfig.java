package com.company.inventory.common.config;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.web.HttpHeaderConstants;
import com.company.inventory.common.web.SecurityFilterContributor;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.session.NullAuthenticatedSessionStrategy;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Deny-by-default Spring Security configuration enforcing:
 * <ul>
 *   <li>Stateless JWT authentication via plugged-in {@link SecurityFilterContributor}s</li>
 *   <li>Double-submit CSRF protection for HttpOnly refresh-cookie endpoints</li>
 *   <li>Strict principal boundary isolation between {@code /api/v1/platform/**},
 *       {@code /api/v1/customer-portal/**}, and internal {@code /api/v1/**}</li>
 *   <li>Method-level RBAC and location-scope evaluation via {@code @EnableMethodSecurity}</li>
 * </ul>
 */
@Configuration(proxyBeanMethods = false)
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final Set<String> COOKIE_AUTHENTICATED_PATHS = Set.of(
            ApiPaths.AUTH_BASE + "/refresh",
            ApiPaths.AUTH_BASE + "/logout",
            ApiPaths.AUTH_BASE + "/logout-all",
            ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/refresh",
            ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/logout"
    );

    private final AppProperties appProperties;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<SecurityProperties> securityPropertiesProvider;
    private final ObjectProvider<List<SecurityFilterContributor>> filterContributorsProvider;

    public SecurityConfig(
            AppProperties appProperties,
            ObjectMapper objectMapper,
            ObjectProvider<SecurityProperties> securityPropertiesProvider,
            ObjectProvider<List<SecurityFilterContributor>> filterContributorsProvider
    ) {
        this.appProperties = appProperties;
        this.objectMapper = objectMapper;
        this.securityPropertiesProvider = securityPropertiesProvider;
        this.filterContributorsProvider = filterContributorsProvider;
    }

    @Bean
    public AuthenticationManager authenticationManager() {
        return authentication -> {
            throw new DisabledException("Direct AuthenticationManager usage is disabled; use JWT authentication endpoints");
        };
    }

    @Bean
    public CsrfTokenRepository csrfTokenRepository() {
        SecurityProperties secProps = securityPropertiesProvider.getIfAvailable();
        String cookieName = secProps != null ? secProps.cookie().csrfCookieName() : "XSRF-TOKEN";
        String headerName = secProps != null ? secProps.cookie().csrfHeaderName() : HttpHeaderConstants.CSRF_HEADER;
        boolean secure = secProps == null || secProps.cookie().secure();
        String sameSite = secProps != null ? secProps.cookie().sameSite() : "Lax";

        CookieCsrfTokenRepository repository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookieName(cookieName);
        repository.setHeaderName(headerName);
        repository.setCookieCustomizer(cookie -> cookie
                .path("/")
                .secure(secure)
                .sameSite(sameSite)
        );
        return repository;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CsrfTokenRepository csrfTokenRepository
    ) throws Exception {
        CsrfTokenRequestAttributeHandler requestHandler = new CsrfTokenRequestAttributeHandler();
        requestHandler.setCsrfRequestAttributeName("_csrf");

        http
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokenRepository)
                        .csrfTokenRequestHandler(requestHandler)
                        .requireCsrfProtectionMatcher(csrfProtectionMatcher())
                        .sessionAuthenticationStrategy(new NullAuthenticatedSessionStrategy())
                )
                .cors(cors -> cors.configurationSource(corsConfigurationSource()))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(ref -> ref.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                        .cacheControl(Customizer.withDefaults())
                )
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, authException) ->
                                writeErrorResponse(
                                        response,
                                        HttpStatus.UNAUTHORIZED,
                                        "UNAUTHORIZED",
                                        "Authentication is required to access this resource"
                                ))
                        .accessDeniedHandler((request, response, accessDeniedException) -> {
                            if (accessDeniedException instanceof CsrfException) {
                                writeErrorResponse(
                                        response,
                                        HttpStatus.FORBIDDEN,
                                        "CSRF_TOKEN_INVALID",
                                        "Invalid or missing CSRF token"
                                );
                                return;
                            }
                            writeErrorResponse(
                                    response,
                                    HttpStatus.FORBIDDEN,
                                    "FORBIDDEN",
                                    "You do not have permission to perform this operation"
                            );
                        })
                )
                .authorizeHttpRequests(auth -> {
                    auth.requestMatchers(HttpMethod.GET,
                            ApiPaths.HEALTH,
                            "/actuator/health",
                            "/actuator/health/**",
                            "/actuator/info",
                            ApiPaths.AUTH_BASE + "/csrf"
                    ).permitAll();

                    auth.requestMatchers(HttpMethod.POST,
                            ApiPaths.AUTH_BASE + "/register",
                            ApiPaths.AUTH_BASE + "/register-owner",
                            ApiPaths.AUTH_BASE + "/login",
                            ApiPaths.AUTH_BASE + "/refresh",
                            ApiPaths.AUTH_BASE + "/logout",
                            ApiPaths.AUTH_BASE + "/forgot-password",
                            ApiPaths.AUTH_BASE + "/reset-password",
                            ApiPaths.AUTH_BASE + "/activate",
                            ApiPaths.EMPLOYEES_BASE + "/invitations/accept",
                            ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register",
                            ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login",
                            ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/refresh",
                            ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/logout",
                            ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/forgot-password",
                            ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/reset-password"
                    ).permitAll();

                    if (appProperties.openApi().enabled()) {
                        auth.requestMatchers(
                                "/v3/api-docs/**",
                                "/swagger-ui/**",
                                "/swagger-ui.html"
                        ).permitAll();
                    }

                    // Strict boundary isolation across platform, customer portal, and internal APIs:
                    auth.requestMatchers(ApiPaths.PLATFORM_BASE + "/**")
                            .hasAuthority("ACTOR_SUPER_ADMIN");
                    auth.requestMatchers(ApiPaths.CUSTOMER_PORTAL_BASE + "/**")
                            .hasAuthority("ACTOR_CUSTOMER_PORTAL");
                    auth.anyRequest().authenticated();
                });

        List<SecurityFilterContributor> contributors = filterContributorsProvider.getIfAvailable(List::of);
        contributors.stream()
                .sorted(Comparator.comparingInt(OrderUtils::resolveOrder))
                .forEach(contributor -> http.addFilterBefore(
                        contributor.securityFilter(),
                        UsernamePasswordAuthenticationFilter.class
                ));

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(appProperties.cors().allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of(
                "Authorization",
                "Content-Type",
                HttpHeaderConstants.CSRF_HEADER,
                HttpHeaderConstants.CORRELATION_ID_HEADER,
                HttpHeaderConstants.COMPANY_ID_HEADER,
                HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER
        ));
        config.setExposedHeaders(List.of(
                HttpHeaderConstants.CORRELATION_ID_HEADER,
                HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER
        ));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }

    private RequestMatcher csrfProtectionMatcher() {
        return request -> {
            if (SAFE_METHODS.contains(request.getMethod())) {
                return false;
            }
            String uri = request.getRequestURI();
            if (COOKIE_AUTHENTICATED_PATHS.contains(uri)) {
                return true;
            }
            // Also require CSRF if a state-changing request relies on refresh cookies without Bearer auth
            String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
            boolean hasBearer = authHeader != null && authHeader.startsWith("Bearer ");
            return !hasBearer && hasRefreshCookie(request);
        };
    }

    private boolean hasRefreshCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return false;
        }
        SecurityProperties secProps = securityPropertiesProvider.getIfAvailable();
        String internalName = secProps != null ? secProps.cookie().internalRefreshCookieName() : "ei_refresh_token";
        String portalName = secProps != null ? secProps.cookie().portalRefreshCookieName() : "ei_portal_refresh_token";
        for (Cookie cookie : cookies) {
            if (internalName.equals(cookie.getName()) || portalName.equals(cookie.getName())) {
                return true;
            }
        }
        return false;
    }

    private void writeErrorResponse(
            HttpServletResponse response,
            HttpStatus status,
            String code,
            String message
    ) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), ApiResponse.error(code, message));
    }

    private static final class OrderUtils {
        static int resolveOrder(SecurityFilterContributor contributor) {
            Order order = contributor.getClass().getAnnotation(Order.class);
            return order != null ? order.value() : contributor.getOrder();
        }
    }
}
