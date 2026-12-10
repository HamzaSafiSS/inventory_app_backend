package com.company.inventory.delivery.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.delivery.application.DeliveryService;
import com.company.inventory.delivery.application.DeliveryService.CustomerOrderTrackingView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders")
@Tag(name = "Customer Portal Shipment Tracking", description = "Customer-scoped shipment tracking for linked portal orders")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CustomerPortalDeliveryController {

    private final DeliveryService deliveryService;

    public CustomerPortalDeliveryController(DeliveryService deliveryService) {
        this.deliveryService = deliveryService;
    }

    @GetMapping("/{orderId}/tracking")
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "Track shipments and delivery progress for an authorized customer portal order")
    public ResponseEntity<ApiResponse<CustomerOrderTrackingView>> getOrderTracking(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Shipment tracking retrieved successfully",
                deliveryService.getCustomerOrderTracking(principal, orderId)
        ));
    }
}

