package com.company.inventory.background.api;

import com.company.inventory.background.application.BackgroundJobAdminService;
import com.company.inventory.background.application.BackgroundJobAdminService.BackgroundJobDetailView;
import com.company.inventory.background.application.BackgroundJobAdminService.BackgroundJobView;
import com.company.inventory.background.application.BackgroundJobAdminService.BackgroundMonitoringSummaryView;
import com.company.inventory.background.application.BackgroundJobAdminService.OutboxEventView;
import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpRequestMetadata;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Super Administrator platform-wide monitoring endpoints for background jobs and outbox events.
 * Every access is permission-checked and audited.
 */
@RestController
@RequestMapping(ApiPaths.PLATFORM_BASE)
@Tag(name = "Platform Background Monitoring", description = "Super Administrator background processing monitoring")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
@PreAuthorize("@authz.hasPlatformPermission('PLATFORM_BACKGROUND_JOB_VIEW')")
public class PlatformBackgroundMonitoringController {

    private final BackgroundJobAdminService backgroundJobAdminService;

    public PlatformBackgroundMonitoringController(BackgroundJobAdminService backgroundJobAdminService) {
        this.backgroundJobAdminService = backgroundJobAdminService;
    }

    @GetMapping("/background-jobs")
    @Operation(summary = "List background jobs across the platform or filtered by company")
    public ResponseEntity<ApiResponse<PagedResponse<BackgroundJobView>>> listPlatformJobs(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String jobType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(backgroundJobAdminService.listPlatformJobs(
                principal, companyId, status, jobType, page, size, sort, HttpRequestMetadata.clientIp(request))));
    }

    @GetMapping("/background-jobs/summary")
    @Operation(summary = "Summarize background job and outbox health across the platform or one company")
    public ResponseEntity<ApiResponse<BackgroundMonitoringSummaryView>> platformSummary(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID companyId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(backgroundJobAdminService.getPlatformMonitoringSummary(
                principal, companyId, HttpRequestMetadata.clientIp(request))));
    }

    @GetMapping("/background-jobs/{jobId}")
    @Operation(summary = "Inspect one background job and its execution history across the platform")
    public ResponseEntity<ApiResponse<BackgroundJobDetailView>> getPlatformJob(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID jobId,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(backgroundJobAdminService.getPlatformJob(
                principal, jobId, HttpRequestMetadata.clientIp(request))));
    }

    @GetMapping("/outbox-events")
    @Operation(summary = "List outbox events across the platform or filtered by company")
    public ResponseEntity<ApiResponse<PagedResponse<OutboxEventView>>> listPlatformOutboxEvents(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID companyId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String eventType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(backgroundJobAdminService.listPlatformOutboxEvents(
                principal, companyId, status, eventType, page, size, sort, HttpRequestMetadata.clientIp(request))));
    }
}

