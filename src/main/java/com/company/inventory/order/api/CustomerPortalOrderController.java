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
import com.company.inventory.order.application.SalesOrderService.CreatePortalOrderCommand;
import com.company.inventory.order.application.SalesOrderService.OrderActionNoteCommand;
import com.company.inventory.order.application.SalesOrderService.SalesOrderDetailView;
import com.company.inventory.order.application.SalesOrderService.SalesOrderView;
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
@RequestMapping(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders")
@Tag(name = "Customer Portal Orders", description = "External customer portal order placement, confirmation, and cancellation")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class CustomerPortalOrderController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "orderNumber", "orderNumber",
            "status", "status",
            "createdAt", "createdAt"
    );

    private final SalesOrderService salesOrderService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public CustomerPortalOrderController(
            SalesOrderService salesOrderService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.salesOrderService = salesOrderService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "List orders placed for linked customer records owned by this portal account")
    public ResponseEntity<ApiResponse<PagedResponse<SalesOrderView>>> listPortalOrders(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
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
                "Customer portal orders retrieved successfully",
                salesOrderService.listPortalOrders(principal, pageable)
        ));
    }

    @GetMapping("/{orderId}")
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "Get a linked customer's order details")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> getPortalOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Customer portal order retrieved successfully",
                salesOrderService.getPortalOrder(principal, orderId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "Place a customer portal order (optionally confirming immediately with timed reservation expiry)")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> createPortalOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreatePortalOrderCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<SalesOrderDetailView> result = idempotencyService.execute(
                principal.principalId(),
                "PORTAL_ORDER_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                SalesOrderDetailView.class,
                () -> salesOrderService.createPortalOrder(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Customer portal order placed successfully", result.payload()));
    }

    @PostMapping("/{orderId}/confirm")
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "Confirm a customer portal order with timed stock reservation expiry")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> confirmPortalOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<SalesOrderDetailView> result = idempotencyService.execute(
                principal.principalId(),
                "PORTAL_ORDER_CONFIRM",
                idempotencyKey,
                Map.of("orderId", orderId),
                HttpStatus.OK.value(),
                SalesOrderDetailView.class,
                () -> salesOrderService.confirmPortalOrder(principal, orderId, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Customer portal order confirmed successfully", result.payload()));
    }

    @PostMapping("/{orderId}/cancel")
    @PreAuthorize("@authz.isCustomerPortal()")
    @Operation(summary = "Cancel a pre-dispatch customer portal order and release its stock reservation")
    public ResponseEntity<ApiResponse<SalesOrderDetailView>> cancelPortalOrder(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody(required = false) OrderActionNoteCommand body,
            HttpServletRequest request
    ) {
        String reason = body != null ? (body.reason() != null ? body.reason() : body.notes()) : null;
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<SalesOrderDetailView> result = idempotencyService.execute(
                principal.principalId(),
                "PORTAL_ORDER_CANCEL",
                idempotencyKey,
                Map.of("orderId", orderId, "reason", reason != null ? reason : ""),
                HttpStatus.OK.value(),
                SalesOrderDetailView.class,
                () -> salesOrderService.cancelPortalOrder(principal, orderId, reason, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Customer portal order cancelled successfully", result.payload()));
    }
}

