package com.company.inventory.costing.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.ApiResponse;
import com.company.inventory.common.api.PageableFactory;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.OpenApiConfig;
import com.company.inventory.costing.application.CostingPort;
import com.company.inventory.costing.application.CostingPort.CostLayerView;
import com.company.inventory.costing.application.CostingPort.CostTransactionView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.COSTING_BASE)
@Tag(name = "FIFO Costing", description = "Per-warehouse and per-variant FIFO cost layers and cost transactions")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CostingController {

    private static final Map<String, String> LAYER_SORT_FIELDS = Map.of(
            "receivedAt", "receivedAt",
            "acquiredAt", "acquiredAt",
            "unitCost", "unitCost",
            "remainingQuantity", "remainingQuantity",
            "status", "status"
    );

    private static final Map<String, String> TX_SORT_FIELDS = Map.of(
            "occurredAt", "occurredAt",
            "totalCost", "totalCost",
            "unitCost", "unitCost",
            "quantity", "quantity"
    );

    private final CostingPort costingPort;
    private final AppProperties appProperties;

    public CostingController(CostingPort costingPort, AppProperties appProperties) {
        this.costingPort = costingPort;
        this.appProperties = appProperties;
    }

    @GetMapping("/layers")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_COST_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List FIFO cost layers within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<CostLayerView>>> listCostLayers(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID productVariantId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                LAYER_SORT_FIELDS,
                Sort.by(
                        Sort.Order.asc("receivedAt"),
                        Sort.Order.asc("acquiredAt"),
                        Sort.Order.asc("createdAt"),
                        Sort.Order.asc("id")
                )
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "FIFO cost layers retrieved successfully",
                costingPort.listCostLayers(principal, warehouseId, productVariantId, status, pageable)
        ));
    }

    @GetMapping("/transactions")
    @PreAuthorize("@authz.hasCompanyPermission('INVENTORY_COST_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List append-only FIFO cost transactions within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<CostTransactionView>>> listCostTransactions(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID warehouseId,
            @RequestParam(required = false) UUID productVariantId,
            @RequestParam(required = false) UUID costLayerId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort
    ) {
        Pageable pageable = PageableFactory.build(
                page,
                size,
                sort,
                appProperties.pagination().defaultSize(),
                appProperties.pagination().maxSize(),
                TX_SORT_FIELDS,
                Sort.by(Sort.Direction.DESC, "occurredAt")
        );
        return ResponseEntity.ok(ApiResponse.ok(
                "Cost transactions retrieved successfully",
                costingPort.listCostTransactions(principal, warehouseId, productVariantId, costLayerId, pageable)
        ));
    }
}

