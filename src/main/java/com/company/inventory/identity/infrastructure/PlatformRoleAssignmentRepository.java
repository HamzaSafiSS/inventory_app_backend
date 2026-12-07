package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.PlatformAssignmentStatus;
import com.company.inventory.identity.domain.PlatformRoleAssignmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface PlatformRoleAssignmentRepository extends JpaRepository<PlatformRoleAssignmentEntity, UUID> {

    List<PlatformRoleAssignmentEntity> findAllByUserIdAndStatus(UUID userId, PlatformAssignmentStatus status);

    boolean existsByUserIdAndStatus(UUID userId, PlatformAssignmentStatus status);
}

