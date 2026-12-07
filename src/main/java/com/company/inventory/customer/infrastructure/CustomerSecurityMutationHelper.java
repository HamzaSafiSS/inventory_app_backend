package com.company.inventory.customer.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.customer.domain.CustomerAccountEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
class CustomerSecurityMutationHelper {

    private final CustomerAccountRepository customerAccountRepository;
    private final AuditEventPublisher auditEventPublisher;

    CustomerSecurityMutationHelper(
            CustomerAccountRepository customerAccountRepository,
            AuditEventPublisher auditEventPublisher
    ) {
        this.customerAccountRepository = customerAccountRepository;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    boolean recordFailedCustomerLoginAttempt(
            UUID customerAccountId,
            int maxAttempts,
            long lockoutMinutes,
            String ipAddress
    ) {
        CustomerAccountEntity account = customerAccountRepository.findById(customerAccountId).orElse(null);
        if (account == null) {
            return false;
        }
        Instant now = Instant.now();
        int attempts = account.recordFailedLogin(now, maxAttempts, lockoutMinutes);
        customerAccountRepository.saveAndFlush(account);
        boolean lockedNow = account.isCurrentlyLocked(now);
        if (lockedNow) {
            auditEventPublisher.recordImmediate(AuditEventRequest.failure(
                    null,
                    customerAccountId,
                    "CUSTOMER_PORTAL",
                    "CUSTOMER_ACCOUNT_LOCKED",
                    "CustomerAccount",
                    customerAccountId,
                    ipAddress,
                    "Customer portal account temporarily locked after " + attempts + " failed attempts"
            ));
        }
        return lockedNow;
    }
}

