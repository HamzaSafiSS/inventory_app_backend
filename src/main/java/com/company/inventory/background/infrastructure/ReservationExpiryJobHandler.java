package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.BackgroundJobContext;
import com.company.inventory.background.application.BackgroundJobHandler;
import com.company.inventory.inventory.application.InventoryOperationsPort;
import com.company.inventory.order.application.OrderMaintenancePort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.TenantContextPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

/**
 * Periodically expires stale online order reservations and standalone stock reservations across
 * active companies. Each company runs in an isolated {@code REQUIRES_NEW} transaction with an
 * explicit tenant RLS context so one company's context or error never leaks into another.
 */
@Component
class ReservationExpiryJobHandler implements BackgroundJobHandler {

    static final String JOB_TYPE = "MAINTENANCE_RESERVATION_EXPIRY";
    private static final Logger log = LoggerFactory.getLogger(ReservationExpiryJobHandler.class);

    private final CompanyManagementPort companyManagementPort;
    private final OrderMaintenancePort orderMaintenancePort;
    private final InventoryOperationsPort inventoryOperationsPort;
    private final TenantContextPort tenantContextPort;
    private final TransactionTemplate requiresNewTx;

    ReservationExpiryJobHandler(
            CompanyManagementPort companyManagementPort,
            OrderMaintenancePort orderMaintenancePort,
            InventoryOperationsPort inventoryOperationsPort,
            TenantContextPort tenantContextPort,
            PlatformTransactionManager transactionManager
    ) {
        this.companyManagementPort = companyManagementPort;
        this.orderMaintenancePort = orderMaintenancePort;
        this.inventoryOperationsPort = inventoryOperationsPort;
        this.tenantContextPort = tenantContextPort;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public String jobType() {
        return JOB_TYPE;
    }

    @Override
    public void execute(BackgroundJobContext context) {
        List<UUID> companyIds = requiresNewTx.execute(status -> companyManagementPort.findActiveCompanyIds());
        if (companyIds == null || companyIds.isEmpty()) {
            return;
        }
        int totalOrdersExpired = 0;
        int totalReservationsExpired = 0;
        for (UUID companyId : companyIds) {
            try {
                int[] counts = requiresNewTx.execute(status -> {
                    tenantContextPort.applyTransactionRlsScope("BACKGROUND_WORKER");
                    tenantContextPort.applyTransactionTenantContext(companyId);
                    int orders = orderMaintenancePort.expireStaleOnlineOrdersForCompany(companyId, null, "SYSTEM");
                    int reservations = inventoryOperationsPort.expireStaleReservations(companyId, null, "SYSTEM");
                    return new int[]{orders, reservations};
                });
                if (counts != null) {
                    totalOrdersExpired += counts[0];
                    totalReservationsExpired += counts[1];
                }
            } catch (RuntimeException ex) {
                log.warn("Reservation expiry failed for company {}: {}",
                        companyId, BackgroundJobWorker.safeError(ex));
            }
        }
        if (totalOrdersExpired > 0 || totalReservationsExpired > 0) {
            log.info("Scheduled expiry completed: expiredOrders={}, expiredReservations={}",
                    totalOrdersExpired, totalReservationsExpired);
        }
    }
}

