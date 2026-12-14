package com.company.inventory.notification.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.notification.application.NotificationService;
import com.company.inventory.notification.application.NotificationService.NotificationPreferencesView;
import com.company.inventory.notification.application.NotificationService.PreferenceUpdate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Employee notification preferences. Mandatory templates cannot be disabled.
 */
@RestController
@RequestMapping(ApiPaths.NOTIFICATION_PREFERENCES_BASE)
@Tag(name = "Notifications", description = "Employee notification inbox and read state")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class NotificationPreferenceController {

    private final NotificationService notificationService;

    public NotificationPreferenceController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('NOTIFICATION_VIEW')")
    @Operation(summary = "Get effective notification preferences for the authenticated employee")
    public ResponseEntity<ApiResponse<NotificationPreferencesView>> getPreferences(
            @AuthenticationPrincipal AuthenticatedPrincipal principal
    ) {
        return ResponseEntity.ok(ApiResponse.ok(notificationService.getPreferences(principal)));
    }

    @PutMapping
    @PreAuthorize("@authz.hasCompanyPermission('NOTIFICATION_VIEW')")
    @Operation(summary = "Update non-mandatory notification preferences")
    public ResponseEntity<ApiResponse<NotificationPreferencesView>> updatePreferences(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody PreferencesUpdateCommand command
    ) {
        List<PreferenceUpdate> updates = command.preferences().stream()
                .map(item -> new PreferenceUpdate(item.notificationType(), item.channel(), item.enabled()))
                .toList();
        return ResponseEntity.ok(ApiResponse.ok(
                "Notification preferences updated",
                notificationService.updatePreferences(principal, updates)));
    }

    public record PreferencesUpdateCommand(
            @NotNull @Size(min = 1, max = 200) List<@Valid PreferenceItemCommand> preferences
    ) {
    }

    public record PreferenceItemCommand(
            @NotBlank @Size(max = 80) String notificationType,
            @NotBlank @Size(max = 20) String channel,
            boolean enabled
    ) {
    }
}
