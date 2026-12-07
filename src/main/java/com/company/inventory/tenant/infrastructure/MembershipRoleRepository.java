package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.domain.MembershipRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

interface MembershipRoleRepository extends JpaRepository<MembershipRoleEntity, UUID> {

    List<MembershipRoleEntity> findAllByMembershipId(UUID membershipId);

    List<MembershipRoleEntity> findAllByMembershipIdIn(Collection<UUID> membershipIds);

    List<MembershipRoleEntity> findAllByCompanyIdAndMembershipId(UUID companyId, UUID membershipId);

    void deleteAllByCompanyIdAndMembershipId(UUID companyId, UUID membershipId);
}

