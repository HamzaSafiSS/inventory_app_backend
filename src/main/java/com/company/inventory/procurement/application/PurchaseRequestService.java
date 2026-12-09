package com.company.inventory.procurement.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderDetailView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface PurchaseRequestService {

    PagedResponse<PurchaseRequestView> listRequests(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            String status,
            String search,
            Pageable pageable
    );

    PurchaseRequestDetailView getRequest(AuthenticatedPrincipal principal, UUID requestId);

    PurchaseRequestDetailView createRequest(
            AuthenticatedPrincipal principal,
            CreatePurchaseRequestCommand command,
            String ipAddress
    );

    PurchaseRequestDetailView submitRequest(
            AuthenticatedPrincipal principal,
            UUID requestId,
            String notes,
            String ipAddress
    );

    PurchaseRequestDetailView approveRequest(
            AuthenticatedPrincipal principal,
            UUID requestId,
            String notes,
            String ipAddress
    );

    PurchaseRequestDetailView rejectRequest(
            AuthenticatedPrincipal principal,
            UUID requestId,
            @NotBlank(message = "reason is required") @Size(max = 2000) String reason,
            String ipAddress
    );

    PurchaseRequestDetailView cancelRequest(
            AuthenticatedPrincipal principal,
            UUID requestId,
            @Size(max = 2000) String reason,
            String ipAddress
    );

    PurchaseOrderDetailView convertToPurchaseOrder(
            AuthenticatedPrincipal principal,
            UUID requestId,
            ConvertToPurchaseOrderCommand command,
            String ipAddress
    );

    record PurchaseRequestLineCommand(
            @NotNull(message = "productVariantId is required") UUID productVariantId,
            UUID preferredSupplierId,
            @NotNull(message = "requestedQuantity is required")
            @DecimalMin(value = "0.0001", message = "requestedQuantity must be greater than zero")
            BigDecimal requestedQuantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "estimatedUnitPrice must not be negative")
            BigDecimal estimatedUnitPrice,
            @Size(max = 1000) String notes
    ) {
    }

    record CreatePurchaseRequestCommand(
            @NotBlank(message = "requestNumber is required") @Size(max = 80) String requestNumber,
            @NotNull(message = "warehouseId is required") UUID warehouseId,
            @NotBlank(message = "title is required") @Size(max = 200) String title,
            @Size(max = 2000) String justification,
            LocalDate neededByDate,
            @NotEmpty(message = "At least one item is required") @Valid List<PurchaseRequestLineCommand> items
    ) {
    }

    record DecisionNoteCommand(@Size(max = 2000) String notes) {
    }

    record RejectDecisionCommand(@NotBlank(message = "reason is required") @Size(max = 2000) String reason) {
    }

    record ConvertLineCommand(
            @NotNull(message = "purchaseRequestItemId is required") UUID purchaseRequestItemId,
            @DecimalMin(value = "0.0001", message = "quantity must be greater than zero") BigDecimal quantity,
            @DecimalMin(value = "0.0", inclusive = true, message = "unitPrice must not be negative") BigDecimal unitPrice,
            @Size(max = 1000) String notes
    ) {
    }

    record ConvertToPurchaseOrderCommand(
            @NotBlank(message = "poNumber is required") @Size(max = 80) String poNumber,
            @NotNull(message = "supplierId is required") UUID supplierId,
            UUID warehouseId,
            LocalDate expectedDeliveryDate,
            @Size(max = 2000) String notes,
            @Valid List<ConvertLineCommand> items
    ) {
    }

    record PurchaseRequestView(
            UUID id,
            UUID companyId,
            String requestNumber,
            UUID warehouseId,
            String title,
            LocalDate neededByDate,
            String status,
            UUID requestedByUserId,
            Instant submittedAt,
            Instant approvedAt,
            Instant createdAt
    ) {
    }

    record PurchaseRequestItemView(
            UUID id,
            UUID productVariantId,
            UUID preferredSupplierId,
            String skuSnapshot,
            String productNameSnapshot,
            String variantNameSnapshot,
            BigDecimal requestedQuantity,
            BigDecimal convertedQuantity,
            BigDecimal remainingConvertibleQuantity,
            BigDecimal estimatedUnitPrice,
            String currency,
            String notes
    ) {
    }

    record ApprovalHistoryView(
            UUID id,
            String documentType,
            UUID documentId,
            String action,
            String decisionNotes,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
    }

    record PurchaseRequestDetailView(
            UUID id,
            UUID companyId,
            String requestNumber,
            UUID warehouseId,
            String title,
            String justification,
            LocalDate neededByDate,
            String status,
            UUID requestedByUserId,
            Instant submittedAt,
            UUID approvedByUserId,
            Instant approvedAt,
            UUID rejectedByUserId,
            Instant rejectedAt,
            String rejectionReason,
            UUID cancelledByUserId,
            Instant cancelledAt,
            String cancellationReason,
            List<PurchaseRequestItemView> items,
            List<ApprovalHistoryView> approvalHistory,
            Instant createdAt
    ) {
    }
}

