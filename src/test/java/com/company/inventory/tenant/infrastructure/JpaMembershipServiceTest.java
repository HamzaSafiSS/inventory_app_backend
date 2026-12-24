package com.company.inventory.tenant.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.tenant.application.CompanyMembershipView;
import com.company.inventory.tenant.application.SystemRoleCodes;
import com.company.inventory.tenant.application.TenantContextPort;
import com.company.inventory.tenant.domain.MembershipEntity;
import com.company.inventory.tenant.domain.MembershipRoleEntity;
import com.company.inventory.tenant.domain.MembershipStatus;
import com.company.inventory.tenant.domain.RoleEntity;
import com.company.inventory.tenant.domain.RoleScope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JpaMembershipServiceTest {

    @Mock
    private MembershipRepository membershipRepository;
    @Mock
    private MembershipRoleRepository membershipRoleRepository;
    @Mock
    private CompanyRepository companyRepository;
    @Mock
    private RoleRepository roleRepository;
    @Mock
    private RolePermissionRepository rolePermissionRepository;
    @Mock
    private PermissionRepository permissionRepository;
    @Mock
    private TenantContextPort tenantContextPort;
    @Mock
    private AuditEventPublisher auditEventPublisher;

    private JpaMembershipService service;

    private UUID companyId;
    private UUID actorUserId;

    @BeforeEach
    void setUp() {
        service = new JpaMembershipService(
                membershipRepository,
                membershipRoleRepository,
                companyRepository,
                roleRepository,
                rolePermissionRepository,
                permissionRepository,
                tenantContextPort,
                auditEventPublisher
        );
        companyId = UUID.randomUUID();
        actorUserId = UUID.randomUUID();
    }

    @Test
    void listsOnlySubordinateMembershipsForCompanyAdministratorAndAllForOwner() {
        Pageable pageable = PageRequest.of(0, 20);
        UUID staffMembershipId = UUID.randomUUID();
        UUID staffUserId = UUID.randomUUID();
        MembershipEntity staffMembership = new MembershipEntity(
                companyId, staffUserId, MembershipStatus.ACTIVE, Instant.now(), actorUserId
        );
        ReflectionTestUtils.setField(staffMembership, "id", staffMembershipId);

        UUID staffRoleId = UUID.randomUUID();
        RoleEntity staffRole = new RoleEntity(
                null, SystemRoleCodes.WAREHOUSE_STAFF, "Warehouse Staff", null, RoleScope.COMPANY, true
        );
        ReflectionTestUtils.setField(staffRole, "id", staffRoleId);

        when(membershipRepository.findAllByCompanyIdExcludingRoles(
                eq(companyId),
                eq(Set.of(
                        SystemRoleCodes.SUPER_ADMINISTRATOR,
                        SystemRoleCodes.COMPANY_OWNER,
                        SystemRoleCodes.COMPANY_ADMINISTRATOR
                )),
                eq(false),
                eq(pageable)
        )).thenReturn(new PageImpl<>(List.of(staffMembership), pageable, 1));
        when(membershipRoleRepository.findAllByMembershipIdIn(List.of(staffMembershipId)))
                .thenReturn(List.of(new MembershipRoleEntity(companyId, staffMembershipId, staffRoleId, actorUserId, Instant.now())));
        when(roleRepository.findAllByIdIn(Set.of(staffRoleId))).thenReturn(List.of(staffRole));

        PagedResponse<CompanyMembershipView> adminVisible = service.listVisibleCompanyMemberships(
                companyId, Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR), pageable
        );
        assertThat(adminVisible.totalElements()).isEqualTo(1);
        assertThat(adminVisible.items().get(0).roles()).containsExactly(SystemRoleCodes.WAREHOUSE_STAFF);

        when(membershipRepository.findAllByCompanyIdExcludingRoles(
                eq(companyId),
                eq(Set.of(SystemRoleCodes.SUPER_ADMINISTRATOR)),
                eq(false),
                eq(pageable)
        )).thenReturn(new PageImpl<>(List.of(staffMembership), pageable, 1));

        PagedResponse<CompanyMembershipView> ownerVisible = service.listVisibleCompanyMemberships(
                companyId, Set.of(SystemRoleCodes.COMPANY_OWNER), pageable
        );
        assertThat(ownerVisible.totalElements()).isEqualTo(1);
    }

    @Test
    void rejectsCompanyAdministratorActivatingDeactivatingOrChangingRolesOfOwnerOrPeerAdmin() {
        UUID ownerMembershipId = UUID.randomUUID();
        UUID ownerUserId = UUID.randomUUID();
        MembershipEntity ownerMembership = new MembershipEntity(
                companyId, ownerUserId, MembershipStatus.ACTIVE, Instant.now(), ownerUserId
        );
        ReflectionTestUtils.setField(ownerMembership, "id", ownerMembershipId);

        UUID ownerRoleId = UUID.randomUUID();
        RoleEntity ownerRole = new RoleEntity(
                null, SystemRoleCodes.COMPANY_OWNER, "Company Owner", null, RoleScope.COMPANY, true
        );
        ReflectionTestUtils.setField(ownerRole, "id", ownerRoleId);

        when(membershipRepository.findByIdAndCompanyId(ownerMembershipId, companyId))
                .thenReturn(Optional.of(ownerMembership));
        when(membershipRoleRepository.findAllByCompanyIdAndMembershipId(companyId, ownerMembershipId))
                .thenReturn(List.of(new MembershipRoleEntity(companyId, ownerMembershipId, ownerRoleId, ownerUserId, Instant.now())));
        when(roleRepository.findAllByIdIn(Set.of(ownerRoleId))).thenReturn(List.of(ownerRole));

        Set<String> adminRoles = Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR);
        assertThatThrownBy(() -> service.deactivateMembership(companyId, ownerMembershipId, actorUserId, adminRoles, "127.0.0.1"))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.activateMembership(companyId, ownerMembershipId, actorUserId, adminRoles, "127.0.0.1"))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.replaceMembershipRoles(
                companyId, ownerMembershipId, Set.of(UUID.randomUUID()), actorUserId, adminRoles, Set.of("ROLE_MANAGE"), "127.0.0.1"
        )).isInstanceOf(ForbiddenException.class);

        verify(auditEventPublisher, org.mockito.Mockito.times(3)).recordImmediate(any());
    }
}

