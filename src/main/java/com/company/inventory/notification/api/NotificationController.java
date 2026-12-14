package com.company.inventory.notification.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.notification.application.NotificationService;
import com.company.inventory.notification.application.NotificationService.NotificationView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Employee in-app notification inbox. Users can only read notifications addressed to their own
 * user identity within the active company.
 */
@RestController
@RequestMapping(ApiPaths.NOTIFICATIONS_BASE)
@Tag(name = "Notifications", description = "Employee notification inbox and read state")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('NOTIFICATION_VIEW')")
    @Operation(summary = "List the authenticated employee's notifications")
    public ResponseEntity<ApiResponse<PagedResponse<NotificationView>>> list(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String channel,
            @RequestParam(required = false) Boolean unreadOnly,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                notificationService.listMine(principal, status, channel, unreadOnly, page, size, sort)));
    }

    @GetMapping("/{notificationId}")
    @PreAuthorize("@authz.hasCompanyPermission('NOTIFICATION_VIEW')")
    @Operation(summary = "Get one notification owned by the authenticated employee")
    public ResponseEntity<ApiResponse<NotificationView>> get(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID notificationId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(notificationService.getMine(principal, notificationId)));
    }

    @PostMapping("/{notificationId}/read")
    @PreAuthorize("@authz.hasCompanyPermission('NOTIFICATION_VIEW')")
    @Operation(summary = "Mark one owned notification as read")
    public ResponseEntity<ApiResponse<NotificationView>> markRead(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID notificationId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Notification marked as read",
                notificationService.markRead(principal, notificationId)));
    }

    @PostMapping("/read-all")
    @PreAuthorize("@authz.hasCompanyPermission('NOTIFICATION_VIEW')")
    @Operation(summary = "Mark all owned unread notifications as read")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> markAllRead(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        int updated = notificationService.markAllRead(principal);
        return ResponseEntity.ok(ApiResponse.ok(
                "Notifications marked as read",
                Map.of("updated", updated)));
    }
}
