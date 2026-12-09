package com.company.inventory.customer.infrastructure;

import com.company.inventory.customer.domain.CustomerAddressEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface CustomerAddressRepository extends JpaRepository<CustomerAddressEntity, UUID> {

    List<CustomerAddressEntity> findAllByCompanyIdAndCustomerIdOrderByIsDefaultDescCreatedAtAsc(
            UUID companyId,
            UUID customerId
    );

    Optional<CustomerAddressEntity> findByIdAndCompanyIdAndCustomerId(UUID id, UUID companyId, UUID customerId);

    Optional<CustomerAddressEntity> findByCompanyIdAndCustomerIdAndIsDefaultTrue(UUID companyId, UUID customerId);
}

