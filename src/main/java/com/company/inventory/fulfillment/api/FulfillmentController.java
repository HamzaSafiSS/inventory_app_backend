package com.company.inventory.fulfillment.api;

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
import com.company.inventory.fulfillment.application.FulfillmentService;
import com.company.inventory.fulfillment.application.FulfillmentService.CompletePickingCommand;
import com.company.inventory.fulfillment.application.FulfillmentService.CompletePickingItemCommand;
import com.company.inventory.fulfillment.application.FulfillmentService.CreateFulfillmentCommand;
import com.company.inventory.fulfillment.application.FulfillmentService.DispatchFulfillmentCommand;
import com.company.inventory.fulfillment.application.FulfillmentService.FulfillmentAllocationItemCommand;
import com.company.inventory.fulfillment.application.FulfillmentService.FulfillmentDetailView;
import com.company.inventory.fulfillment.application.FulfillmentService.FulfillmentView;
import com.company.inventory.fulfillment.application.FulfillmentService.OrderFulfillmentProgressView;
import com.company.inventory.fulfillment.application.FulfillmentService.PackFulfillmentCommand;
import com.company.inventory.fulfillment.application.FulfillmentService.PackItemCommand;
import com.company.inventory.fulfillment.application.FulfillmentService.PrepareDispatchCommand;
import com.company.inventory.fulfillment.application.FulfillmentService.StartPickingCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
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

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.FULFILLMENTS_BASE)
@Tag(name = "Fulfillments", description = "Order fulfillment, warehouse picking, packing, dispatch preparation, and atomic inventory dispatch")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class FulfillmentController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "fulfillmentNumber", "fulfillmentNumber",
            "status", "status",
            "createdAt", "createdAt",
            "dispatchedAt", "dispatchedAt"
    );

    private final FulfillmentService fulfillmentService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public FulfillmentController(
            FulfillmentService fulfillmentService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.fulfillmentService = fulfillmentService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasAnyCompanyPermission('FULFILLMENT_MANAGE', 'ORDER_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List fulfillments within authorized company and warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<FulfillmentView>>> listFulfillments(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID salesOrderId,
            @RequestParam(required = false) UUID warehouseId,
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
                "Fulfillments retrieved successfully",
                fulfillmentService.listFulfillments(principal, salesOrderId, warehouseId, status, search, pageable)
        ));
    }

    @GetMapping("/{fulfillmentId}")
    @PreAuthorize("@authz.hasAnyCompanyPermission('FULFILLMENT_MANAGE', 'ORDER_VIEW')")
    @Operation(summary = "Get fulfillment detail including picking task, packing records, dispatch record, and status history")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> getFulfillment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID fulfillmentId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Fulfillment retrieved successfully",
                fulfillmentService.getFulfillment(principal, fulfillmentId)
        ));
    }

    @GetMapping("/orders/{orderId}/progress")
    @PreAuthorize("@authz.hasAnyCompanyPermission('FULFILLMENT_MANAGE', 'ORDER_VIEW')")
    @Operation(summary = "Get per-item and order-level fulfillment progress for a sales order")
    public ResponseEntity<ApiResponse<OrderFulfillmentProgressView>> getOrderFulfillmentProgress(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Order fulfillment progress retrieved successfully",
                fulfillmentService.getOrderFulfillmentProgress(principal, orderId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('FULFILLMENT_MANAGE') and (#request.warehouseId() == null or @authz.canAccessWarehouse(#request.warehouseId()))")
    @Operation(summary = "Create a fulfillment and picking task for a confirmed order warehouse allocation")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> createFulfillment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateFulfillmentRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        CreateFulfillmentCommand command = new CreateFulfillmentCommand(
                request.salesOrderId(),
                request.warehouseId(),
                request.fulfillmentNumber(),
                request.assignedToUserId(),
                request.notes(),
                request.items() != null
                        ? request.items().stream()
                        .map(i -> new FulfillmentAllocationItemCommand(i.orderItemId(), i.quantity(), i.binLocation()))
                        .toList()
                        : null
        );
        IdempotencyResult<FulfillmentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "FULFILLMENT_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                FulfillmentDetailView.class,
                () -> fulfillmentService.createFulfillment(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Fulfillment created successfully", result.payload()));
    }

    @PostMapping("/{fulfillmentId}/start-picking")
    @PreAuthorize("@authz.hasCompanyPermission('FULFILLMENT_MANAGE')")
    @Operation(summary = "Transition fulfillment to PICKING and start its picking task")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> startPicking(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID fulfillmentId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) StartPickingRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        StartPickingCommand command = request != null
                ? new StartPickingCommand(request.assignedToUserId(), request.notes())
                : new StartPickingCommand(null, null);
        IdempotencyResult<FulfillmentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "FULFILLMENT_START_PICKING",
                idempotencyKey,
                Map.of("fulfillmentId", fulfillmentId, "payload", command),
                HttpStatus.OK.value(),
                FulfillmentDetailView.class,
                () -> fulfillmentService.startPicking(principal, fulfillmentId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Picking started successfully", result.payload()));
    }

    @PostMapping("/{fulfillmentId}/complete-picking")
    @PreAuthorize("@authz.hasCompanyPermission('FULFILLMENT_MANAGE')")
    @Operation(summary = "Complete picking with picked quantities, shortages, and serial/batch tracking without deducting stock")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> completePicking(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID fulfillmentId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CompletePickingRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        CompletePickingCommand command = new CompletePickingCommand(
                request.verifiedByUserId(),
                request.notes(),
                request.items().stream()
                        .map(i -> new CompletePickingItemCommand(
                                i.pickingTaskItemId(),
                                i.orderItemId(),
                                i.pickedQuantity(),
                                i.shortageQuantity(),
                                i.pickedBatchId(),
                                i.pickedBatchNumber(),
                                i.pickedSerials(),
                                i.discrepancyReason(),
                                i.binLocation()
                        ))
                        .toList()
        );
        IdempotencyResult<FulfillmentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "FULFILLMENT_COMPLETE_PICKING",
                idempotencyKey,
                Map.of("fulfillmentId", fulfillmentId, "payload", command),
                HttpStatus.OK.value(),
                FulfillmentDetailView.class,
                () -> fulfillmentService.completePicking(principal, fulfillmentId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Picking completed successfully", result.payload()));
    }

    @PostMapping("/{fulfillmentId}/pack")
    @PreAuthorize("@authz.hasCompanyPermission('FULFILLMENT_MANAGE')")
    @Operation(summary = "Record packing details and packed quantities without deducting inventory")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> packFulfillment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID fulfillmentId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) PackFulfillmentRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        PackFulfillmentCommand command = request != null
                ? new PackFulfillmentCommand(
                        request.packageReference(),
                        request.packageDescription(),
                        request.packageWeight(),
                        request.weightUnit(),
                        request.verifiedByUserId(),
                        request.completed(),
                        request.discrepancyNotes(),
                        request.items() != null
                                ? request.items().stream()
                                .map(i -> new PackItemCommand(i.pickingTaskItemId(), i.packedQuantity()))
                                .toList()
                                : null
                )
                : new PackFulfillmentCommand(null, null, null, null, null, Boolean.TRUE, null, null);
        IdempotencyResult<FulfillmentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "FULFILLMENT_PACK",
                idempotencyKey,
                Map.of("fulfillmentId", fulfillmentId, "payload", command),
                HttpStatus.OK.value(),
                FulfillmentDetailView.class,
                () -> fulfillmentService.packFulfillment(principal, fulfillmentId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Fulfillment packed successfully", result.payload()));
    }

    @PostMapping("/{fulfillmentId}/prepare-dispatch")
    @PreAuthorize("@authz.hasCompanyPermission('FULFILLMENT_MANAGE')")
    @Operation(summary = "Verify packed fulfillment readiness and transition to READY_FOR_DISPATCH")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> prepareDispatch(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID fulfillmentId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) PrepareDispatchRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        PrepareDispatchCommand command = new PrepareDispatchCommand(request != null ? request.notes() : null);
        IdempotencyResult<FulfillmentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "FULFILLMENT_PREPARE_DISPATCH",
                idempotencyKey,
                Map.of("fulfillmentId", fulfillmentId, "payload", command),
                HttpStatus.OK.value(),
                FulfillmentDetailView.class,
                () -> fulfillmentService.prepareDispatch(principal, fulfillmentId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Fulfillment prepared for dispatch", result.payload()));
    }

    @PostMapping("/{fulfillmentId}/dispatch")
    @PreAuthorize("@authz.hasCompanyPermission('FULFILLMENT_MANAGE')")
    @Operation(summary = "Atomically dispatch fulfillment, deduct reserved stock, consume FIFO layers, and update order progress")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> dispatchFulfillment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID fulfillmentId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) DispatchFulfillmentRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        DispatchFulfillmentCommand command = request != null
                ? new DispatchFulfillmentCommand(request.dispatchNumber(), request.carrierReference(), request.notes())
                : new DispatchFulfillmentCommand(null, null, null);
        IdempotencyResult<FulfillmentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "FULFILLMENT_DISPATCH",
                idempotencyKey,
                Map.of("fulfillmentId", fulfillmentId, "payload", command),
                HttpStatus.OK.value(),
                FulfillmentDetailView.class,
                () -> fulfillmentService.dispatchFulfillment(principal, fulfillmentId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Fulfillment dispatched successfully", result.payload()));
    }

    @PostMapping("/{fulfillmentId}/fail")
    @PreAuthorize("@authz.hasCompanyPermission('FULFILLMENT_MANAGE')")
    @Operation(summary = "Mark a pre-dispatch fulfillment as FAILED with reason")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> failFulfillment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID fulfillmentId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody ReasonRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        Map<String, Object> hashInput = new LinkedHashMap<>();
        hashInput.put("fulfillmentId", fulfillmentId);
        hashInput.put("reason", request.reason());
        IdempotencyResult<FulfillmentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "FULFILLMENT_FAIL",
                idempotencyKey,
                hashInput,
                HttpStatus.OK.value(),
                FulfillmentDetailView.class,
                () -> fulfillmentService.failFulfillment(principal, fulfillmentId, request.reason(), ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Fulfillment marked as failed", result.payload()));
    }

    @PostMapping("/{fulfillmentId}/cancel")
    @PreAuthorize("@authz.hasCompanyPermission('FULFILLMENT_MANAGE')")
    @Operation(summary = "Cancel a pre-dispatch fulfillment with reason")
    public ResponseEntity<ApiResponse<FulfillmentDetailView>> cancelFulfillment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID fulfillmentId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody ReasonRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        Map<String, Object> hashInput = new LinkedHashMap<>();
        hashInput.put("fulfillmentId", fulfillmentId);
        hashInput.put("reason", request.reason());
        IdempotencyResult<FulfillmentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "FULFILLMENT_CANCEL",
                idempotencyKey,
                hashInput,
                HttpStatus.OK.value(),
                FulfillmentDetailView.class,
                () -> fulfillmentService.cancelFulfillment(principal, fulfillmentId, request.reason(), ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Fulfillment cancelled", result.payload()));
    }

    public record CreateFulfillmentItemRequest(
            @NotNull UUID orderItemId,
            @NotNull @DecimalMin("0.0001") BigDecimal quantity,
            String binLocation
    ) {
    }

    public record CreateFulfillmentRequest(
            @NotNull UUID salesOrderId,
            @NotNull UUID warehouseId,
            String fulfillmentNumber,
            UUID assignedToUserId,
            String notes,
            @Valid List<CreateFulfillmentItemRequest> items
    ) {
    }

    public record StartPickingRequest(
            UUID assignedToUserId,
            String notes
    ) {
    }

    public record CompletePickingItemRequest(
            UUID pickingTaskItemId,
            UUID orderItemId,
            @NotNull @DecimalMin("0") BigDecimal pickedQuantity,
            @DecimalMin("0") BigDecimal shortageQuantity,
            UUID pickedBatchId,
            String pickedBatchNumber,
            List<String> pickedSerials,
            String discrepancyReason,
            String binLocation
    ) {
    }

    public record CompletePickingRequest(
            UUID verifiedByUserId,
            String notes,
            @NotEmpty @Valid List<CompletePickingItemRequest> items
    ) {
    }

    public record PackItemRequest(
            @NotNull UUID pickingTaskItemId,
            @NotNull @DecimalMin("0") BigDecimal packedQuantity
    ) {
    }

    public record PackFulfillmentRequest(
            String packageReference,
            String packageDescription,
            @DecimalMin("0") BigDecimal packageWeight,
            String weightUnit,
            UUID verifiedByUserId,
            Boolean completed,
            String discrepancyNotes,
            @Valid List<PackItemRequest> items
    ) {
    }

    public record PrepareDispatchRequest(
            String notes
    ) {
    }

    public record DispatchFulfillmentRequest(
            String dispatchNumber,
            String carrierReference,
            String notes
    ) {
    }

    public record ReasonRequest(
            @NotBlank String reason
    ) {
    }
}

