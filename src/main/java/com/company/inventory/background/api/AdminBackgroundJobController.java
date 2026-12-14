package com.company.inventory.background.api;

import com.company.inventory.background.application.BackgroundJobAdminService;
import com.company.inventory.background.application.BackgroundJobAdminService.BackgroundJobDetailView;
import com.company.inventory.background.application.BackgroundJobAdminService.BackgroundJobView;
import com.company.inventory.background.application.BackgroundJobAdminService.BackgroundMonitoringSummaryView;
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
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Administrative monitoring and recovery endpoints for background jobs and outbox processing.
 */
@RestController
@RequestMapping(ApiPaths.ADMIN_BACKGROUND_JOBS_BASE)
@Tag(name = "Background Administration", description = "Monitor and recover asynchronous background work")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class AdminBackgroundJobController {

    private final BackgroundJobAdminService backgroundJobAdminService;

    public AdminBackgroundJobController(BackgroundJobAdminService backgroundJobAdminService) {
        this.backgroundJobAdminService = backgroundJobAdminService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('BACKGROUND_JOB_VIEW')")
    @Operation(summary = "List background jobs for the active company")
    public ResponseEntity<ApiResponse<PagedResponse<BackgroundJobView>>> listJobs(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String jobType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                backgroundJobAdminService.listJobs(principal, status, jobType, page, size, sort)));
    }

    @GetMapping("/summary")
    @PreAuthorize("@authz.hasCompanyPermission('BACKGROUND_JOB_VIEW')")
    @Operation(summary = "Summarize background job, outbox, and worker health for the active company")
    public ResponseEntity<ApiResponse<BackgroundMonitoringSummaryView>> summary(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(backgroundJobAdminService.getMonitoringSummary(principal)));
    }

    @GetMapping("/{jobId}")
    @PreAuthorize("@authz.hasCompanyPermission('BACKGROUND_JOB_VIEW')")
    @Operation(summary = "Get a background job with its execution attempts")
    public ResponseEntity<ApiResponse<BackgroundJobDetailView>> getJob(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID jobId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(backgroundJobAdminService.getJob(principal, jobId)));
    }

    @PostMapping("/{jobId}/retry")
    @PreAuthorize("@authz.hasCompanyPermission('BACKGROUND_JOB_MANAGE')")
    @Operation(summary = "Retry an eligible permanently failed background job")
    public ResponseEntity<ApiResponse<BackgroundJobDetailView>> retryJob(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID jobId,
            @Valid @RequestBody(required = false) JobActionCommand command,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Background job scheduled for retry",
                backgroundJobAdminService.retryJob(
                        principal,
                        jobId,
                        command == null ? null : command.reason(),
                        HttpRequestMetadata.clientIp(request)
                )));
    }

    @PostMapping("/{jobId}/cancel")
    @PreAuthorize("@authz.hasCompanyPermission('BACKGROUND_JOB_MANAGE')")
    @Operation(summary = "Cancel an eligible background job")
    public ResponseEntity<ApiResponse<BackgroundJobDetailView>> cancelJob(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID jobId,
            @Valid @RequestBody(required = false) JobActionCommand command,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Background job cancelled",
                backgroundJobAdminService.cancelJob(
                        principal,
                        jobId,
                        command == null ? null : command.reason(),
                        HttpRequestMetadata.clientIp(request)
                )));
    }

    public record JobActionCommand(
            @Size(max = 500) String reason
    ) {
    }
}
