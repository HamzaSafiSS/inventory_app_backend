package com.company.inventory.payment.infrastructure;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.payment.application.PaymentRefundPort;
import com.company.inventory.payment.domain.PaymentAllocationEntity;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
class JpaPaymentRefundAdapter implements PaymentRefundPort {

    private final PaymentAllocationRepository allocationRepository;
    private final TenantContextPort tenantContextPort;

    JpaPaymentRefundAdapter(
            PaymentAllocationRepository allocationRepository,
            TenantContextPort tenantContextPort
    ) {
        this.allocationRepository = allocationRepository;
        this.tenantContextPort = tenantContextPort;
    }

    @Override
    @Transactional(readOnly = true)
    public OrderPaidAmountView getOrderPaidAmount(UUID companyId, UUID salesOrderId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        List<PaymentAllocationEntity> allocations =
                allocationRepository.findAllByCompanyIdAndSalesOrderIdOrderByAllocatedAtAsc(companyId, salesOrderId);
        BigDecimal total = BigDecimal.ZERO;
        String currency = null;
        for (PaymentAllocationEntity allocation : allocations) {
            total = total.add(allocation.getAllocatedAmount());
            if (currency == null) {
                currency = allocation.getCurrency();
            }
        }
        return new OrderPaidAmountView(
                salesOrderId,
                currency != null ? currency : MoneyConstants.DEFAULT_CURRENCY_CODE,
                MoneyConstants.normalizeStorageAmount(total)
        );
    }
}
