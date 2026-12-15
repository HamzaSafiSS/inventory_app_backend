package com.company.inventory.procurement.infrastructure;

import com.company.inventory.catalog.application.CatalogLookupPort.ProductVariantSummary;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.procurement.application.GoodsReceiptService.GoodsReceiptItemView;
import com.company.inventory.procurement.application.GoodsReceiptService.GoodsReceiptView;
import com.company.inventory.procurement.application.GoodsReceiptService.ReceivablePurchaseOrderDetailView;
import com.company.inventory.procurement.application.GoodsReceiptService.ReceivablePurchaseOrderItemView;
import com.company.inventory.procurement.application.GoodsReceiptService.ReceivablePurchaseOrderView;
import com.company.inventory.procurement.application.ProcurementPolicyService.ProcurementPolicyView;
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderDetailView;
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderItemView;
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderView;
import com.company.inventory.procurement.application.PurchaseOrderService.ReceiptProgressSummaryView;
import com.company.inventory.procurement.application.PurchaseRequestService.ApprovalHistoryView;
import com.company.inventory.procurement.application.PurchaseRequestService.PurchaseRequestDetailView;
import com.company.inventory.procurement.application.PurchaseRequestService.PurchaseRequestItemView;
import com.company.inventory.procurement.application.PurchaseRequestService.PurchaseRequestView;
import com.company.inventory.procurement.domain.CompanyProcurementPolicyEntity;
import com.company.inventory.procurement.domain.GoodsReceiptEntity;
import com.company.inventory.procurement.domain.GoodsReceiptItemEntity;
import com.company.inventory.procurement.domain.ProcurementApprovalAction;
import com.company.inventory.procurement.domain.ProcurementApprovalHistoryEntity;
import com.company.inventory.procurement.domain.ProcurementDocumentType;
import com.company.inventory.procurement.domain.PurchaseOrderEntity;
import com.company.inventory.procurement.domain.PurchaseOrderItemEntity;
import com.company.inventory.procurement.domain.PurchaseOrderStatus;
import com.company.inventory.procurement.domain.PurchaseRequestEntity;
import com.company.inventory.procurement.domain.PurchaseRequestItemEntity;
import com.company.inventory.procurement.domain.PurchaseRequestStatus;
import com.company.inventory.supplier.application.SupplierLookupPort.SupplierProductSummary;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Component
class ProcurementSupportHelper {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private final CompanyProcurementPolicyRepository policyRepository;
    private final ProcurementApprovalHistoryRepository approvalHistoryRepository;
    private final ObjectMapper objectMapper;

    ProcurementSupportHelper(
            CompanyProcurementPolicyRepository policyRepository,
            ProcurementApprovalHistoryRepository approvalHistoryRepository,
            ObjectMapper objectMapper
    ) {
        this.policyRepository = policyRepository;
        this.approvalHistoryRepository = approvalHistoryRepository;
        this.objectMapper = objectMapper;
    }

    UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    void enforceWarehouseAccess(AuthenticatedPrincipal principal, UUID warehouseId) {
        if (warehouseId != null
                && !principal.companyWideLocationAccess()
                && !principal.allowedWarehouseIds().contains(warehouseId)) {
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this warehouse");
        }
    }

    CompanyProcurementPolicyEntity resolveOrCreatePolicy(UUID companyId) {
        return policyRepository.findByCompanyId(companyId)
                .orElseGet(() -> policyRepository.save(new CompanyProcurementPolicyEntity(
                        companyId, true, null, false
                )));
    }

    void recordApprovalHistory(
            UUID companyId,
            ProcurementDocumentType docType,
            UUID docId,
            ProcurementApprovalAction action,
            String notes,
            AuthenticatedPrincipal principal,
            Instant occurredAt
    ) {
        approvalHistoryRepository.save(new ProcurementApprovalHistoryEntity(
                companyId,
                docType,
                docId,
                action,
                trimToNull(notes),
                principal != null ? principal.principalId() : null,
                principal != null ? principal.actorType() : "SYSTEM",
                occurredAt
        ));
    }

