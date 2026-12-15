package com.company.inventory.returns.infrastructure;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.returns.application.ReturnsService.InspectionView;
import com.company.inventory.returns.application.ReturnsService.RefundItemView;
import com.company.inventory.returns.application.ReturnsService.RefundView;
import com.company.inventory.returns.application.ReturnsService.ReturnItemView;
import com.company.inventory.returns.application.ReturnsService.ReturnView;
import com.company.inventory.returns.domain.Disposition;
import com.company.inventory.returns.domain.RefundEntity;
import com.company.inventory.returns.domain.RefundItemEntity;
import com.company.inventory.returns.domain.RefundStatus;
import com.company.inventory.returns.domain.ReturnCondition;
import com.company.inventory.returns.domain.ReturnInspectionEntity;
import com.company.inventory.returns.domain.ReturnItemEntity;
import com.company.inventory.returns.domain.ReturnRequestEntity;
import com.company.inventory.returns.domain.ReturnStatus;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Component
class ReturnsSupportHelper {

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

    ReturnStatus parseReturnStatus(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return ReturnStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_RETURN_STATUS", "Unknown return status: " + trimmed);
        }
    }

    RefundStatus parseRefundStatus(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return RefundStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_REFUND_STATUS", "Unknown refund status: " + trimmed);
        }
    }

    ReturnCondition parseReturnCondition(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return ReturnCondition.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_RETURN_CONDITION", "Unknown return condition: " + trimmed);
        }
    }

    Disposition parseDisposition(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            throw new BadRequestException("INVALID_DISPOSITION", "A disposal disposition is required");
        }
        try {
            return Disposition.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_DISPOSITION", "Unknown disposition: " + trimmed);
        }
    }

    String generateNumber(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    ReturnView toReturnView(ReturnRequestEntity entity) {
        return new ReturnView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getReturnNumber(),
                entity.getSalesOrderId(),
                entity.getOrderNumberSnapshot(),
                entity.getCustomerId(),
                entity.getCustomerNameSnapshot(),
                entity.getReturnReason(),
                entity.getReturnStatus().name(),
                entity.getCurrency(),
                entity.getRequestedAt(),
                entity.getRequestedBy(),
                entity.getApprovedByUserId(),
                entity.getApprovedAt(),
                entity.getRejectedByUserId(),
                entity.getRejectedAt(),
                entity.getRejectionReason(),
                entity.getCompletedAt(),
                entity.getNotes(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    ReturnItemView toItemView(ReturnItemEntity item, List<ReturnInspectionEntity> inspections) {
        return toItemView(item, inspections, true);
    }

    ReturnItemView toItemView(
            ReturnItemEntity item,
            List<ReturnInspectionEntity> inspections,
            boolean includeCost
    ) {
        return new ReturnItemView(
                item.getId(),
                item.getSalesOrderItemId(),
                item.getProductVariantId(),
                item.getReceivingWarehouseId(),
                item.getSkuSnapshot(),
                item.getProductNameSnapshot(),
                item.getVariantNameSnapshot(),
                item.getRequestedQuantity(),
                item.getApprovedQuantity(),
                item.getReceivedQuantity(),
                item.getRestockedQuantity(),
                item.getDamagedQuantity(),
                item.getQuarantinedQuantity(),
                item.getRejectedQuantity(),
                item.getReturnCondition() != null ? item.getReturnCondition().name() : null,
                includeCost ? item.getOriginalUnitCost() : null,
                includeCost ? item.getOriginalCostLayerId() : null,
                item.getCurrency(),
                inspections.stream().map(this::toInspectionView).toList()
        );
    }

    InspectionView toInspectionView(ReturnInspectionEntity inspection) {
        return new InspectionView(
                inspection.getId(),
                inspection.getInspectionStatus().name(),
                inspection.getDisposition().name(),
                inspection.getAcceptedQuantity(),
                inspection.getDamagedQuantity(),
                inspection.getQuarantinedQuantity(),
                inspection.getRejectedQuantity(),
                inspection.getInspectionNotes(),
                inspection.getInspectedByUserId(),
                inspection.getInspectedAt()
        );
    }

    RefundView toRefundView(
            RefundEntity refund,
            String returnNumber,
            String orderNumber
    ) {
        return new RefundView(
                refund.getId(),
                refund.getCompanyId(),
                refund.getRefundReference(),
                refund.getReturnRequestId(),
                returnNumber,
                refund.getSalesOrderId(),
                orderNumber,
                refund.getCurrency(),
                refund.getRefundAmount(),
                refund.getRefundStatus().name(),
                refund.getPaymentReference(),
                refund.getApprovedByUserId(),
                refund.getApprovedAt(),
                refund.getSettledAt(),
                refund.getNotes(),
                refund.getCreatedAt(),
                refund.getUpdatedAt()
        );
    }

    RefundItemView toRefundItemView(RefundItemEntity item) {
        return new RefundItemView(
                item.getId(),
                item.getReturnItemId(),
                item.getQuantity(),
                item.getProductAmount(),
                item.getDiscountAdjustment(),
                item.getTaxAdjustment(),
                item.getShippingAdjustment(),
                item.getRefundAmount(),
                item.getCurrency()
        );
    }
}
