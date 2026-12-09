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
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderDetailView;
import com.company.inventory.procurement.application.PurchaseRequestService;
import com.company.inventory.procurement.application.PurchaseRequestService.ConvertToPurchaseOrderCommand;
import com.company.inventory.procurement.application.PurchaseRequestService.CreatePurchaseRequestCommand;
import com.company.inventory.procurement.application.PurchaseRequestService.DecisionNoteCommand;
import com.company.inventory.procurement.application.PurchaseRequestService.PurchaseRequestDetailView;
import com.company.inventory.procurement.application.PurchaseRequestService.PurchaseRequestView;
import com.company.inventory.procurement.application.PurchaseRequestService.RejectDecisionCommand;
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
@RequestMapping(ApiPaths.PURCHASE_REQUESTS_BASE)
@Tag(name = "Purchase Requests", description = "Internal purchase requisitions, approval workflow, and conversion to purchase orders")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class PurchaseRequestController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "requestNumber", "requestNumber",
            "title", "title",
            "status", "status",
            "neededByDate", "neededByDate",
            "createdAt", "createdAt"
    );

    private final PurchaseRequestService purchaseRequestService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public PurchaseRequestController(
            PurchaseRequestService purchaseRequestService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.purchaseRequestService = purchaseRequestService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_VIEW') and (#warehouseId == null or @authz.canAccessWarehouse(#warehouseId))")
    @Operation(summary = "List purchase requests within authorized warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<PurchaseRequestView>>> listRequests(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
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
                "Purchase requests retrieved successfully",
                purchaseRequestService.listRequests(principal, warehouseId, status, search, pageable)
        ));
    }

    @GetMapping("/{requestId}")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_VIEW')")
    @Operation(summary = "Get detailed purchase request including items and approval history")
    public ResponseEntity<ApiResponse<PurchaseRequestDetailView>> getRequest(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID requestId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Purchase request retrieved successfully",
                purchaseRequestService.getRequest(principal, requestId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_CREATE') and @authz.canAccessWarehouse(#command.warehouseId())")
    @Operation(summary = "Create a draft purchase request")
    public ResponseEntity<ApiResponse<PurchaseRequestDetailView>> createRequest(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreatePurchaseRequestCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseRequestDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_REQUEST_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                PurchaseRequestDetailView.class,
                () -> purchaseRequestService.createRequest(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase request created successfully", result.payload()));
    }

    @PostMapping("/{requestId}/submit")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_CREATE')")
    @Operation(summary = "Submit a draft purchase request for review/approval")
    public ResponseEntity<ApiResponse<PurchaseRequestDetailView>> submitRequest(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID requestId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) DecisionNoteCommand body,
            HttpServletRequest request
    ) {
        String notes = body != null ? body.notes() : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseRequestDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_REQUEST_SUBMIT",
                idempotencyKey,
                Map.of("requestId", requestId, "notes", notes != null ? notes : ""),
                HttpStatus.OK.value(),
                PurchaseRequestDetailView.class,
                () -> purchaseRequestService.submitRequest(principal, requestId, notes, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase request submitted successfully", result.payload()));
    }

    @PostMapping("/{requestId}/approve")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_APPROVE')")
    @Operation(summary = "Approve a pending purchase request")
    public ResponseEntity<ApiResponse<PurchaseRequestDetailView>> approveRequest(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID requestId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) DecisionNoteCommand body,
            HttpServletRequest request
    ) {
        String notes = body != null ? body.notes() : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseRequestDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_REQUEST_APPROVE",
                idempotencyKey,
                Map.of("requestId", requestId, "notes", notes != null ? notes : ""),
                HttpStatus.OK.value(),
                PurchaseRequestDetailView.class,
                () -> purchaseRequestService.approveRequest(principal, requestId, notes, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase request approved successfully", result.payload()));
    }

    @PostMapping("/{requestId}/reject")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_APPROVE')")
    @Operation(summary = "Reject a pending purchase request with reason")
    public ResponseEntity<ApiResponse<PurchaseRequestDetailView>> rejectRequest(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID requestId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody RejectDecisionCommand body,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseRequestDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_REQUEST_REJECT",
                idempotencyKey,
                Map.of("requestId", requestId, "reason", body.reason()),
                HttpStatus.OK.value(),
                PurchaseRequestDetailView.class,
                () -> purchaseRequestService.rejectRequest(principal, requestId, body.reason(), ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase request rejected successfully", result.payload()));
    }

    @PostMapping("/{requestId}/cancel")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_CREATE')")
    @Operation(summary = "Cancel a draft or pending purchase request")
    public ResponseEntity<ApiResponse<PurchaseRequestDetailView>> cancelRequest(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID requestId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) DecisionNoteCommand body,
            HttpServletRequest request
    ) {
        String notes = body != null ? body.notes() : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseRequestDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_REQUEST_CANCEL",
                idempotencyKey,
                Map.of("requestId", requestId, "notes", notes != null ? notes : ""),
                HttpStatus.OK.value(),
                PurchaseRequestDetailView.class,
                () -> purchaseRequestService.cancelRequest(principal, requestId, notes, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase request cancelled successfully", result.payload()));
    }

    @PostMapping("/{requestId}/convert-to-po")
    @PreAuthorize("@authz.hasCompanyPermission('PURCHASE_ORDER_CREATE')")
    @Operation(summary = "Convert remaining items from an approved purchase request into a draft purchase order")
    public ResponseEntity<ApiResponse<PurchaseOrderDetailView>> convertToPurchaseOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID requestId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody ConvertToPurchaseOrderCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PurchaseOrderDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PURCHASE_REQUEST_CONVERT",
                idempotencyKey,
                Map.of("requestId", requestId, "command", command),
                HttpStatus.CREATED.value(),
                PurchaseOrderDetailView.class,
                () -> purchaseRequestService.convertToPurchaseOrder(principal, requestId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Purchase request converted to purchase order successfully", result.payload()));
    }
}