    String resolveCurrency(String rawCurrency, String companyCurrency) {
        String trimmed = trimToNull(rawCurrency);
        if (trimmed == null) {
            return companyCurrency;
        }
        if (!companyCurrency.equalsIgnoreCase(trimmed)) {
            throw new BusinessRuleException(
                    "UNSUPPORTED_CURRENCY",
                    "Currency must match company default currency: " + companyCurrency
            );
        }
        return companyCurrency;
    }

    BigDecimal resolveUnitPrice(
            BigDecimal explicitPrice,
            SupplierProductSummary supplierProduct,
            BigDecimal fallbackEstimatedPrice,
            ProductVariantSummary variant
    ) {
        if (explicitPrice != null) {
            if (explicitPrice.compareTo(BigDecimal.ZERO) < 0) {
                throw new BusinessRuleException("INVALID_UNIT_PRICE", "Unit price must zero or greater");
            }
            return MoneyConstants.normalizeStorageAmount(explicitPrice);
        }
        if (supplierProduct != null && supplierProduct.lastPurchasePrice() != null) {
            return MoneyConstants.normalizeStorageAmount(supplierProduct.lastPurchasePrice());
        }
        if (fallbackEstimatedPrice != null) {
            return MoneyConstants.normalizeStorageAmount(fallbackEstimatedPrice);
        }
        throw new BusinessRuleException(
                "UNIT_PRICE_REQUIRED",
                "Unit price is required for SKU " + variant.sku()
                        + " when no supplier-product default purchase price exists"
        );
    }

