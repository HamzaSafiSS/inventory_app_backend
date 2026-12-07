package com.company.inventory.audit.api;

import com.company.inventory.audit.application.AuditEventFilterCriteria;
import com.company.inventory.audit.application.AuditEventView;
import com.company.inventory.audit.application.AuditQueryService;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Super Administrator platform-wide read-only audit endpoints.
 */
@RestController
@RequestMapping(ApiPaths.PLATFORM_BASE + "/audit-events")
@Tag(name = "Platform Audit", description = "Super Administrator platform-wide audit trail endpoints")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class PlatformAuditController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "occurredAt", "occurredAt",
            "action", "action",
            "outcome", "outcome"
    );

    private final AuditQueryService auditQueryService;
    private final AppProperties appProperties;

    public PlatformAuditController(AuditQueryService auditQueryService, AppProperties appProperties) {
        this.auditQueryService = auditQueryService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasPlatformPermission('PLATFORM_AUDIT_VIEW')")
    @Operation(summary = "List platform and cross-company audit events (Super Administrator only)")
    public ResponseEntity<ApiResponse<PagedResponse<AuditEventView>>> listPlatformAuditEvents(
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort,
            AuditEventFilterCriteria criteria
    ) {
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                ALLOWED_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "occurredAt")
        );
        PagedResponse<AuditEventView> result = auditQueryService.listPlatformAuditEvents(companyId, criteria, pageable);
        return ResponseEntity.ok(ApiResponse.ok("Platform audit events retrieved successfully", result));
    }
}

