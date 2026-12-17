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
import com.company.inventory.returns.application.ReturnsService.CreateReturnCommand;
import com.company.inventory.returns.application.ReturnsService.CreateReturnItemCommand;
import com.company.inventory.returns.application.ReturnsService.DecisionCommand;
import com.company.inventory.returns.application.ReturnsService.InspectItemCommand;
import com.company.inventory.returns.application.ReturnsService.InspectReturnCommand;
import com.company.inventory.returns.application.ReturnsService.RejectReturnCommand;
import com.company.inventory.returns.application.ReturnsService.ReturnDetailView;
import com.company.inventory.returns.application.ReturnsService.ReturnView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping(ApiPaths.RETURNS_BASE)
@Tag(name = "Returns", description = "Return requests against original sales orders, approval, inspection, and inventory disposition")
@SecurityRequirement(name = OpenApiConfig.BEARER_AUTH_SCHEME)
public class ReturnsController {

    private static final Map<String, String> ALLOWED_SORT_FIELDS = Map.of(
            "returnNumber", "returnNumber",
            "returnStatus", "returnStatus",
            "requestedAt", "requestedAt",
            "createdAt", "createdAt"
    );

    private final ReturnsService returnsService;
    private final IdempotencyService idempotencyService;
    private final AppProperties appProperties;

