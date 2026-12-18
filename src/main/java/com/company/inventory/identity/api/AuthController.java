package com.company.inventory.identity.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.AuthCookieHelper;
import com.company.inventory.common.web.CompanyContextFilter;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.identity.application.EmployeeAuthService;
import com.company.inventory.identity.application.TokenSessionPort;
import com.company.inventory.tenant.application.ActiveCompanyContextView;
import com.company.inventory.tenant.application.MembershipSummaryView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Internal employee authentication, refresh rotation, password recovery, session management,
 * and company context switching endpoints (Phase 2.5 Section 4 & 7.1, Phase 6 Section 13 & 14).
 */
@RestController
@Tag(name = "Authentication & Context", description = "Employee authentication, sessions, and company context switching")
public class AuthController {

    private final EmployeeAuthService employeeAuthService;
    private final AuthCookieHelper authCookieHelper;

    public AuthController(EmployeeAuthService employeeAuthService, AuthCookieHelper authCookieHelper) {
        this.employeeAuthService = employeeAuthService;
        this.authCookieHelper = authCookieHelper;
    }

    @GetMapping(ApiPaths.AUTH_BASE + "/csrf")
    @Operation(summary = "Issue or refresh CSRF double-submit cookie token")
    public ResponseEntity<ApiResponse<CsrfTokenResponse>> csrfToken(
            CsrfToken csrfToken,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String tokenValue = csrfToken != null
                ? csrfToken.getToken()
                : authCookieHelper.rotateCsrfToken(request, response);
        String headerName = csrfToken != null ? csrfToken.getHeaderName() : "X-XSRF-TOKEN";
        return ResponseEntity.ok(ApiResponse.ok(
                "CSRF token issued",
                new CsrfTokenResponse(tokenValue, headerName)
        ));
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/register")
    @Operation(summary = "Internal employee registration endpoint (subject to invite-only policy)")
    public ResponseEntity<ApiResponse<EmployeeAuthService.UserProfileView>> register(
            @Valid @RequestBody EmployeeAuthService.RegisterInternalUserCommand command,
            HttpServletRequest request
    ) {
        EmployeeAuthService.UserProfileView created = employeeAuthService.registerInternalUser(
                command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Account registered and pending activation", created));
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/register-owner")
    @Operation(summary = "Register a new Company Owner account")
    public ResponseEntity<ApiResponse<EmployeeAuthService.UserProfileView>> registerOwner(
            @Valid @RequestBody EmployeeAuthService.RegisterCompanyOwnerCommand command,
            HttpServletRequest request
    ) {
        EmployeeAuthService.UserProfileView created = employeeAuthService.registerCompanyOwner(
                command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Company owner account registered successfully", created));
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/login")
    @Operation(summary = "Authenticate internal user or platform administrator")
    public ResponseEntity<ApiResponse<EmployeeAuthService.AuthTokenResponse>> login(
            @Valid @RequestBody EmployeeAuthService.LoginCommand command,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        UUID headerCompanyId = CompanyContextFilter.extractRequestedCompanyId(request).orElse(null);
        EmployeeAuthService.AuthResult result = employeeAuthService.login(
                command,
                headerCompanyId,
                HttpRequestMetadata.clientIp(request),
                HttpRequestMetadata.userAgent(request)
        );
        authCookieHelper.setInternalRefreshCookie(
                response, result.rawRefreshToken(), result.refreshTokenExpiresInSeconds()
        );
        authCookieHelper.rotateCsrfToken(request, response);
        return ResponseEntity.ok(ApiResponse.ok("Login successful", result.responseBody()));
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/refresh")
    @Operation(summary = "Rotate refresh token cookie and issue a fresh short-lived access JWT")
    public ResponseEntity<ApiResponse<EmployeeAuthService.AuthTokenResponse>> refresh(
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String rawRefreshToken = authCookieHelper.extractInternalRefreshCookie(request).orElse(null);
        UUID headerCompanyId = CompanyContextFilter.extractRequestedCompanyId(request).orElse(null);
        try {
            EmployeeAuthService.AuthResult result = employeeAuthService.refresh(
                    rawRefreshToken,
                    headerCompanyId,
                    HttpRequestMetadata.clientIp(request),
                    HttpRequestMetadata.userAgent(request)
            );
            authCookieHelper.setInternalRefreshCookie(
                    response, result.rawRefreshToken(), result.refreshTokenExpiresInSeconds()
            );
            authCookieHelper.rotateCsrfToken(request, response);
            return ResponseEntity.ok(ApiResponse.ok("Token refreshed successfully", result.responseBody()));
        } catch (RuntimeException ex) {
            authCookieHelper.clearInternalRefreshCookie(response);
            throw ex;
        }
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/logout")
    @Operation(summary = "Revoke current refresh session and clear authentication cookies")
    public ResponseEntity<ApiResponse<Void>> logout(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String rawRefreshToken = authCookieHelper.extractInternalRefreshCookie(request).orElse(null);
        employeeAuthService.logout(rawRefreshToken, principal, HttpRequestMetadata.clientIp(request));
        authCookieHelper.clearInternalRefreshCookie(response);
        authCookieHelper.clearCsrfToken(request, response);
        return ResponseEntity.ok(ApiResponse.ok("Logged out successfully", null));
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/logout-all")
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Revoke all active sessions for the current user across all devices")
    public ResponseEntity<ApiResponse<Void>> logoutAll(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        employeeAuthService.logoutAll(principal, HttpRequestMetadata.clientIp(request));
        authCookieHelper.clearInternalRefreshCookie(response);
        authCookieHelper.clearCsrfToken(request, response);
        return ResponseEntity.ok(ApiResponse.ok("All sessions revoked successfully", null));
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/forgot-password")
    @Operation(summary = "Request a time-limited password recovery token without leaking account existence")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody EmployeeAuthService.ForgotPasswordCommand command,
            HttpServletRequest request
    ) {
        employeeAuthService.forgotPassword(command, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.ok(ApiResponse.ok(
                "If an eligible account exists for this email, password recovery instructions have been sent",
                null
        ));
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/reset-password")
    @Operation(summary = "Reset password using a valid one-time recovery token")
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody EmployeeAuthService.ResetPasswordCommand command,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        employeeAuthService.resetPassword(command, HttpRequestMetadata.clientIp(request));
        authCookieHelper.clearInternalRefreshCookie(response);
        return ResponseEntity.ok(ApiResponse.ok("Password reset successfully", null));
    }

    @PostMapping(ApiPaths.AUTH_BASE + "/activate")
    @Operation(summary = "Activate an invited or pending internal user account")
    public ResponseEntity<ApiResponse<EmployeeAuthService.UserProfileView>> activate(
            @Valid @RequestBody EmployeeAuthService.ActivateAccountCommand command,
            HttpServletRequest request
    ) {
        EmployeeAuthService.UserProfileView activated = employeeAuthService.activateAccount(
                command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Account activated successfully", activated));
    }

    @PostMapping({ApiPaths.AUTH_BASE + "/change-password", ApiPaths.ME_BASE + "/change-password"})
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Change current authenticated user's password and invalidate active sessions")
    public ResponseEntity<ApiResponse<Void>> changePassword(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody EmployeeAuthService.ChangePasswordCommand command,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        employeeAuthService.changePassword(principal, command, HttpRequestMetadata.clientIp(request));
        authCookieHelper.clearInternalRefreshCookie(response);
        return ResponseEntity.ok(ApiResponse.ok("Password changed successfully", null));
    }

    @GetMapping({ApiPaths.ME_BASE, ApiPaths.AUTH_BASE + "/me"})
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Get current authenticated user profile, memberships, and active company context")
    public ResponseEntity<ApiResponse<EmployeeAuthService.CurrentUserView>> me(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Current user retrieved successfully",
                employeeAuthService.getCurrentUser(principal)
        ));
    }

    @GetMapping({ApiPaths.ME_BASE + "/memberships", ApiPaths.MEMBERSHIPS_BASE})
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "List active company memberships accessible to the current user")
    public ResponseEntity<ApiResponse<List<MembershipSummaryView>>> listMyMemberships(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Memberships retrieved successfully",
                employeeAuthService.listMyMemberships(principal)
        ));
    }

    @PostMapping({ApiPaths.ME_BASE + "/active-company", ApiPaths.MEMBERSHIPS_BASE + "/switch"})
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Switch active company context after verifying active membership")
    public ResponseEntity<ApiResponse<EmployeeAuthService.AuthTokenResponse>> switchCompany(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody EmployeeAuthService.SwitchCompanyCommand command,
            HttpServletRequest request
    ) {
        EmployeeAuthService.AuthResult result = employeeAuthService.switchActiveCompany(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Active company context updated", result.responseBody()));
    }

    @GetMapping({ApiPaths.ME_BASE + "/context", ApiPaths.MEMBERSHIPS_BASE + "/current"})
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Retrieve current active company context, roles, permissions, and location scope")
    public ResponseEntity<ApiResponse<ActiveCompanyContextView>> currentContext(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Active company context retrieved successfully",
                employeeAuthService.getCurrentCompanyContext(principal)
        ));
    }

    @GetMapping(ApiPaths.ME_BASE + "/permissions")
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Retrieve effective permissions for the active context")
    public ResponseEntity<ApiResponse<Set<String>>> myPermissions(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Permissions retrieved successfully",
                employeeAuthService.getMyPermissions(principal)
        ));
    }

    @GetMapping({ApiPaths.ME_BASE + "/sessions", ApiPaths.AUTH_BASE + "/sessions"})
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "List active refresh sessions for the current authenticated user")
    public ResponseEntity<ApiResponse<List<TokenSessionPort.SessionView>>> listMySessions(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Active sessions retrieved successfully",
                employeeAuthService.listMySessions(principal)
        ));
    }

    @DeleteMapping({ApiPaths.ME_BASE + "/sessions/{sessionId}", ApiPaths.AUTH_BASE + "/sessions/{sessionId}"})
    @PreAuthorize("@authz.isInternalOrPlatform()")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Revoke one of the current user's active sessions")
    public ResponseEntity<ApiResponse<Void>> revokeSession(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID sessionId,
            HttpServletRequest request
    ) {
        employeeAuthService.revokeMySession(principal, sessionId, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.ok(ApiResponse.ok("Session revoked successfully", null));
    }

    public record CsrfTokenResponse(String token, String headerName) {
    }
}

