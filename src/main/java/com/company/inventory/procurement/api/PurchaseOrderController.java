package com.company.inventory.procurement.api;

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
import com.company.inventory.procurement.application.GoodsReceiptService;
import com.company.inventory.procurement.application.GoodsReceiptService.CreateGoodsReceiptCommand;
import com.company.inventory.procurement.application.GoodsReceiptService.GoodsReceiptLineCommand;
import com.company.inventory.procurement.application.GoodsReceiptService.GoodsReceiptView;
import com.company.inventory.procurement.application.PurchaseOrderService;
import com.company.inventory.procurement.application.PurchaseOrderService.CreatePurchaseOrderCommand;
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderDetailView;
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderTrackingView;
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderView;
import com.company.inventory.procurement.application.PurchaseOrderService.UpdatePurchaseOrderCommand;
import com.company.inventory.procurement.application.PurchaseRequestService.DecisionNoteCommand;
import com.company.inventory.procurement.application.PurchaseRequestService.RejectDecisionCommand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.PURCHASE_ORDERS_BASE)
@Tag(name = "Purchase Orders", description = "Supplier purchase orders, approval lifecycle, tracking, and receiving entry point")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class PurchaseOrderController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "poNumber", "poNumber",
            "status", "status",
            "totalAmount", "totalAmount",
            "expectedDeliveryDate", "expectedDeliveryDate",
            "createdAt", "createdAt"
    );

    private final PurchaseOrderService purchaseOrderService;
    private final GoodsReceiptService goodsReceiptService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public PurchaseOrderController(
            PurchaseOrderService purchaseOrderService,
            GoodsReceiptService goodsReceiptService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.purchaseOrderService = purchaseOrderService;
        this.goodsReceiptService = goodsReceiptService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List purchase orders within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<PurchaseOrderView>>> listOrders(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID supplierId,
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
                "Purchase orders retrieved successfully",
                purchaseOrderService.listOrders(principal, supplierId, warehouseId, status, search, pageable)
        ));
    }

    @GetMapping("/{purchaseOrderId}")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_VIEW')")
    @Operation(summary = "Get detailed purchase order including line items, approval history, and receipts")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailView>> getOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Purchase order retrieved successfully",
                purchaseOrderService.getOrder(principal, purchaseOrderId)
        ));
    }

    @GetMapping("/{purchaseOrderId}/tracking")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_VIEW')")
    @Operation(summary = "Track ordered, received, outstanding, rejected, and short-delivered quantities on a purchase order")
    public ResponseEntity<ApiResponse<PurchaseOrderTrackingView>> getOrderTracking(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Purchase order tracking retrieved successfully",
                purchaseOrderService.getOrderTracking(principal, purchaseOrderId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_CREATE') and @authz.canAccessWarehouse(#command.warehouseId())")
    @Operation(summary = "Create a draft purchase order without changing inventory")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailView>> createOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreatePurchaseOrderCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_ORDER_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                PurchaseOrderDetailView.class,
                () -> purchaseOrderService.createOrder(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase order created successfully", result.payload()));
    }

    @PatchMapping("/{purchaseOrderId}")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_CREATE')")
    @Operation(summary = "Update a draft purchase order")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailView>> updateOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId,
            @Valid @RequestBody UpdatePurchaseOrderCommand command,
            HttpServletRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Purchase order updated successfully",
                purchaseOrderService.updateOrder(principal, purchaseOrderId, command, HttpRequestMetadata.clientIp(request))
        ));
    }

    @PostMapping("/{purchaseOrderId}/submit")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_CREATE')")
    @Operation(summary = "Submit a draft purchase order for approval or auto-approval under company policy")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailView>> submitOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) DecisionNoteCommand body,
            HttpServletRequest request
    ) {
        String notes = body != null ? body.notes() : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_ORDER_SUBMIT",
                idempotencyKey,
                Map.of("purchaseOrderId", purchaseOrderId, "notes", notes != null ? notes : ""),
                HttpStatus.OK.value(),
                PurchaseOrderDetailView.class,
                () -> purchaseOrderService.submitOrder(principal, purchaseOrderId, notes, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase order submitted successfully", result.payload()));
    }

    @PostMapping("/{purchaseOrderId}/approve")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_APPROVE')")
    @Operation(summary = "Approve a pending purchase order")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailView>> approveOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) DecisionNoteCommand body,
            HttpServletRequest request
    ) {
        String notes = body != null ? body.notes() : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_ORDER_APPROVE",
                idempotencyKey,
                Map.of("purchaseOrderId", purchaseOrderId, "notes", notes != null ? notes : ""),
                HttpStatus.OK.value(),
                PurchaseOrderDetailView.class,
                () -> purchaseOrderService.approveOrder(principal, purchaseOrderId, notes, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase order approved successfully", result.payload()));
    }

    @PostMapping("/{purchaseOrderId}/reject")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_APPROVE')")
    @Operation(summary = "Reject a pending purchase order with reason")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailView>> rejectOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody RejectDecisionCommand body,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_ORDER_REJECT",
                idempotencyKey,
                Map.of("purchaseOrderId", purchaseOrderId, "reason", body.reason()),
                HttpStatus.OK.value(),
                PurchaseOrderDetailView.class,
                () -> purchaseOrderService.rejectOrder(principal, purchaseOrderId, body.reason(), ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase order rejected successfully", result.payload()));
    }

    @PostMapping("/{purchaseOrderId}/cancel")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_CREATE')")
    @Operation(summary = "Cancel a purchase order prior to any goods receipt")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailView>> cancelOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) DecisionNoteCommand body,
            HttpServletRequest request
    ) {
        String notes = body != null ? body.notes() : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_ORDER_CANCEL",
                idempotencyKey,
                Map.of("purchaseOrderId", purchaseOrderId, "notes", notes != null ? notes : ""),
                HttpStatus.OK.value(),
                PurchaseOrderDetailView.class,
                () -> purchaseOrderService.cancelOrder(principal, purchaseOrderId, notes, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase order cancelled successfully", result.payload()));
    }

    @PostMapping("/{purchaseOrderId}/receipts")
    @PreAuthorize("@authz.hasCompanyPermission('GOODS_RECEIPT_CREATE') and (#body.warehouseId() == null or @authz.canAccessWarehouse(#body.warehouseId()))")
    @Operation(summary = "Receive and inspect goods against this purchase order")
    public ResponseEntity<ApiResponse<GoodsReceiptView>> receiveAgainstOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreatePoGoodsReceiptRequest body,
            HttpServletRequest request
    ) {
        CreateGoodsReceiptCommand command = new CreateGoodsReceiptCommand(
                body.receiptNumber(),
                purchaseOrderId,
                body.warehouseId(),
                body.supplierDeliveryNote(),
                body.inspectedByUserId(),
                body.notes(),
                body.items()
        );
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<GoodsReceiptView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "GOODS_RECEIPT_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                GoodsReceiptView.class,
                () -> goodsReceiptService.createReceipt(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Goods receipt recorded successfully", result.payload()));
    }

    public record CreatePoGoodsReceiptRequest(
            @NotBlank(message = "receiptNumber is required") @Size(max = 80) String receiptNumber,
            UUID warehouseId,
            @Size(max = 120) String supplierDeliveryNote,
            UUID inspectedByUserId,
            @Size(max = 2000) String notes,
            @NotEmpty(message = "At least one receipt line is required") @Valid List<GoodsReceiptLineCommand> items
    ) {
    }
}

