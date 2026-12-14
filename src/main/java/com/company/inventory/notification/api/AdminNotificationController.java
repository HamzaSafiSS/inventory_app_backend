package com.company.inventory.notification.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.notification.application.NotificationService;
import com.company.inventory.notification.application.NotificationService.AdminNotificationSummaryView;
import com.company.inventory.notification.application.NotificationService.AdminNotificationView;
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
 * Administrative notification delivery monitoring. Does not expose message bodies or recipient
 * email addresses.
 */
@RestController
@RequestMapping(ApiPaths.ADMIN_NOTIFICATIONS_BASE)
@Tag(name = "Notification Administration", description = "Monitor notification delivery and failures")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class AdminNotificationController {

    private final NotificationService notificationService;

    public AdminNotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('NOTIFICATION_MANAGE')")
    @Operation(summary = "List company notifications with delivery status and attempt counts")
    public ResponseEntity<ApiResponse<PagedResponse<AdminNotificationView>>> list(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) String recipientType,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                notificationService.listCompanyNotifications(
                        principal, status, channel, recipientType, page, size, sort)));
    }

    @GetMapping("/summary")
    @PreAuthorize("@authz.hasCompanyPermission('NOTIFICATION_MANAGE')")
    @Operation(summary = "Summarize company notification statuses and delivery attempts")
    public ResponseEntity<ApiResponse<AdminNotificationSummaryView>> summary(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                notificationService.getCompanyNotificationSummary(principal)));
    }
}
