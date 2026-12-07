package com.company.inventory.audit.infrastructure;

import com.company.inventory.audit.domain.AuditEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

interface AuditEventRepository extends JpaRepository<AuditEventEntity, UUID>, JpaSpecificationExecutor<AuditEventEntity> {

    Optional<AuditEventEntity> findByIdAndCompanyId(UUID id, UUID companyId);
}

