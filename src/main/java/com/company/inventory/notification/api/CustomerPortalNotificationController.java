package com.company.inventory.notification.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.notification.application.NotificationService;
import com.company.inventory.notification.application.NotificationService.NotificationPreferencesView;
import com.company.inventory.notification.application.NotificationService.NotificationView;
import com.company.inventory.notification.application.NotificationService.PreferenceUpdate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Customer portal notification inbox. Access is restricted to the authenticated customer account and
 * to customer records actively linked to that account.
 */
@RestController
@RequestMapping(ApiPaths.CUSTOMER_PORTAL_BASE)
@Tag(name = "Customer Portal Notifications", description = "Customer notification inbox and preferences")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
@PreAuthorize("@authz.isCustomerPortal()")
public class CustomerPortalNotificationController {

    private final NotificationService notificationService;

    public CustomerPortalNotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping("/notifications")
    @Operation(summary = "List the authenticated customer's notifications")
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

    @GetMapping("/notifications/{notificationId}")
    @Operation(summary = "Get one notification owned by the authenticated customer")
    public ResponseEntity<ApiResponse<NotificationView>> get(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID notificationId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(notificationService.getMine(principal, notificationId)));
    }

    @PostMapping("/notifications/{notificationId}/read")
    @Operation(summary = "Mark one owned customer notification as read")
    public ResponseEntity<ApiResponse<NotificationView>> markRead(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID notificationId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Notification marked as read",
                notificationService.markRead(principal, notificationId)));
    }

    @PostMapping("/notifications/read-all")
    @Operation(summary = "Mark all owned customer notifications as read")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> markAllRead(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Notifications marked as read",
                Map.of("updated", notificationService.markAllRead(principal))));
    }

    @GetMapping("/notification-preferences")
    @Operation(summary = "Get effective notification preferences for the authenticated customer")
    public ResponseEntity<ApiResponse<NotificationPreferencesView>> getPreferences(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(notificationService.getPreferences(principal)));
    }

    @PutMapping("/notification-preferences")
    @Operation(summary = "Update non-mandatory customer notification preferences")
    public ResponseEntity<ApiResponse<NotificationPreferencesView>> updatePreferences(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody NotificationPreferenceController.PreferencesUpdateCommand command
    ) {
        List<PreferenceUpdate> updates = command.preferences().stream()
                .map(item -> new PreferenceUpdate(item.notificationType(), item.channel(), item.enabled()))
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(
                "Notification preferences updated",
                notificationService.updatePreferences(principal, updates)));
    }
}
