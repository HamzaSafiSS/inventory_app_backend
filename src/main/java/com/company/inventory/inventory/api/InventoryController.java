package com.company.inventory.inventory.api;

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
import com.company.inventory.inventory.application.InventoryOperationsPort.AvailabilityView;
import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationView;
import com.company.inventory.inventory.application.InventoryService;
import com.company.inventory.inventory.application.InventoryService.CompleteStockCountCommand;
import com.company.inventory.inventory.application.InventoryService.CreateAdjustmentCommand;
import com.company.inventory.inventory.application.InventoryService.CreateReservationApiCommand;
import com.company.inventory.inventory.application.InventoryService.CreateStockCountCommand;
import com.company.inventory.inventory.application.InventoryService.InventoryBalanceView;
import com.company.inventory.inventory.application.InventoryService.InventoryBatchView;
import com.company.inventory.inventory.application.InventoryService.InventorySerialItemView;
import com.company.inventory.inventory.application.InventoryService.ReceiveStockApiCommand;
import com.company.inventory.inventory.application.InventoryService.StockAdjustmentView;
import com.company.inventory.inventory.application.InventoryService.StockCountView;
import com.company.inventory.inventory.application.MovementFilterCriteria;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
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

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.INVENTORY_BASE)
@Tag(name = "Inventory Management", description = "Stock balances, availability, tracking, ledger movements, reservations, adjustments, and counts")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class InventoryController {

    private static final Map<String, String> BALANCE_SORT_FIELDS = Map.of(
            "onHandQuantity", "onHandQuantity",
            "reservedQuantity", "reservedQuantity",
            "updatedAt", "updatedAt"
    );

    private static final Map<String, String> BATCH_SORT_FIELDS = Map.of(
            "batchNumber", "batchNumber",
            "expiryDate", "expiryDate",
            "onHandQuantity", "onHandQuantity",
            "status", "status"
    );

    private static final Map<String, String> SERIAL_SORT_FIELDS = Map.of(
            "serialNumber", "serialNumber",
            "status", "status",
            "createdAt", "createdAt"
    );

    private static final Map<String, String> MOVEMENT_SORT_FIELDS = Map.of(
            "occurredAt", "occurredAt",
            "movementType", "movementType",
            "quantity", "quantity"
    );

    private static final Map<String, String> RESERVATION_SORT_FIELDS = Map.of(
            "createdAt", "createdAt",
            "expiresAt", "expiresAt",
            "status", "status"
    );

    private static final Map<String, String> ADJUSTMENT_SORT_FIELDS = Map.of(
            "adjustedAt", "adjustedAt",
            "adjustmentType", "adjustmentType",
            "quantity", "quantity"
    );

    private static final Map<String, String> COUNT_SORT_FIELDS = Map.of(
            "createdAt", "createdAt",
            "completedAt", "completedAt",
            "countNumber", "countNumber",
            "status", "status"
    );

    private final InventoryService inventoryService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public InventoryController(
            InventoryService inventoryService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.inventoryService = inventoryService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping("/balances")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List stock balances within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<InventoryBalanceView>>> listBalances(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID productVariantId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                BALANCE_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "updatedAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Inventory balances retrieved successfully",
                inventoryService.listBalances(principal, warehouseId, productVariantId, pageable)
        ));
    }

    @GetMapping("/balances/{warehouseId}/{productVariantId}")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and @authz.canAccessWarehouse(#warehouseId)")
    @Operation(summary = "Get stock balance for a warehouse and variant")
    public ResponseEntity<ApiResponse<InventoryBalanceView>> getBalance(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID warehouseId,
            @PathVariable UUID productVariantId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Inventory balance retrieved successfully",
                inventoryService.getBalance(principal, warehouseId, productVariantId)
        ));
    }

    @GetMapping("/availability")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and @authz.canAccessWarehouse(#warehouseId)")
    @Operation(summary = "Calculate available stock excluding reserved, damaged, quarantined, and expired quantities")
    public ResponseEntity<ApiResponse<AvailabilityView>> getAvailability(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam UUID warehouseId,
            @RequestParam UUID productVariantId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Stock availability calculated successfully",
                inventoryService.getAvailability(principal, warehouseId, productVariantId)
        ));
    }

    @GetMapping("/batches")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List batch and expiry tracking records within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<InventoryBatchView>>> listBatches(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID productVariantId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                BATCH_SORT_FIELDS,
                Sort.by(Sort.Direction.ASC, "expiryDate")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Inventory batches retrieved successfully",
                inventoryService.listBatches(principal, warehouseId, productVariantId, status, pageable)
        ));
    }

    @GetMapping("/serials")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List serial-tracked inventory items within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<InventorySerialItemView>>> listSerialItems(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID productVariantId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                SERIAL_SORT_FIELDS,
                Sort.by(Sort.Direction.ASC, "serialNumber")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Serial items retrieved successfully",
                inventoryService.listSerialItems(principal, warehouseId, productVariantId, status, pageable)
        ));
    }

    @GetMapping("/movements")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and (#criteria?.warehouseId == null or @authz.canAccessWarehouse(#criteria.warehouseId))")
    @Operation(summary = "Query append-only inventory movement ledger")
    public ResponseEntity<ApiResponse<PagedResponse<MovementView>>> listMovements(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            MovementFilterCriteria criteria,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                MOVEMENT_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "occurredAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Inventory movements retrieved successfully",
                inventoryService.listMovements(
                        principal,
                        criteria != null ? criteria : new MovementFilterCriteria(),
                        pageable
                )
        ));
    }

    @PostMapping("/receipts")
    @PreAuthorize("@authz.hasAnyCompanyPermission('INVENTORY_ADJUST', 'GOODS_RECEIPT_CREATE') and @authz.canAccessWarehouse(#command.warehouseId())")
    @Operation(summary = "Receive stock into a warehouse with FIFO cost layer and tracking creation")
    public ResponseEntity<ApiResponse<MovementView>> receiveStock(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody ReceiveStockApiCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<MovementView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "INVENTORY_RECEIVE_STOCK",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                MovementView.class,
                () -> inventoryService.receiveStock(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Stock received successfully", result.payload()));
    }

    @GetMapping("/reservations")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List stock reservations within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<ReservationView>>> listReservations(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                RESERVATION_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Stock reservations retrieved successfully",
                inventoryService.listReservations(principal, warehouseId, status, pageable)
        ));
    }

    @GetMapping("/reservations/{reservationId}")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW')")
    @Operation(summary = "Retrieve a stock reservation by identifier")
    public ResponseEntity<ApiResponse<ReservationView>> getReservation(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID reservationId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Stock reservation retrieved successfully",
                inventoryService.getReservation(principal, reservationId)
        ));
    }

    @PostMapping("/reservations")
    @PreAuthorize("@authz.hasAnyCompanyPermission('ORDER_CONFIRM', 'INVENTORY_ADJUST')")
    @Operation(summary = "Atomically reserve full requested stock quantities across one or more lines")
    public ResponseEntity<ApiResponse<ReservationView>> createReservation(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateReservationApiCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<ReservationView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "INVENTORY_RESERVE_STOCK",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                ReservationView.class,
                () -> inventoryService.createReservation(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Stock reserved successfully", result.payload()));
    }

    @PostMapping("/reservations/{reservationId}/release")
    @PreAuthorize("@authz.hasAnyCompanyPermission('ORDER_CANCEL', 'ORDER_CONFIRM', 'INVENTORY_ADJUST')")
    @Operation(summary = "Release an active stock reservation")
    public ResponseEntity<ApiResponse<ReservationView>> releaseReservation(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID reservationId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) ReleaseReservationRequest body,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        String reason = body != null ? body.reason() : null;
        IdempotencyResult<ReservationView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "INVENTORY_RELEASE_RESERVATION:" + reservationId,
                idempotencyKey,
                Map.of("reservationId", reservationId, "reason", reason != null ? reason : ""),
                HttpStatus.OK.value(),
                ReservationView.class,
                () -> inventoryService.releaseReservation(principal, reservationId, reason, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Stock reservation released successfully", result.payload()));
    }

    @PostMapping("/reservations/expire-stale")
    @PreAuthorize("@authz.hasAnyCompanyPermission('ORDER_CONFIRM', 'INVENTORY_ADJUST')")
    @Operation(summary = "Expire and release timed reservations whose expiry timestamp has passed")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> expireStaleReservations(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            HttpServletRequest request
    ) {
        int expiredCount = inventoryService.expireStaleReservations(principal, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.ok(ApiResponse.ok(
                "Expired reservations processed successfully",
                Map.of("expiredCount", expiredCount)
        ));
    }

    @GetMapping("/adjustments")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List stock adjustments within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<StockAdjustmentView>>> listAdjustments(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID productVariantId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                ADJUSTMENT_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "adjustedAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Stock adjustments retrieved successfully",
                inventoryService.listAdjustments(principal, warehouseId, productVariantId, pageable)
        ));
    }

    @PostMapping("/adjustments")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_ADJUST') and @authz.canAccessWarehouse(#command.warehouseId())")
    @Operation(summary = "Record an authorized stock adjustment or damage/quarantine status change")
    public ResponseEntity<ApiResponse<StockAdjustmentView>> createAdjustment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateAdjustmentCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<StockAdjustmentView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "INVENTORY_CREATE_ADJUSTMENT",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                StockAdjustmentView.class,
                () -> inventoryService.createAdjustment(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Stock adjustment recorded successfully", result.payload()));
    }

    @GetMapping("/counts")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List physical stock counts within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<StockCountView>>> listStockCounts(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                COUNT_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "createdAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Stock counts retrieved successfully",
                inventoryService.listStockCounts(principal, warehouseId, status, pageable)
        ));
    }

    @PostMapping("/counts")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_COUNT') and @authz.canAccessWarehouse(#command.warehouseId())")
    @Operation(summary = "Start a physical stock count session with expected system quantity snapshot")
    public ResponseEntity<ApiResponse<StockCountView>> createStockCount(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody CreateStockCountCommand command,
            HttpServletRequest request
    ) {
        StockCountView created = inventoryService.createStockCount(
                principal, command, HttpRequestMetadata.clientIp(request)
        );
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok("Stock count created successfully", created));
    }

    @GetMapping("/counts/{stockCountId}")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW')")
    @Operation(summary = "Retrieve a stock count session and line items")
    public ResponseEntity<ApiResponse<StockCountView>> getStockCount(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID stockCountId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Stock count retrieved successfully",
                inventoryService.getStockCount(principal, stockCountId)
        ));
    }

    @PostMapping("/counts/{stockCountId}/complete")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_COUNT')")
    @Operation(summary = "Complete a stock count, record discrepancies, and optionally apply variance adjustments")
    public ResponseEntity<ApiResponse<StockCountView>> completeStockCount(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID stockCountId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CompleteStockCountCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<StockCountView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "INVENTORY_COMPLETE_COUNT:" + stockCountId,
                idempotencyKey,
                command,
                HttpStatus.OK.value(),
                StockCountView.class,
                () -> inventoryService.completeStockCount(principal, stockCountId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Stock count completed successfully", result.payload()));
    }

    public record ReleaseReservationRequest(@Size(max = 1000) String reason) {
    }
}

