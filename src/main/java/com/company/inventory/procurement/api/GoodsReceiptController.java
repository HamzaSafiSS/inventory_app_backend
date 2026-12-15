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
import com.company.inventory.procurement.application.GoodsReceiptService.GoodsReceiptView;
import com.company.inventory.procurement.application.GoodsReceiptService.ReceivablePurchaseOrderDetailView;
import com.company.inventory.procurement.application.GoodsReceiptService.ReceivablePurchaseOrderView;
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
@RequestMapping(ApiPaths.GOODS_RECEIPTS_BASE)
@Tag(name = "Goods Receipts", description = "Atomic goods receiving, inspection classification, and Inventory/FIFO integration")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class GoodsReceiptController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "receiptNumber", "receiptNumber",
            "receivedAt", "receivedAt",
            "inspectionStatus", "inspectionStatus",
            "createdAt", "createdAt"
    );

    private static final Map<String, String> RECEIVABLE_PO_SORT_FIELDS = Map.of(
            "poNumber", "poNumber",
            "expectedDeliveryDate", "expectedDeliveryDate",
            "status", "status",
            "createdAt", "createdAt"
    );

    private final GoodsReceiptService goodsReceiptService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public GoodsReceiptController(
            GoodsReceiptService goodsReceiptService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.goodsReceiptService = goodsReceiptService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasAnyCompanyPermission('PURCHASE_ORDER_VIEW', 'GOODS_RECEIPT_CREATE') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List goods receipts within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<GoodsReceiptView>>> listReceipts(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID purchaseOrderId,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) UUID warehouseId,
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
                Sort.by(Sort.Direction.DESC, "receivedAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Goods receipts retrieved successfully",
                goodsReceiptService.listReceipts(principal, purchaseOrderId, supplierId, warehouseId, search, pageable)
        ));
    }

    @GetMapping("/receivable-orders")
    @PreAuthorize("@authz.hasAnyCompanyPermission('GOODS_RECEIPT_CREATE', 'PURCHASE_ORDER_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List approved or partially received purchase orders eligible for receiving within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<ReceivablePurchaseOrderView>>> listReceivableOrders(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID supplierId,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page, size, sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                RECEIVABLE_PO_SORT_FIELDS,
                Sort.by(Sort.Direction.ASC, "expectedDeliveryDate")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Receivable purchase orders retrieved successfully",
                goodsReceiptService.listReceivableOrders(principal, supplierId, warehouseId, search, pageable)
        ));
    }

    @GetMapping("/receivable-orders/{purchaseOrderId}")
    @PreAuthorize("@authz.hasAnyCompanyPermission('GOODS_RECEIPT_CREATE', 'PURCHASE_ORDER_VIEW')")
    @Operation(summary = "Get operational receiving details and line item IDs for an approved or partially received purchase order")
    public ResponseEntity<ApiResponse<ReceivablePurchaseOrderDetailView>> getReceivableOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID purchaseOrderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Receivable purchase order retrieved successfully",
                goodsReceiptService.getReceivableOrder(principal, purchaseOrderId)
        ));
    }

    @GetMapping("/{receiptId}")
    @PreAuthorize("@authz.hasAnyCompanyPermission('PURCHASE_ORDER_VIEW', 'GOODS_RECEIPT_CREATE')")
    @Operation(summary = "Get detailed goods receipt with line-level inspection outcomes and tracking snapshots")
    public ResponseEntity<ApiResponse<GoodsReceiptView>> getReceipt(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID receiptId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Goods receipt retrieved successfully",
                goodsReceiptService.getReceipt(principal, receiptId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('GOODS_RECEIPT_CREATE') and (#command.warehouseId() == null or @authz.canAccessWarehouse(#command.warehouseId()))")
    @Operation(summary = "Receive and inspect goods against an approved or partially received purchase order")
    public ResponseEntity<ApiResponse<GoodsReceiptView>> createReceipt(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateGoodsReceiptCommand command,
            HttpServletRequest request
    ) {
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
}

