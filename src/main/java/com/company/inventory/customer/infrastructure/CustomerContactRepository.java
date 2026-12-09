package com.company.inventory.customer.infrastructure;

import com.company.inventory.customer.domain.CustomerContactEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CustomerContactRepository extends JpaRepository<CustomerContactEntity, UUID> {

    List<CustomerContactEntity> findAllByCompanyIdAndCustomerIdOrderByIsPrimaryContactDescCreatedAtAsc(
            UUID companyId,
            UUID customerId
    );

    Optional<CustomerContactEntity> findByIdAndCompanyIdAndCustomerId(UUID id, UUID companyId, UUID customerId);

    Optional<CustomerContactEntity> findByCompanyIdAndCustomerIdAndIsPrimaryContactTrue(UUID companyId, UUID customerId);
}

