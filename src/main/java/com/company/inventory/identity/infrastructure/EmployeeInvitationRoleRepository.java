package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.EmployeeInvitationRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface EmployeeInvitationRoleRepository extends JpaRepository<EmployeeInvitationRoleEntity, UUID> {

    List<EmployeeInvitationRoleEntity> findAllByCompanyIdAndInvitationId(UUID companyId, UUID invitationId);

    List<EmployeeInvitationRoleEntity> findAllByCompanyIdAndInvitationIdIn(UUID companyId, Collection<UUID> invitationIds);
}