    PurchaseRequestStatus parsePurchaseRequestStatus(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return PurchaseRequestStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_PURCHASE_REQUEST_STATUS", "Invalid purchase request status: " + raw);
        }
    }

    PurchaseOrderStatus parsePurchaseOrderStatus(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return PurchaseOrderStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_PURCHASE_ORDER_STATUS", "Invalid purchase order status: " + raw);
        }
    }

    String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    String serializeSerials(List<String> serials) {
        if (serials == null || serials.isEmpty()) {
            return null;
        }
        return objectMapper.writeValueAsString(serials);
    }

    List<String> deserializeSerials(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return objectMapper.readValue(json, STRING_LIST_TYPE);
    }

    ProcurementPolicyView toPolicyView(CompanyProcurementPolicyEntity entity) {
        return new ProcurementPolicyView(
                entity.getId(),
                entity.getCompanyId(),
                entity.isApprovalRequired(),
                entity.getAutoApproveBelowAmount(),
                entity.isAllowCreatorSelfApproval(),
                entity.getUpdatedAt()
        );
    }

    PurchaseRequestView toRequestView(PurchaseRequestEntity entity) {
        return new PurchaseRequestView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getRequestNumber(),
                entity.getWarehouseId(),
                entity.getTitle(),
                entity.getNeededByDate(),
                entity.getStatus().name(),
                entity.getRequestedByUserId(),
                entity.getSubmittedAt(),
                entity.getApprovedAt(),
                entity.getCreatedAt()
        );
    }

    PurchaseRequestDetailView toRequestDetailView(
            PurchaseRequestEntity entity,
            List<PurchaseRequestItemEntity> items,
            List<ProcurementApprovalHistoryEntity> history
    ) {
        return new PurchaseRequestDetailView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getRequestNumber(),
                entity.getWarehouseId(),
                entity.getTitle(),
                entity.getJustification(),
                entity.getNeededByDate(),
                entity.getStatus().name(),
                entity.getRequestedByUserId(),
                entity.getSubmittedAt(),
                entity.getApprovedByUserId(),
                entity.getApprovedAt(),
                entity.getRejectedByUserId(),
                entity.getRejectedAt(),
                entity.getRejectionReason(),
                entity.getCancelledByUserId(),
                entity.getCancelledAt(),
                entity.getCancellationReason(),
                items.stream().map(this::toRequestItemView).toList(),
                history.stream().map(this::toApprovalHistoryView).toList(),
                entity.getCreatedAt()
        );
    }

    private PurchaseRequestItemView toRequestItemView(PurchaseRequestItemEntity entity) {
        return new PurchaseRequestItemView(
                entity.getId(),
                entity.getProductVariantId(),
                entity.getPreferredSupplierId(),
                entity.getSkuSnapshot(),
                entity.getProductNameSnapshot(),
                entity.getVariantNameSnapshot(),
                entity.getRequestedQuantity(),
                entity.getConvertedQuantity(),
                entity.remainingConvertibleQuantity(),
                entity.getEstimatedUnitPrice(),
                entity.getCurrency(),
                entity.getNotes()
        );
    }

    ApprovalHistoryView toApprovalHistoryView(ProcurementApprovalHistoryEntity entity) {
        return new ApprovalHistoryView(
                entity.getId(),
                entity.getDocumentType().name(),
                entity.getDocumentId(),
                entity.getAction().name(),
                entity.getDecisionNotes(),
                entity.getActorUserId(),
                entity.getActorType(),
                entity.getOccurredAt()
        );
    }

    PurchaseOrderView toOrderView(PurchaseOrderEntity entity) {
        return new PurchaseOrderView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getPoNumber(),
                entity.getSupplierId(),
                entity.getWarehouseId(),
                entity.getPurchaseRequestId(),
                entity.getSupplierCodeSnapshot(),
                entity.getSupplierNameSnapshot(),
                entity.getCurrency(),
                entity.getSubtotalAmount(),
                entity.getTotalAmount(),
                entity.getExpectedDeliveryDate(),
                entity.getStatus().name(),
                entity.getCreatedAt()
        );
    }

    PurchaseOrderItemView toOrderItemView(PurchaseOrderItemEntity entity) {
        return new PurchaseOrderItemView(
                entity.getId(),
                entity.getPurchaseRequestItemId(),
                entity.getProductVariantId(),
                entity.getSkuSnapshot(),
                entity.getSupplierSkuSnapshot(),
                entity.getProductNameSnapshot(),
                entity.getVariantNameSnapshot(),
                entity.getOrderedQuantity(),
                entity.getReceivedQuantity(),
                entity.remainingOpenQuantity(),
                entity.getRejectedQuantity(),
                entity.getShortDeliveredQuantity(),
                entity.getUnitPrice(),
                entity.getLineTotal(),
                entity.getNotes()
        );
    }

    PurchaseOrderDetailView toOrderDetailView(
            PurchaseOrderEntity entity,
            List<PurchaseOrderItemEntity> items,
            List<ProcurementApprovalHistoryEntity> history,
            List<GoodsReceiptEntity> receipts
    ) {
        return new PurchaseOrderDetailView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getPoNumber(),
                entity.getSupplierId(),
                entity.getWarehouseId(),
                entity.getPurchaseRequestId(),
                entity.getSupplierCodeSnapshot(),
                entity.getSupplierNameSnapshot(),
                entity.getCurrency(),
                entity.getSubtotalAmount(),
                entity.getTotalAmount(),
                entity.getExpectedDeliveryDate(),
                entity.getStatus().name(),
                entity.isApprovalRequiredSnapshot(),
                entity.getCreatedByUserId(),
                entity.getSubmittedAt(),
                entity.getApprovedByUserId(),
                entity.getApprovedAt(),
                entity.getRejectedByUserId(),
                entity.getRejectedAt(),
                entity.getRejectionReason(),
                entity.getCancelledByUserId(),
                entity.getCancelledAt(),
                entity.getCancellationReason(),
                entity.getNotes(),
                items.stream().map(this::toOrderItemView).toList(),
                history.stream().map(this::toApprovalHistoryView).toList(),
                receipts.stream().map(this::toReceiptProgressSummaryView).toList(),
                entity.getCreatedAt()
        );
    }

    ReceiptProgressSummaryView toReceiptProgressSummaryView(GoodsReceiptEntity r) {
        return new ReceiptProgressSummaryView(
                r.getId(),
                r.getReceiptNumber(),
                r.getSupplierDeliveryNote(),
                r.getInspectionStatus().name(),
                r.getReceivedByUserId(),
                r.getInspectedByUserId(),
                r.getReceivedAt()
        );
    }

    GoodsReceiptView toReceiptView(GoodsReceiptEntity receipt, List<GoodsReceiptItemEntity> items) {
        return toReceiptView(receipt, items, true);
    }

    GoodsReceiptView toReceiptView(
            GoodsReceiptEntity receipt,
            List<GoodsReceiptItemEntity> items,
            boolean includeCost
    ) {
        return new GoodsReceiptView(
                receipt.getId(),
                receipt.getCompanyId(),
                receipt.getReceiptNumber(),
                receipt.getPurchaseOrderId(),
                receipt.getSupplierId(),
                receipt.getWarehouseId(),
                receipt.getSupplierDeliveryNote(),
                receipt.getReceivedByUserId(),
                receipt.getInspectedByUserId(),
                receipt.getReceivedAt(),
                receipt.getInspectionStatus().name(),
                receipt.getNotes(),
                items.stream().map(item -> toReceiptItemView(item, includeCost)).toList(),
                receipt.getCreatedAt()
        );
    }

    private GoodsReceiptItemView toReceiptItemView(GoodsReceiptItemEntity item, boolean includeCost) {
        return new GoodsReceiptItemView(
                item.getId(),
                item.getPurchaseOrderItemId(),
                item.getProductVariantId(),
                item.getAcceptedQuantity(),
                item.getDamagedQuantity(),
                item.getQuarantinedQuantity(),
                item.getRejectedQuantity(),
                item.getShortDeliveredQuantity(),
                includeCost ? item.getUnitCost() : null,
                item.getCurrency(),
                item.getBatchNumber(),
                item.getManufactureDate(),
                item.getExpiryDate(),
                deserializeSerials(item.getAcceptedSerialsJson()),
                deserializeSerials(item.getDamagedSerialsJson()),
                deserializeSerials(item.getQuarantinedSerialsJson()),
                item.getInspectionOutcome().name(),
                item.getDiscrepancyReason(),
                item.getInventoryMovementId()
        );
    }

    ReceivablePurchaseOrderView toReceivableOrderView(PurchaseOrderEntity entity) {
        return new ReceivablePurchaseOrderView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getPoNumber(),
                entity.getSupplierId(),
                entity.getWarehouseId(),
                entity.getSupplierCodeSnapshot(),
                entity.getSupplierNameSnapshot(),
                entity.getExpectedDeliveryDate(),
                entity.getStatus().name(),
                entity.getCreatedAt()
        );
    }

    ReceivablePurchaseOrderDetailView toReceivableOrderDetailView(
            PurchaseOrderEntity entity,
            List<PurchaseOrderItemEntity> items
    ) {
        return new ReceivablePurchaseOrderDetailView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getPoNumber(),
                entity.getSupplierId(),
                entity.getWarehouseId(),
                entity.getSupplierCodeSnapshot(),
                entity.getSupplierNameSnapshot(),
                entity.getExpectedDeliveryDate(),
                entity.getStatus().name(),
                entity.getNotes(),
                items.stream().map(this::toReceivableOrderItemView).toList(),
                entity.getCreatedAt()
        );
    }

    private ReceivablePurchaseOrderItemView toReceivableOrderItemView(PurchaseOrderItemEntity entity) {
        return new ReceivablePurchaseOrderItemView(
                entity.getId(),
                entity.getProductVariantId(),
                entity.getSkuSnapshot(),
                entity.getSupplierSkuSnapshot(),
                entity.getProductNameSnapshot(),
                entity.getVariantNameSnapshot(),
                entity.getOrderedQuantity(),
                entity.getReceivedQuantity(),
                entity.remainingOpenQuantity(),
                entity.getRejectedQuantity(),
                entity.getShortDeliveredQuantity(),
                entity.getNotes()
        );
    }
}

