package com.company.inventory.identity.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.identity.application.EmployeeInvitationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Employee invitation issuance, revocation, and acceptance endpoints (Phase 6 Section 4.1 & 13).
 */
@RestController
@RequestMapping(ApiPaths.EMPLOYEES_BASE + "/invitations")
@Tag(name = "Employee Invitations", description = "Company employee invitation and onboarding endpoints")
public class EmployeeInvitationController {

    private final EmployeeInvitationService invitationService;

    public EmployeeInvitationController(EmployeeInvitationService invitationService) {
        this.invitationService = invitationService;
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('USER_INVITE')")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Invite an employee into the active company with roles and optional location scope")
    public ResponseEntity<ApiResponse<EmployeeInvitationService.InvitationView>> inviteEmployee(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody EmployeeInvitationService.InviteEmployeeCommand command,
            HttpServletRequest request
    ) {
        EmployeeInvitationService.InvitationView invitation = invitationService.inviteEmployee(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Employee invitation sent successfully", invitation));
    }

    @GetMapping
    @PreAuthorize("@authz.hasAnyCompanyPermission('USER_INVITE', 'USER_VIEW')")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "List invitations for the active company")
    public ResponseEntity<ApiResponse<List<EmployeeInvitationService.InvitationView>>> listInvitations(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Invitations retrieved successfully",
                invitationService.listCompanyInvitations(principal)
        ));
    }

    @PostMapping("/{invitationId}/revoke")
    @PreAuthorize("@authz.hasCompanyPermission('USER_INVITE')")
    @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
    @Operation(summary = "Revoke a pending employee invitation")
    public ResponseEntity<ApiResponse<Void>> revokeInvitation(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID invitationId,
            HttpServletRequest request
    ) {
        invitationService.revokeInvitation(principal, invitationId, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.ok(ApiResponse.ok("Invitation revoked successfully", null));
    }

    @PostMapping("/accept")
    @Operation(summary = "Accept an employee invitation, activate account if needed, and provision membership")
    public ResponseEntity<ApiResponse<EmployeeInvitationService.AcceptInvitationResult>> acceptInvitation(
            @Valid @RequestBody EmployeeInvitationService.AcceptInvitationCommand command,
            HttpServletRequest request
    ) {
        EmployeeInvitationService.AcceptInvitationResult result = invitationService.acceptInvitation(
                command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.ok(ApiResponse.ok("Invitation accepted successfully", result));
    }
}

