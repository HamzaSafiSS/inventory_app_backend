package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.MembershipEntity;
import com.company.inventory.tenant.domain.MembershipStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

interface MembershipRepository extends JpaRepository<MembershipEntity, UUID> {

    List<MembershipEntity> findAllByUserIdOrderByCreatedAtAsc(UUID userId);

    List<MembershipEntity> findAllByUserIdAndStatusOrderByCreatedAtAsc(UUID userId, MembershipStatus status);

    Optional<MembershipEntity> findByUserIdAndCompanyId(UUID userId, UUID companyId);

    Optional<MembershipEntity> findByIdAndCompanyId(UUID id, UUID companyId);

    boolean existsByIdAndCompanyId(UUID id, UUID companyId);

    Page<MembershipEntity> findAllByCompanyId(UUID companyId, Pageable pageable);
}