    public ReturnsController(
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
    @Operation(summary = "List return requests within the authorized company and warehouse scope")
    public ResponseEntity<ApiResponse<PagedResponse<ReturnView>>> listReturns(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestParam(required = false) UUID salesOrderId,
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
                "Returns retrieved successfully",
                returnsService.listReturns(principal, salesOrderId, status, search, pageable)
        ));
    }

    @GetMapping("/{returnId}")
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_VIEW')")
    @Operation(summary = "Get a return request with items and inspection records")
    public ResponseEntity<ApiResponse<ReturnDetailView>> getReturn(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID returnId
    ) {
        return ResponseEntity.ok(ApiResponse.ok(
                "Return retrieved successfully",
                returnsService.getReturn(principal, returnId)
        ));
    }

    @PostMapping
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_CREATE')")
    @Operation(summary = "Create a full or partial return request against a dispatched or delivered order")
    public ResponseEntity<ApiResponse<ReturnDetailView>> createReturn(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody CreateReturnRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        CreateReturnCommand command = new CreateReturnCommand(
                request.salesOrderId(),
                request.returnNumber(),
                request.returnReason(),
                request.notes(),
                request.items().stream()
                        .map(i -> new CreateReturnItemCommand(i.salesOrderItemId(), i.quantity(), i.returnCondition()))
                        .toList()
        );
        IdempotencyResult<ReturnDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "RETURN_CREATE",
                idempotencyKey,
                command,
                HttpStatus.CREATED.value(),
                ReturnDetailView.class,
                () -> returnsService.createReturn(principal, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Return created successfully", result.payload()));
    }

    @PostMapping("/{returnId}/approve")
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_APPROVE')")
    @Operation(summary = "Approve a requested return for receiving and inspection")
    public ResponseEntity<ApiResponse<ReturnDetailView>> approveReturn(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID returnId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @RequestBody(required = false) DecisionRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        DecisionCommand command = new DecisionCommand(request != null ? request.notes() : null);
        IdempotencyResult<ReturnDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "RETURN_APPROVE",
                idempotencyKey,
                Map.of("returnId", returnId, "payload", command),
                HttpStatus.OK.value(),
                ReturnDetailView.class,
                () -> returnsService.approveReturn(principal, returnId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Return approved successfully", result.payload()));
    }

    @PostMapping("/{returnId}/reject")
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_APPROVE')")
    @Operation(summary = "Reject a return request with a mandatory reason")
    public ResponseEntity<ApiResponse<ReturnDetailView>> rejectReturn(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID returnId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody RejectReturnRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        RejectReturnCommand command = new RejectReturnCommand(request.reason(), request.notes());
        IdempotencyResult<ReturnDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "RETURN_REJECT",
                idempotencyKey,
                Map.of("returnId", returnId, "payload", command),
                HttpStatus.OK.value(),
                ReturnDetailView.class,
                () -> returnsService.rejectReturn(principal, returnId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Return rejected successfully", result.payload()));
    }

    @PostMapping("/{returnId}/inspect")
    @PreAuthorize("@authz.hasCompanyPermission('REFUND_CREATE')")
    @Operation(summary = "Record inspection outcomes, restock resaleable goods at original FIFO cost, and quarantine or damage the rest")
    public ResponseEntity<ApiResponse<ReturnDetailView>> inspectReturn(
            @AuthenticationPrincipal AuthenticatedPrincipal principal,
            @PathVariable UUID returnId,
            @RequestHeader(value = HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, required = false) String idempotencyKey,
            @Valid @RequestBody InspectReturnRequest request,
            HttpServletRequest httpRequest
    ) {
        String ip = HttpRequestMetadata.clientIp(httpRequest);
        InspectReturnCommand command = new InspectReturnCommand(
                request.items().stream()
                        .map(i -> new InspectItemCommand(
                                i.returnItemId(),
                                i.receivedQuantity(),
                                i.restockedQuantity(),
                                i.damagedQuantity(),
                                i.quarantinedQuantity(),
                                i.rejectedQuantity(),
                                i.disposition(),
                                i.inspectionNotes(),
                                i.batchNumber(),
                                i.manufactureDate(),
                                i.expiryDate(),
                                i.restockedSerialNumbers(),
                                i.damagedSerialNumbers(),
                                i.quarantinedSerialNumbers()
                        ))
                        .toList(),
                request.notes()
        );
        IdempotencyResult<ReturnDetailView> result = idempotencyService.execute(
                principal.activeCompanyId(),
                "RETURN_INSPECT",
                idempotencyKey,
                Map.of("returnId", returnId, "payload", command),
                HttpStatus.OK.value(),
                ReturnDetailView.class,
                () -> returnsService.inspectReturn(principal, returnId, command, ip)
        );
        return ResponseEntity.status(result.httpStatus())
                .header(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, String.valueOf(result.replayed()))
                .body(ApiResponse.ok("Return inspected successfully", result.payload()));
    }

    public record CreateReturnItemRequest(
            @NotNull UUID salesOrderItemId,
            @NotNull @DecimalMin(value = "0.0001", message = "quantity must be greater than zero") BigDecimal quantity,
            String returnCondition
    ) {
    }

    public record CreateReturnRequest(
            @NotNull UUID salesOrderId,
            String returnNumber,
            @NotBlank String returnReason,
            String notes,
            @NotEmpty @Valid List<CreateReturnItemRequest> items
    ) {
    }

    public record DecisionRequest(
            String notes
    ) {
    }

    public record RejectReturnRequest(
            @NotBlank String reason,
            String notes
    ) {
    }

    public record InspectItemRequest(
            @NotNull UUID returnItemId,
            @NotNull @DecimalMin(value = "0.0001", message = "receivedQuantity must be greater than zero")
            BigDecimal receivedQuantity,
            @DecimalMin(value = "0", message = "restockedQuantity must not be negative") BigDecimal restockedQuantity,
            @DecimalMin(value = "0", message = "damagedQuantity must not be negative") BigDecimal damagedQuantity,
            @DecimalMin(value = "0", message = "quarantinedQuantity must not be negative") BigDecimal quarantinedQuantity,
            @DecimalMin(value = "0", message = "rejectedQuantity must not be negative") BigDecimal rejectedQuantity,
            @NotBlank String disposition,
            String inspectionNotes,
            @Size(max = 100) String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<@NotBlank String> restockedSerialNumbers,
            List<@NotBlank String> damagedSerialNumbers,
            List<@NotBlank String> quarantinedSerialNumbers
    ) {
    }

    public record InspectReturnRequest(
            @NotEmpty @Valid List<InspectItemRequest> items,
            String notes
    ) {
    }
}
