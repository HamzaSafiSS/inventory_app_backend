package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.fulfillment.application.FulfillmentDeliveryPort;
import com.company.inventory.fulfillment.domain.DispatchRecordEntity;
import com.company.inventory.fulfillment.domain.FulfillmentEntity;
import com.company.inventory.fulfillment.domain.FulfillmentStatus;
import com.company.inventory.fulfillment.domain.PickingTaskItemEntity;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
class JpaFulfillmentDeliveryAdapter implements FulfillmentDeliveryPort {

    private final FulfillmentRepository fulfillmentRepository;
    private final PickingTaskItemRepository pickingTaskItemRepository;
    private final DispatchRecordRepository dispatchRecordRepository;
    private final TenantContextPort tenantContextPort;

    JpaFulfillmentDeliveryAdapter(
            FulfillmentRepository fulfillmentRepository,
            PickingTaskItemRepository pickingTaskItemRepository,
            DispatchRecordRepository dispatchRecordRepository,
            TenantContextPort tenantContextPort
    ) {
        this.fulfillmentRepository = fulfillmentRepository;
        this.pickingTaskItemRepository = pickingTaskItemRepository;
        this.dispatchRecordRepository = dispatchRecordRepository;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional(readOnly = true)
    public FulfillmentDispatchView requireDispatchedFulfillment(UUID companyId, UUID fulfillmentId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        FulfillmentEntity fulfillment = fulfillmentRepository.findByIdAndCompanyId(fulfillmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Fulfillment", fulfillmentId));
        if (fulfillment.getStatus() != FulfillmentStatus.DISPATCHED) {
            throw new BusinessRuleException(
                    "FULFILLMENT_NOT_DISPATCHED",
                    "Delivery can only be created from a DISPATCHED fulfillment, current status: " + fulfillment.getStatus()
            );
        }
        return toDispatchView(companyId, fulfillment);
    }

    @Override
    @Transactional(readOnly = true)
    public List<FulfillmentDispatchView> listDispatchedFulfillmentsForOrder(UUID companyId, UUID salesOrderId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return fulfillmentRepository.findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, salesOrderId).stream()
                .filter(f -> f.getStatus() == FulfillmentStatus.DISPATCHED)
                .map(f -> toDispatchView(companyId, f))
                .toList();
    }

    private FulfillmentDispatchView toDispatchView(UUID companyId, FulfillmentEntity fulfillment) {
        DispatchRecordEntity dispatchRecord = dispatchRecordRepository
                .findByCompanyIdAndFulfillmentId(companyId, fulfillment.getId())
                .orElseThrow(() -> new BusinessRuleException(
                        "DISPATCH_RECORD_MISSING",
                        "Dispatched fulfillment " + fulfillment.getFulfillmentNumber() + " lacks a dispatch record"
                ));
        List<DispatchedItemView> items = pickingTaskItemRepository
                .findAllByCompanyIdAndFulfillmentIdOrderByCreatedAtAsc(companyId, fulfillment.getId())
                .stream()
                .filter(i -> i.getDispatchedQuantity().compareTo(BigDecimal.ZERO) > 0)
                .map(i -> new DispatchedItemView(
                        i.getId(),
                        i.getOrderItemId(),
                        i.getProductVariantId(),
                        i.getSkuSnapshot(),
                        i.getDispatchedQuantity()
                ))
                .toList();
        return new FulfillmentDispatchView(
                fulfillment.getId(),
                fulfillment.getCompanyId(),
                fulfillment.getFulfillmentNumber(),
                fulfillment.getSalesOrderId(),
                fulfillment.getWarehouseId(),
                fulfillment.getStatus().name(),
                fulfillment.getDispatchedAt(),
                dispatchRecord.getId(),
                dispatchRecord.getDispatchNumber(),
                dispatchRecord.getTotalDispatchedQuantity(),
                dispatchRecord.getCarrierReference(),
                items
        );
    }
}

