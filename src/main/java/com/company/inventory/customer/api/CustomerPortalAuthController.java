package com.company.inventory.customer.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.web.AuthCookieHelper;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.customer.application.CustomerPortalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Isolated Customer Portal authentication endpoints (Phase 2.5 Section 7.14).
 */
@RestController
@RequestMapping(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth")
@Tag(name = "Customer Portal Authentication", description = "Separate external customer portal authentication")
public class CustomerPortalAuthController {

    private final CustomerPortalService customerPortalService;
    private final AuthCookieHelper authCookieHelper;

    public CustomerPortalAuthController(
            CustomerPortalService customerPortalService,
            AuthCookieHelper authCookieHelper
    ) {
        this.customerPortalService = customerPortalService;
        this.authCookieHelper = authCookieHelper;
    }

    @PostMapping("/register")
    @Operation(summary = "Register a new external customer portal account")
    public ResponseEntity<ApiResponse<CustomerPortalService.CustomerAccountView>> register(
            @Valid @RequestBody CustomerPortalService.RegisterCustomerAccountCommand command,
            HttpServletRequest request
    ) {
        CustomerPortalService.CustomerAccountView created = customerPortalService.register(
                command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Customer portal account registered successfully", created));
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate a customer portal account")
    public ResponseEntity<ApiResponse<CustomerPortalService.CustomerAuthTokenResponse>> login(
            @Valid @RequestBody CustomerPortalService.LoginCustomerAccountCommand command,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        CustomerPortalService.CustomerAuthResult result = customerPortalService.login(
                command,
                HttpRequestMetadata.clientIp(request),
                HttpRequestMetadata.userAgent(request)
        );
        authCookieHelper.setPortalRefreshCookie(
                response, result.rawRefreshToken(), result.refreshTokenExpiresInSeconds()
        );
        authCookieHelper.rotateCsrfToken(request, response);
        return ResponseEntity.ok(ApiResponse.ok("Customer portal login successful", result.responseBody()));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate customer portal refresh cookie and issue a fresh access JWT")
    public ResponseEntity<ApiResponse<CustomerPortalService.CustomerAuthTokenResponse>> refresh(
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String rawRefreshToken = authCookieHelper.extractPortalRefreshCookie(request).orElse(null);
        try {
            CustomerPortalService.CustomerAuthResult result = customerPortalService.refresh(
                    rawRefreshToken,
                    HttpRequestMetadata.clientIp(request),
                    HttpRequestMetadata.userAgent(request)
            );
            authCookieHelper.setPortalRefreshCookie(
                    response, result.rawRefreshToken(), result.refreshTokenExpiresInSeconds()
            );
            authCookieHelper.rotateCsrfToken(request, response);
            return ResponseEntity.ok(ApiResponse.ok("Customer portal token refreshed", result.responseBody()));
        } catch (RuntimeException ex) {
            authCookieHelper.clearPortalRefreshCookie(response);
            throw ex;
        }
    }

    @PostMapping("/logout")
    @Operation(summary = "Revoke customer portal refresh session and clear cookies")
    public ResponseEntity<ApiResponse<Void>> logout(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String rawRefreshToken = authCookieHelper.extractPortalRefreshCookie(request).orElse(null);
        customerPortalService.logout(rawRefreshToken, principal, HttpRequestMetadata.clientIp(request));
        authCookieHelper.clearPortalRefreshCookie(response);
        authCookieHelper.clearCsrfToken(request, response);
        return ResponseEntity.ok(ApiResponse.ok("Customer portal logged out successfully", null));
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request password recovery for a customer portal account")
    public ResponseEntity<ApiResponse<Void>> forgotPassword(
            @Valid @RequestBody CustomerPortalService.ForgotPasswordCommand command,
            HttpServletRequest request
    ) {
        customerPortalService.forgotPassword(command, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.ok(ApiResponse.ok(
                "If an eligible customer account exists for this email, recovery instructions have been sent",
                null
        ));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset customer portal account password using a valid recovery token")
    public ResponseEntity<ApiResponse<Void>> resetPassword(
            @Valid @RequestBody CustomerPortalService.ResetPasswordCommand command,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        customerPortalService.resetPassword(command, HttpRequestMetadata.clientIp(request));
        authCookieHelper.clearPortalRefreshCookie(response);
        return ResponseEntity.ok(ApiResponse.ok("Customer portal password reset successfully", null));
    }
}

