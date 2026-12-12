package com.company.inventory.returns.api;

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
import com.company.inventory.returns.application.ReturnsService;
import com.company.inventory.returns.application.ReturnsService.CreateRefundCommand;
import com.company.inventory.returns.application.ReturnsService.CreateRefundItemCommand;
import com.company.inventory.returns.application.ReturnsService.RecordRefundCommand;
import com.company.inventory.returns.application.ReturnsService.RefundDetailView;
import com.company.inventory.returns.application.ReturnsService.RefundView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.REFUNDS_BASE)
@Tag(name = "Refunds", description = "Refund records linked to inspected returns and original payments; no external money transfer")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class RefundsController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "refundReference", "refundReference",
            "refundStatus", "refundStatus",
            "refundAmount", "refundAmount",
            "createdAt", "createdAt"
    );

    private final ReturnsService returnsService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public RefundsController(
            ReturnsService returnsService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.returnsService = returnsService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_VIEW')")
    @Operation(summary = "List refund records within the authorized company")
    public ResponseEntity<ApiResponse<PagedResponse<RefundView>>> listRefunds(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID salesOrderId,
            @RequestParam(required = false) UUID returnRequestId,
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
                "Refunds retrieved successfully",
                returnsService.listRefunds(principal, salesOrderId, returnRequestId, status, search, pageable)
        ));
    }

    @GetMapping("/{refundId}")
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_VIEW')")
    @Operation(summary = "Get a refund record with line details and the remaining refundable amount")
    public ResponseEntity<ApiResponse<RefundDetailView>> getRefund(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID refundId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Refund retrieved successfully",
                returnsService.getRefund(principal, refundId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_CREATE')")
    @Operation(summary = "Record a refund obligation for an inspected return without transferring money")
    public ResponseEntity<ApiResponse<RefundDetailView>> createRefund(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateRefundRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        CreateRefundCommand command = new CreateRefundCommand(
                request.returnRequestId(),
                request.refundReference(),
                request.currency(),
                request.paymentReference(),
                request.notes(),
                request.items().stream()
                        .map(i -> new CreateRefundItemCommand(
                                i.returnItemId(),
                                i.quantity(),
                                i.productAmount(),
                                i.discountAdjustment(),
                                i.taxAdjustment(),
                                i.shippingAdjustment(),
                                i.refundAmount()
                        ))
                        .toList()
        );
        IdempotencyResult<RefundDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "REFUND_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                RefundDetailView.class,
                () -> returnsService.createRefund(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Refund created successfully", result.payload()));
    }

    @PostMapping("/{refundId}/record")
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_APPROVE')")
    @Operation(summary = "Approve and record an externally settled refund and complete the linked return")
    public ResponseEntity<ApiResponse<RefundDetailView>> recordRefund(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID refundId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @RequestBody(required = false) RecordRefundRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        RecordRefundCommand command = new RecordRefundCommand(
                request != null ? request.paymentReference() : null,
                request != null ? request.notes() : null
        );
        IdempotencyResult<RefundDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "REFUND_RECORD",
                idempotencyKey,
                Map.of("refundId", refundId, "payload", command),
                HttpStatus.OK.value(),
                RefundDetailView.class,
                () -> returnsService.recordRefund(principal, refundId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Refund recorded successfully", result.payload()));
    }

    public record CreateRefundItemRequest(
            @NotNull UUID returnItemId,
            @NotNull @DecimalMin(value = "0.0001", message = "quantity must be greater than zero") BigDecimal quantity,
            @NotNull @DecimalMin(value = "0", message = "productAmount must not be negative") BigDecimal productAmount,
            @DecimalMin(value = "0", message = "discountAdjustment must not be negative") BigDecimal discountAdjustment,
            @DecimalMin(value = "0", message = "taxAdjustment must not be negative") BigDecimal taxAdjustment,
            @DecimalMin(value = "0", message = "shippingAdjustment must not be negative") BigDecimal shippingAdjustment,
            @DecimalMin(value = "0", message = "refundAmount must not be negative") BigDecimal refundAmount
    ) {
    }

    public record CreateRefundRequest(
            @NotNull UUID returnRequestId,
            String refundReference,
            @Pattern(regexp = "^$|^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code") String currency,
            String paymentReference,
            String notes,
            @NotEmpty @Valid List<CreateRefundItemRequest> items
    ) {
    }

    public record RecordRefundRequest(
            String paymentReference,
            String notes
    ) {
    }
}
