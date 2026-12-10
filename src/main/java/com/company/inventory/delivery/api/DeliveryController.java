package com.company.inventory.delivery.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.idempotency.IdempotencyResult;
import com.company.inventory.common.application.idempotency.IdempotencyService;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.common.web.HttpHeaderConstants;
import com.company.inventory.common.web.HttpRequestMetadata;
import com.company.inventory.delivery.application.DeliveryService;
import com.company.inventory.delivery.application.DeliveryService.AssignDeliveryCommand;
import com.company.inventory.delivery.application.DeliveryService.CompleteDeliveryCommand;
import com.company.inventory.delivery.application.DeliveryService.CreateDeliveryCommand;
import com.company.inventory.delivery.application.DeliveryService.DeliveryDetailView;
import com.company.inventory.delivery.application.DeliveryService.DeliveryView;
import com.company.inventory.delivery.application.DeliveryService.FailDeliveryCommand;
import com.company.inventory.delivery.application.DeliveryService.RecordAttemptCommand;
import com.company.inventory.delivery.application.DeliveryService.StartDeliveryCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.DELIVERIES_BASE)
@Tag(name = "Deliveries", description = "Shipment creation from dispatched fulfillments, delivery personnel assignment, transit tracking, attempts, and proof of delivery")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class DeliveryController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "deliveryNumber", "deliveryNumber",
            "trackingNumber", "trackingNumber",
            "deliveryStatus", "deliveryStatus",
            "scheduledAt", "scheduledAt",
            "deliveredAt", "deliveredAt",
            "createdAt", "createdAt"
    );

    private final DeliveryService deliveryService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public DeliveryController(
            DeliveryService deliveryService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.deliveryService = deliveryService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasAnyCompanyPermission('DELIVERY_VIEW', 'DELIVERY_MANAGE', 'DELIVERY_ASSIGNED_UPDATE') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId) or @authz.hasCompanyPermission('DELIVERY_ASSIGNED_UPDATE'))")
    @Operation(summary = "List deliveries within authorized company, warehouse, or assigned-driver scope")
    public ResponseEntity<ApiResponse<PagedResponse<DeliveryView>>> listDeliveries(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID salesOrderId,
            @RequestParam(required = false) UUID fulfillmentId,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID assignedPersonnelMembershipId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                ALLOWED_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Deliveries retrieved successfully",
                deliveryService.listDeliveries(
                        principal, salesOrderId, fulfillmentId, warehouseId, assignedPersonnelMembershipId, status, search, pageable
                )
        ));
    }

    @GetMapping("/{deliveryId}")
    @PreAuthorize("@authz.hasAnyCompanyPermission('DELIVERY_VIEW', 'DELIVERY_MANAGE', 'DELIVERY_ASSIGNED_UPDATE')")
    @Operation(summary = "Get delivery details including assignment history, attempts, proof of delivery, and status history")
    public ResponseEntity<ApiResponse<DeliveryDetailView>> getDelivery(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID deliveryId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Delivery retrieved successfully",
                deliveryService.getDelivery(principal, deliveryId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('DELIVERY_MANAGE')")
    @Operation(summary = "Create a shipment/delivery from a dispatched fulfillment")
    public ResponseEntity<ApiResponse<DeliveryDetailView>> createDelivery(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateDeliveryRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        CreateDeliveryCommand command = new CreateDeliveryCommand(
                request.fulfillmentId(),
                request.salesOrderId(),
                request.deliveryNumber(),
                request.trackingNumber(),
                request.deliveryAddressSnapshot(),
                request.scheduledAt(),
                request.deliveryPersonnelMembershipId(),
                request.notes()
        );
        IdempotencyResult<DeliveryDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "DELIVERY_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                DeliveryDetailView.class,
                () -> deliveryService.createDelivery(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Delivery created successfully", result.payload()));
    }

    @PostMapping("/{deliveryId}/assign")
    @PreAuthorize("@authz.hasCompanyPermission('DELIVERY_MANAGE')")
    @Operation(summary = "Assign or reassign eligible delivery personnel to a shipment")
    public ResponseEntity<ApiResponse<DeliveryDetailView>> assignDelivery(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID deliveryId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody AssignDeliveryRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        AssignDeliveryCommand command = new AssignDeliveryCommand(
                request.deliveryPersonnelMembershipId(),
                request.scheduledAt(),
                request.notes()
        );
        IdempotencyResult<DeliveryDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "DELIVERY_ASSIGN",
                idempotencyKey,
                Map.of("deliveryId", deliveryId, "payload", command),
                HttpStatus.OK.value(),
                DeliveryDetailView.class,
                () -> deliveryService.assignDelivery(principal, deliveryId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Delivery personnel assigned successfully", result.payload()));
    }

    @PostMapping("/{deliveryId}/start")
    @PreAuthorize("@authz.hasAnyCompanyPermission('DELIVERY_MANAGE', 'DELIVERY_ASSIGNED_UPDATE')")
    @Operation(summary = "Update assigned delivery transit state (READY_FOR_DELIVERY, IN_TRANSIT, OUT_FOR_DELIVERY)")
    public ResponseEntity<ApiResponse<DeliveryDetailView>> startDelivery(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID deliveryId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) StartDeliveryRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        StartDeliveryCommand command = request != null
                ? new StartDeliveryCommand(request.targetStatus(), request.notes())
                : new StartDeliveryCommand(null, null);
        IdempotencyResult<DeliveryDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "DELIVERY_START",
                idempotencyKey,
                Map.of("deliveryId", deliveryId, "payload", command),
                HttpStatus.OK.value(),
                DeliveryDetailView.class,
                () -> deliveryService.startDelivery(principal, deliveryId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Delivery transit started successfully", result.payload()));
    }

    @PostMapping("/{deliveryId}/attempts")
    @PreAuthorize("@authz.hasAnyCompanyPermission('DELIVERY_MANAGE', 'DELIVERY_ASSIGNED_UPDATE')")
    @Operation(summary = "Record a delivery attempt and failure reason without altering inventory or cancelling the order")
    public ResponseEntity<ApiResponse<DeliveryDetailView>> recordAttempt(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID deliveryId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody RecordAttemptRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        RecordAttemptCommand command = new RecordAttemptCommand(
                request.attemptStatus(),
                request.failureReason(),
                request.notes(),
                request.nextAttemptAt(),
                request.markAsFailed()
        );
        IdempotencyResult<DeliveryDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "DELIVERY_ATTEMPT",
                idempotencyKey,
                Map.of("deliveryId", deliveryId, "payload", command),
                HttpStatus.OK.value(),
                DeliveryDetailView.class,
                () -> deliveryService.recordAttempt(principal, deliveryId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Delivery attempt recorded successfully", result.payload()));
    }

    @PostMapping("/{deliveryId}/complete")
    @PreAuthorize("@authz.hasAnyCompanyPermission('DELIVERY_MANAGE', 'DELIVERY_ASSIGNED_UPDATE')")
    @Operation(summary = "Confirm delivery completion with Proof of Delivery and update order progress without deducting stock")
    public ResponseEntity<ApiResponse<DeliveryDetailView>> completeDelivery(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID deliveryId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CompleteDeliveryRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        CompleteDeliveryCommand command = new CompleteDeliveryCommand(
                request.receivedByName(),
                request.signatureReference(),
                request.photoReference(),
                request.confirmationNotes()
        );
        IdempotencyResult<DeliveryDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "DELIVERY_COMPLETE",
                idempotencyKey,
                Map.of("deliveryId", deliveryId, "payload", command),
                HttpStatus.OK.value(),
                DeliveryDetailView.class,
                () -> deliveryService.completeDelivery(principal, deliveryId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Delivery completed successfully", result.payload()));
    }

    @PostMapping("/{deliveryId}/fail")
    @PreAuthorize("@authz.hasAnyCompanyPermission('DELIVERY_MANAGE', 'DELIVERY_ASSIGNED_UPDATE')")
    @Operation(summary = "Mark a delivery as FAILED or RETURNED_TO_SENDER with mandatory reason")
    public ResponseEntity<ApiResponse<DeliveryDetailView>> failDelivery(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID deliveryId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody FailDeliveryRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        FailDeliveryCommand command = new FailDeliveryCommand(
                request.failureReason(),
                request.returnedToSender(),
                request.notes()
        );
        IdempotencyResult<DeliveryDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "DELIVERY_FAIL",
                idempotencyKey,
                Map.of("deliveryId", deliveryId, "payload", command),
                HttpStatus.OK.value(),
                DeliveryDetailView.class,
                () -> deliveryService.failDelivery(principal, deliveryId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Delivery failure recorded successfully", result.payload()));
    }

    public record CreateDeliveryRequest(
            @NotNull UUID fulfillmentId,
            UUID salesOrderId,
            String deliveryNumber,
            String trackingNumber,
            String deliveryAddressSnapshot,
            Instant scheduledAt,
            UUID deliveryPersonnelMembershipId,
            String notes
    ) {
    }

    public record AssignDeliveryRequest(
            @NotNull UUID deliveryPersonnelMembershipId,
            Instant scheduledAt,
            String notes
    ) {
    }

    public record StartDeliveryRequest(
            String targetStatus,
            String notes
    ) {
    }

    public record RecordAttemptRequest(
            String attemptStatus,
            @NotBlank String failureReason,
            String notes,
            Instant nextAttemptAt,
            Boolean markAsFailed
    ) {
    }

    public record CompleteDeliveryRequest(
            @NotBlank String receivedByName,
            String signatureReference,
            String photoReference,
            String confirmationNotes
    ) {
    }

    public record FailDeliveryRequest(
            @NotBlank String failureReason,
            Boolean returnedToSender,
            String notes
    ) {
    }
}

