package com.company.inventory.customer.infrastructure;

import com.company.inventory.customer.domain.CustomerEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

interface CustomerRepository extends JpaRepository<CustomerEntity, UUID>, JpaSpecificationExecutor<CustomerEntity> {

    Page<CustomerEntity> findAllByCompanyId(UUID companyId, Pageable pageable);

    Optional<CustomerEntity> findByIdAndCompanyId(UUID id, UUID companyId);
}
