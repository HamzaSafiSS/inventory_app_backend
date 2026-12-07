package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.domain.EmployeeInvitationLocationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface EmployeeInvitationLocationRepository extends JpaRepository<EmployeeInvitationLocationEntity, UUID> {

    List<EmployeeInvitationLocationEntity> findAllByCompanyIdAndInvitationId(UUID companyId, UUID invitationId);

    List<EmployeeInvitationLocationEntity> findAllByCompanyIdAndInvitationIdIn(UUID companyId, Collection<UUID> invitationIds);
}

