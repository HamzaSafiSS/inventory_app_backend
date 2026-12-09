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
import com.company.inventory.inventory.application.StockTransferService;
import com.company.inventory.inventory.application.StockTransferService.CreateTransferCommand;
import com.company.inventory.inventory.application.StockTransferService.ReceiveTransferCommand;
import com.company.inventory.inventory.application.StockTransferService.StockTransferView;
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
@RequestMapping(ApiPaths.STOCK_TRANSFERS_BASE)
@Tag(name = "Stock Transfers", description = "Warehouse-to-warehouse transfers preserving FIFO cost lineage and tracking")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class StockTransferController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "transferNumber", "transferNumber",
            "status", "status",
            "createdAt", "createdAt",
            "dispatchedAt", "dispatchedAt"
    );

    private final StockTransferService transferService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public StockTransferController(
            StockTransferService transferService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.transferService = transferService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW') "
            + "and (#sourceWarehouseId == null or @authz.canAccessWarehouse(#sourceWarehouseId)) "
            + "and (#destinationWarehouseId == null or @authz.canAccessWarehouse(#destinationWarehouseId))")
    @Operation(summary = "List stock transfers within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<StockTransferView>>> listTransfers(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID sourceWarehouseId,
            @RequestParam(required = false) UUID destinationWarehouseId,
            @RequestParam(required = false) String status,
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
                "Stock transfers retrieved successfully",
                transferService.listTransfers(principal, sourceWarehouseId, destinationWarehouseId, status, pageable)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('STOCK_TRANSFER_CREATE') and @authz.canAccessWarehouse(#command.sourceWarehouseId())")
    @Operation(summary = "Create a draft stock transfer between two company warehouses")
    public ResponseEntity<ApiResponse<StockTransferView>> createTransfer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateTransferCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<StockTransferView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "STOCK_TRANSFER_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                StockTransferView.class,
                () -> transferService.createTransfer(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Stock transfer created successfully", result.payload()));
    }

    @GetMapping("/{transferId}")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_VIEW')")
    @Operation(summary = "Retrieve a stock transfer and its FIFO cost-lineage slices")
    public ResponseEntity<ApiResponse<StockTransferView>> getTransfer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID transferId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Stock transfer retrieved successfully",
                transferService.getTransfer(principal, transferId)
        ));
    }

    @PostMapping("/{transferId}/dispatch")
    @PreAuthorize("@authz.hasCompanyPermission('STOCK_TRANSFER_DISPATCH')")
    @Operation(summary = "Dispatch a draft transfer from the source warehouse and place stock in transit")
    public ResponseEntity<ApiResponse<StockTransferView>> dispatchTransfer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID transferId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<StockTransferView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "STOCK_TRANSFER_DISPATCH:" + transferId,
                idempotencyKey,
                Map.of("transferId", transferId),
                HttpStatus.OK.value(),
                StockTransferView.class,
                () -> transferService.dispatchTransfer(principal, transferId, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Stock transfer dispatched successfully", result.payload()));
    }

    @PostMapping("/{transferId}/receive")
    @PreAuthorize("@authz.hasCompanyPermission('STOCK_TRANSFER_RECEIVE')")
    @Operation(summary = "Receive an in-transit transfer at the destination warehouse (supports partial receipts and discrepancies)")
    public ResponseEntity<ApiResponse<StockTransferView>> receiveTransfer(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID transferId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody ReceiveTransferCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<StockTransferView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "STOCK_TRANSFER_RECEIVE:" + transferId,
                idempotencyKey,
                command,
                HttpStatus.OK.value(),
                StockTransferView.class,
                () -> transferService.receiveTransfer(principal, transferId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Stock transfer received successfully", result.payload()));
    }
}

