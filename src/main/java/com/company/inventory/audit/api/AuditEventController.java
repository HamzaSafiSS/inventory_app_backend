package com.company.inventory.audit.api;

import com.company.inventory.audit.application.AuditEventFilterCriteria;
import com.company.inventory.audit.application.AuditEventView;
import com.company.inventory.audit.application.AuditQueryService;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.exception.ForbiddenException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Read-only company audit event endpoints protected by {@code AUDIT_VIEW} and tenant isolation.
 */
@RestController
@RequestMapping(ApiPaths.AUDIT_EVENTS_BASE)
@Tag(name = "Audit Events", description = "Read-only company audit trail queries")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class AuditEventController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "occurredAt", "occurredAt",
            "action", "action",
            "outcome", "outcome"
    );

    private final AuditQueryService auditQueryService;
    private final AppProperties appProperties;

    public AuditEventController(AuditQueryService auditQueryService, AppProperties appProperties) {
        this.auditQueryService = auditQueryService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('AUDIT_VIEW')")
    @Operation(summary = "List audit events for the active company")
    public ResponseEntity<ApiResponse<PagedResponse<AuditEventView>>> listAuditEvents(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort,
            AuditEventFilterCriteria criteria
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                ALLOWED_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "occurredAt")
        );
        PagedResponse<AuditEventView> result = auditQueryService.listCompanyAuditEvents(companyId, criteria, pageable);
        return ResponseEntity.ok(ApiResponse.ok("Audit events retrieved successfully", result));
    }

    @GetMapping("/{eventId}")
    @PreAuthorize("@authz.hasCompanyPermission('AUDIT_VIEW')")
    @Operation(summary = "Retrieve a specific audit event for the active company")
    public ResponseEntity<ApiResponse<AuditEventView>> getAuditEvent(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID eventId
    ) {
        UUID companyId = requireActiveCompanyId(principal);
        AuditEventView view = auditQueryService.getCompanyAuditEvent(companyId, eventId);
        return ResponseEntity.ok(ApiResponse.ok("Audit event retrieved successfully", view));
    }

    private UUID requireActiveCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }
}

