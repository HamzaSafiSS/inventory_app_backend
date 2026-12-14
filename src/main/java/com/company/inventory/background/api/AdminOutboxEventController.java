package com.company.inventory.background.api;

import com.company.inventory.background.application.BackgroundJobAdminService;
import com.company.inventory.background.application.BackgroundJobAdminService.OutboxEventView;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative monitoring endpoint for committed transactional-outbox events.
 */
@RestController
@RequestMapping(ApiPaths.ADMIN_OUTBOX_EVENTS_BASE)
@Tag(name = "Background Administration", description = "Monitor and recover asynchronous background work")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class AdminOutboxEventController {

    private final BackgroundJobAdminService backgroundJobAdminService;

    public AdminOutboxEventController(BackgroundJobAdminService backgroundJobAdminService) {
        this.backgroundJobAdminService = backgroundJobAdminService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('BACKGROUND_JOB_VIEW')")
    @Operation(summary = "List outbox events for the active company")
    public ResponseEntity<ApiResponse<PagedResponse<OutboxEventView>>> listOutboxEvents(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                backgroundJobAdminService.listOutboxEvents(principal, status, eventType, page, size, sort)));
    }
}
