package com.company.inventory.payment.api;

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
import com.company.inventory.payment.application.PaymentService;
import com.company.inventory.payment.application.PaymentService.AllocatePaymentCommand;
import com.company.inventory.payment.application.PaymentService.PaymentAllocationView;
import com.company.inventory.payment.application.PaymentService.PaymentDetailView;
import com.company.inventory.payment.application.PaymentService.PaymentView;
import com.company.inventory.payment.application.PaymentService.RecordPaymentCommand;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.PAYMENTS_BASE)
@Tag(name = "Payments", description = "Externally received customer payments (Cash, Bank Transfer, Mobile Money) and multi-order allocations")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class PaymentController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "paymentNumber", "paymentNumber",
            "amount", "amount",
            "receivedAt", "receivedAt",
            "createdAt", "createdAt"
    );

    private final PaymentService paymentService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public PaymentController(
            PaymentService paymentService,
            IdempotencyService idempotencyService,
            AppProperties appProperties
    ) {
        this.paymentService = paymentService;
        this.idempotencyService = idempotencyService;
        this.appProperties = appProperties;
    }

    @GetMapping
    @PreAuthorize("@authz.hasCompanyPermission('PAYMENT_VIEW')")
    @Operation(summary = "List recorded customer payments for the active company")
    public ResponseEntity<ApiResponse<PagedResponse<PaymentView>>> listPayments(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID customerId,
            @RequestParam(required = false) String paymentMethod,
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
                "Payments retrieved successfully",
                paymentService.listPayments(principal, customerId, paymentMethod, search, pageable)
        ));
    }

    @GetMapping("/{paymentId}")
    @PreAuthorize("@authz.hasCompanyPermission('PAYMENT_VIEW')")
    @Operation(summary = "Get payment details and order allocation history")
    public ResponseEntity<ApiResponse<PaymentDetailView>> getPayment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID paymentId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Payment retrieved successfully",
                paymentService.getPayment(principal, paymentId)
        ));
    }

    @GetMapping("/orders/{orderId}/allocations")
    @PreAuthorize("@authz.hasAnyCompanyPermission('PAYMENT_VIEW', 'ORDER_VIEW')")
    @Operation(summary = "List payment allocations applied to a specific sales order")
    public ResponseEntity<ApiResponse<List<PaymentAllocationView>>> listOrderAllocations(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID orderId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Order payment allocations retrieved successfully",
                paymentService.listOrderAllocations(principal, orderId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('PAYMENT_RECORD')")
    @Operation(summary = "Record an externally received customer payment with optional order allocations")
    public ResponseEntity<ApiResponse<PaymentDetailView>> recordPayment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody RecordPaymentCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PaymentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PAYMENT_RECORD",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                PaymentDetailView.class,
                () -> paymentService.recordPayment(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Payment recorded successfully", result.payload()));
    }

    @PostMapping("/{paymentId}/allocations")
    @PreAuthorize("@authz.hasCompanyPermission('PAYMENT_ALLOCATE')")
    @Operation(summary = "Allocate unallocated payment balance across one or more same-company orders")
    public ResponseEntity<ApiResponse<PaymentDetailView>> allocatePayment(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID paymentId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody AllocatePaymentCommand command,
            HttpServletRequest request
    ) {
        String ip = HttpRequestMetadata.clientIp(request);
        IdempotencyResult<PaymentDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "PAYMENT_ALLOCATE",
                idempotencyKey,
                Map.of("paymentId", paymentId, "command", command),
                HttpStatus.OK.value(),
                PaymentDetailView.class,
                () -> paymentService.allocatePayment(principal, paymentId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Payment allocated successfully", result.payload()));
    }
}

