package com.company.inventory.order.api;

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
import com.company.inventory.order.application.SalesOrderService;
import com.company.inventory.order.application.SalesOrderService.AllocationSuggestionView;
import com.company.inventory.order.application.SalesOrderService.CreateSalesOrderCommand;
import com.company.inventory.order.application.SalesOrderService.OrderActionNoteCommand;
import com.company.inventory.order.application.SalesOrderService.SalesOrderDetailView;
import com.company.inventory.order.application.SalesOrderService.SalesOrderView;
import com.company.inventory.order.application.SalesOrderService.SuggestAllocationCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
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
@RequestMapping(ApiPaths.ORDERS_BASE)
@Tag(name = "Sales Orders", description = "Order creation, pricing snapshots, warehouse allocation, atomic reservation confirmation, and cancellation")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class SalesOrderController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "orderNumber", "orderNumber",
            "status", "status",
            "totalPayableAmount", "totalPayableAmount",
            "createdAt", "createdAt"
    );

    private final SalesOrderService salesOrderService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public SalesOrderController(
            SalesOrderService salesOrderService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.salesOrderService = salesOrderService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('ORDER_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List sales orders within authorized company and warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<SalesOrderView>>> listOrders(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String orderSource,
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
                "Sales orders retrieved successfully",
                salesOrderService.listOrders(principal, customerId, warehouseId, status, orderSource, search, pageable)
        ));
    }

    @GetMapping("/{orderId}")
    @PreAuthorize("@authz.hasCompanyPermission('ORDER_VIEW')")
    @Operation(summary = "Get detailed sales order with items, financial snapshots, and status history")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> getOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Sales order retrieved successfully",
                salesOrderService.getOrder(principal, orderId)
        ));
    }

    @PostMapping("/allocation-suggestions")
    @PreAuthorize("@authz.hasAnyCompanyPermission('ORDER_CREATE', 'ORDER_VIEW')")
    @Operation(summary = "Suggest warehouse allocations across active warehouses based on live available stock")
    public ResponseEntity<ApiResponse<AllocationSuggestionView>> suggestWarehouseAllocation(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @Valid @RequestBody SuggestAllocationCommand command
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Warehouse allocation suggestions generated successfully",
                salesOrderService.suggestWarehouseAllocation(principal, command)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('ORDER_CREATE') and (#command.primaryWarehouseId() == null or @authz.canAccessWarehouse(#command.primaryWarehouseId()))")
    @Operation(summary = "Create a sales order from staff, cashier, or external integration")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> createOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateSalesOrderCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<SalesOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "SALES_ORDER_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                SalesOrderDetailView.class,
                () -> salesOrderService.createOrder(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Sales order created successfully", result.payload()));
    }

    @PostMapping("/{orderId}/submit")
    @PreAuthorize("@authz.hasCompanyPermission('ORDER_CREATE')")
    @Operation(summary = "Submit a draft sales order to pending confirmation")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> submitOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) OrderActionNoteCommand body,
            HttpServletRequest request
    ) {
        String notes = body != null ? body.notes() : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<SalesOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "SALES_ORDER_SUBMIT",
                idempotencyKey,
                Map.of("orderId", orderId, "notes", notes != null ? notes : ""),
                HttpStatus.OK.value(),
                SalesOrderDetailView.class,
                () -> salesOrderService.submitOrder(principal, orderId, notes, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Sales order submitted successfully", result.payload()));
    }

    @PostMapping("/{orderId}/confirm")
    @PreAuthorize("@authz.hasCompanyPermission('ORDER_CONFIRM')")
    @Operation(summary = "Atomically reserve full requested quantities across warehouses and confirm the sales order")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> confirmOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) OrderActionNoteCommand body,
            HttpServletRequest request
    ) {
        String notes = body != null ? body.notes() : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<SalesOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "SALES_ORDER_CONFIRM",
                idempotencyKey,
                Map.of("orderId", orderId, "notes", notes != null ? notes : ""),
                HttpStatus.OK.value(),
                SalesOrderDetailView.class,
                () -> salesOrderService.confirmOrder(principal, orderId, notes, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Sales order confirmed successfully", result.payload()));
    }

    @PostMapping("/{orderId}/cancel")
    @PreAuthorize("@authz.hasCompanyPermission('ORDER_CANCEL')")
    @Operation(summary = "Cancel a pre-dispatch sales order and release any active stock reservation")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> cancelOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) OrderActionNoteCommand body,
            HttpServletRequest request
    ) {
        String reason = body != null ? (body.reason() != null ? body.reason() : body.notes()) : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<SalesOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "SALES_ORDER_CANCEL",
                idempotencyKey,
                Map.of("orderId", orderId, "reason", reason != null ? reason : ""),
                HttpStatus.OK.value(),
                SalesOrderDetailView.class,
                () -> salesOrderService.cancelOrder(principal, orderId, reason, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Sales order cancelled successfully", result.payload()));
    }

    @PostMapping("/expire-stale")
    @PreAuthorize("@authz.hasCompanyPermission('ORDER_CONFIRM')")
    @Operation(summary = "Expire timed-out online/auto-expiring order reservations and mark matching orders EXPIRED")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> expireStaleOrders(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            HttpServletRequest request
    ) {
        int expiredCount = salesOrderService.expireStaleOnlineOrders(principal, HttpRequestMetadata.clientIp(request));
        return ResponseEntity.ok(ApiResponse.ok(
                "Stale online order reservations expired",
                Map.of("expiredCount", expiredCount)
        ));
    }
}

