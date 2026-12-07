package com.company.inventory.customer.infrastructure;

import com.company.inventory.customer.domain.CustomerAccountLinkEntity;
import com.company.inventory.customer.domain.CustomerLinkStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CustomerAccountLinkRepository extends JpaRepository<CustomerAccountLinkEntity, UUID> {

    List<CustomerAccountLinkEntity> findAllByCustomerAccountIdAndLinkStatusOrderByLinkedAtAsc(
            UUID customerAccountId,
            CustomerLinkStatus linkStatus
    );

    Optional<CustomerAccountLinkEntity> findByCustomerAccountIdAndCustomerIdAndLinkStatus(
            UUID customerAccountId,
            UUID customerId,
            CustomerLinkStatus linkStatus
    );

    boolean existsByCustomerAccountIdAndCustomerId(UUID customerAccountId, UUID customerId);
}

