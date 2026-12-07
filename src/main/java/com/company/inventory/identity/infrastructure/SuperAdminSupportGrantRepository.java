package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.SuperAdminSupportGrantEntity;
import com.company.inventory.identity.domain.SupportGrantStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

interface SuperAdminSupportGrantRepository extends JpaRepository<SuperAdminSupportGrantEntity, UUID> {

    Optional<SuperAdminSupportGrantEntity> findFirstBySuperAdminUserIdAndCompanyIdAndStatusAndExpiresAtAfterOrderByGrantedAtDesc(
            UUID superAdminUserId,
            UUID companyId,
            SupportGrantStatus status,
            Instant now
    );
}

