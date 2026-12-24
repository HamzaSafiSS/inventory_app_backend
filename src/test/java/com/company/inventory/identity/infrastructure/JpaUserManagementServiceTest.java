package com.company.inventory.identity.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.identity.application.AccountActivationPort;
import com.company.inventory.identity.application.AuthNotificationPort;
import com.company.inventory.identity.application.PasswordSecurityPort;
import com.company.inventory.identity.application.UserManagementService;
import com.company.inventory.identity.domain.AccountStatus;
import com.company.inventory.identity.domain.PlatformAssignmentStatus;
import com.company.inventory.identity.domain.UserEntity;
import com.company.inventory.organization.application.LocationScopePort;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyMembershipView;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.ResolvedMembershipAuthorization;
import com.company.inventory.tenant.application.SystemRoleCodes;
import com.company.inventory.tenant.application.TenantContextPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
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
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class JpaUserManagementServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    @Mock
    private MembershipService membershipService;
    @Mock
    private CompanyManagementPort companyManagementPort;
    @Mock
    private LocationScopePort locationScopePort;
    @Mock
    private PasswordSecurityPort passwordSecurityPort;
    @Mock
    private AccountActivationPort accountActivationPort;
    @Mock
    private AuthNotificationPort authNotificationPort;
    @Mock
    private TenantContextPort tenantContextPort;
    @Mock
    private AuditEventPublisher auditEventPublisher;

    private JpaUserManagementService service;

    private UUID ownerId;
    private UUID companyId;
    private UUID adminRoleId;

    @BeforeEach
    void setUp() {
        service = new JpaUserManagementService(
                userRepository,
                platformRoleAssignmentRepository,
                membershipService,
                companyManagementPort,
                locationScopePort,
                passwordSecurityPort,
                accountActivationPort,
                authNotificationPort,
                tenantContextPort,
                auditEventPublisher
        );
        ownerId = UUID.randomUUID();
        companyId = UUID.randomUUID();
        adminRoleId = UUID.randomUUID();
    }

    @Test
    void createsAndAssignsNewCompanyAdministratorWithInitialPasswordForExistingCompany() {
        AuthenticatedPrincipal ownerPrincipal = ownerPrincipal(null);
        mockActiveCompanyAndOwnerMembership(ownerPrincipal.principalId(), companyId);
        when(membershipService.resolveCompanyRoleIdsByCodes(companyId, Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)))
                .thenReturn(Set.of(adminRoleId));
        when(userRepository.findByEmailIgnoreCase("hana.admin@acme.et")).thenReturn(Optional.empty());
        when(passwordSecurityPort.hashPassword("AdminPass!2026")).thenReturn("$2a$10$hashed");

        UUID newUserId = UUID.randomUUID();
        when(userRepository.save(any(UserEntity.class))).thenAnswer(inv -> {
            UserEntity entity = inv.getArgument(0);
            ReflectionTestUtils.setField(entity, "id", newUserId);
            return entity;
        });

        UUID membershipId = UUID.randomUUID();
        when(membershipService.provisionMembership(
                eq(companyId),
                eq(newUserId),
                eq(Set.of(adminRoleId)),
                eq(ownerId),
                eq(false),
                eq(Set.of(SystemRoleCodes.COMPANY_OWNER)),
                eq(Set.of("USER_MANAGE")),
                eq("127.0.0.1")
        )).thenReturn(new CompanyMembershipView(
                membershipId,
                newUserId,
                companyId,
                "ACTIVE",
                Instant.now(),
                null,
                Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)
        ));

        UserManagementService.CompanyUserView created = service.createCompanyAdministrator(
                ownerPrincipal,
                companyId,
                new UserManagementService.CreateCompanyAdministratorCommand(
                        "Hana Tesfaye",
                        "Hana.Admin@acme.et",
                        "+251911223344",
                        "AdminPass!2026",
                        false
                ),
                "127.0.0.1"
        );

        assertThat(created.userId()).isEqualTo(newUserId);
        assertThat(created.companyId()).isEqualTo(companyId);
        assertThat(created.membershipId()).isEqualTo(membershipId);
        assertThat(created.email()).isEqualTo("hana.admin@acme.et");
        assertThat(created.accountStatus()).isEqualTo("ACTIVE");
        assertThat(created.membershipStatus()).isEqualTo("ACTIVE");
        assertThat(created.roles()).containsExactly(SystemRoleCodes.COMPANY_ADMINISTRATOR);
        verify(auditEventPublisher).record(any());
    }

    @Test
    void createsPendingActivationCompanyAdministratorWhenActivationTokenRequested() {
        AuthenticatedPrincipal ownerPrincipal = ownerPrincipal(UUID.randomUUID()); // active company is a different company
        mockActiveCompanyAndOwnerMembership(ownerPrincipal.principalId(), companyId);
        when(membershipService.resolveCompanyRoleIdsByCodes(companyId, Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)))
                .thenReturn(Set.of(adminRoleId));
        when(userRepository.findByEmailIgnoreCase("invite.admin@acme.et")).thenReturn(Optional.empty());

        UUID newUserId = UUID.randomUUID();
        when(userRepository.save(any(UserEntity.class))).thenAnswer(inv -> {
            UserEntity entity = inv.getArgument(0);
            ReflectionTestUtils.setField(entity, "id", newUserId);
            return entity;
        });
        when(accountActivationPort.createActivationToken("INTERNAL_USER", newUserId)).thenReturn("act-tok-123");
        when(membershipService.provisionMembership(any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
                .thenReturn(new CompanyMembershipView(
                        UUID.randomUUID(),
                        newUserId,
                        companyId,
                        "ACTIVE",
                        Instant.now(),
                        null,
                        Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)
                ));

        UserManagementService.CompanyUserView created = service.createCompanyAdministrator(
                ownerPrincipal,
                companyId,
                new UserManagementService.CreateCompanyAdministratorCommand(
                        "Abel Admin",
                        "invite.admin@acme.et",
                        null,
                        null,
                        true
                ),
                "127.0.0.1"
        );

        assertThat(created.accountStatus()).isEqualTo("PENDING_ACTIVATION");
        verify(authNotificationPort).sendAccountActivationToken(
                "INTERNAL_USER", newUserId, "invite.admin@acme.et", "act-tok-123"
        );
    }

    @Test
    void assignsExistingNonMemberUserAsCompanyAdministrator() {
        AuthenticatedPrincipal ownerPrincipal = ownerPrincipal(companyId);
        mockActiveCompanyAndOwnerMembership(ownerPrincipal.principalId(), companyId);
        when(membershipService.resolveCompanyRoleIdsByCodes(companyId, Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)))
                .thenReturn(Set.of(adminRoleId));

        UUID existingUserId = UUID.randomUUID();
        UserEntity existingUser = new UserEntity(
                "Existing User",
                "existing@group.et",
                null,
                "$2a$10$hash",
                AccountStatus.ACTIVE,
                true
        );
        ReflectionTestUtils.setField(existingUser, "id", existingUserId);

        when(userRepository.findByEmailIgnoreCase("existing@group.et")).thenReturn(Optional.of(existingUser));
        when(platformRoleAssignmentRepository.existsByUserIdAndStatus(existingUserId, PlatformAssignmentStatus.ACTIVE))
                .thenReturn(false);
        when(membershipService.findUserMembershipInCompany(existingUserId, companyId)).thenReturn(Optional.empty());
        when(membershipService.provisionMembership(any(), any(), any(), any(), anyBoolean(), any(), any(), any()))
                .thenReturn(new CompanyMembershipView(
                        UUID.randomUUID(),
                        existingUserId,
                        companyId,
                        "ACTIVE",
                        Instant.now(),
                        null,
                        Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)
                ));

        UserManagementService.CompanyUserView result = service.createCompanyAdministrator(
                ownerPrincipal,
                companyId,
                new UserManagementService.CreateCompanyAdministratorCommand(
                        "Existing User",
                        "existing@group.et",
                        null,
                        null,
                        false
                ),
                "127.0.0.1"
        );

        assertThat(result.userId()).isEqualTo(existingUserId);
        assertThat(result.roles()).containsExactly(SystemRoleCodes.COMPANY_ADMINISTRATOR);
    }

    @Test
    void rejectsNonOwnersAndCrossCompanyNonOwnerAndPlatformUsersAndExistingMembers() {
        AuthenticatedPrincipal nonOwner = new AuthenticatedPrincipal(
                UUID.randomUUID(), "admin@acme.et", "Admin", "INTERNAL_USER",
                UUID.randomUUID(), companyId, UUID.randomUUID(),
                Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR), Set.of("USER_MANAGE"),
                Set.of(), Set.of(), true, false
        );

        assertThatThrownBy(() -> service.createCompanyAdministrator(
                nonOwner,
                companyId,
                new UserManagementService.CreateCompanyAdministratorCommand("A", "a@acme.et", null, "1234", false),
                "127.0.0.1"
        )).isInstanceOf(ForbiddenException.class);

        AuthenticatedPrincipal ownerInOtherCompany = ownerPrincipal(UUID.randomUUID());
        when(companyManagementPort.requireActiveCompany(companyId)).thenReturn(
                new CompanyView(companyId, "ACME", "Acme", null, null, null, null, null, null, "ETB", "en", "ACTIVE", Instant.now())
        );
        when(membershipService.requireActiveMembership(ownerId, companyId))
                .thenReturn(new ResolvedMembershipAuthorization(
                        UUID.randomUUID(), companyId, "ACME", "Acme",
                        Set.of(SystemRoleCodes.WAREHOUSE_STAFF), Set.of("INVENTORY_VIEW")
                ));

        assertThatThrownBy(() -> service.createCompanyAdministrator(
                ownerInOtherCompany,
                companyId,
                new UserManagementService.CreateCompanyAdministratorCommand("A", "a@acme.et", null, "1234", false),
                "127.0.0.1"
        )).isInstanceOf(ForbiddenException.class);

        // Super Admin user cannot be assigned as Company Administrator
        mockActiveCompanyAndOwnerMembership(ownerId, companyId);
        when(membershipService.resolveCompanyRoleIdsByCodes(companyId, Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)))
                .thenReturn(Set.of(adminRoleId));
        UUID superUserId = UUID.randomUUID();
        UserEntity superUser = new UserEntity("Root", "root@platform.et", null, "$2a$10$hash", AccountStatus.ACTIVE, true);
        ReflectionTestUtils.setField(superUser, "id", superUserId);
        when(userRepository.findByEmailIgnoreCase("root@platform.et")).thenReturn(Optional.of(superUser));
        when(platformRoleAssignmentRepository.existsByUserIdAndStatus(superUserId, PlatformAssignmentStatus.ACTIVE))
                .thenReturn(true);

        assertThatThrownBy(() -> service.createCompanyAdministrator(
                ownerInOtherCompany,
                companyId,
                new UserManagementService.CreateCompanyAdministratorCommand("Root", "root@platform.et", null, "1234", false),
                "127.0.0.1"
        )).isInstanceOf(BusinessRuleException.class);

        // Existing member of the same company gets ConflictException
        UUID memberUserId = UUID.randomUUID();
        UserEntity memberUser = new UserEntity("Member", "member@acme.et", null, "$2a$10$hash", AccountStatus.ACTIVE, true);
        ReflectionTestUtils.setField(memberUser, "id", memberUserId);
        when(userRepository.findByEmailIgnoreCase("member@acme.et")).thenReturn(Optional.of(memberUser));
        when(platformRoleAssignmentRepository.existsByUserIdAndStatus(memberUserId, PlatformAssignmentStatus.ACTIVE))
                .thenReturn(false);
        when(membershipService.findUserMembershipInCompany(memberUserId, companyId))
                .thenReturn(Optional.of(new CompanyMembershipView(
                        UUID.randomUUID(), memberUserId, companyId, "ACTIVE", Instant.now(), null, Set.of(SystemRoleCodes.WAREHOUSE_STAFF)
                )));

        assertThatThrownBy(() -> service.createCompanyAdministrator(
                ownerInOtherCompany,
                companyId,
                new UserManagementService.CreateCompanyAdministratorCommand("Member", "member@acme.et", null, "1234", false),
                "127.0.0.1"
        )).isInstanceOf(ConflictException.class);
    }

    @Test
    void listsOnlyCompanyAdministratorsForOwnedCompany() {
        AuthenticatedPrincipal ownerPrincipal = ownerPrincipal(companyId);
        mockActiveCompanyAndOwnerMembership(ownerId, companyId);

        UUID adminUserId = UUID.randomUUID();
        UUID staffUserId = UUID.randomUUID();
        UserEntity adminUser = new UserEntity("Admin User", "admin@acme.et", null, "$2a$10$h", AccountStatus.ACTIVE, true);
        ReflectionTestUtils.setField(adminUser, "id", adminUserId);

        when(membershipService.listCompanyMemberships(eq(companyId), any()))
                .thenReturn(new PagedResponse<>(
                        List.of(
                                new CompanyMembershipView(UUID.randomUUID(), ownerId, companyId, "ACTIVE", Instant.now(), null, Set.of(SystemRoleCodes.COMPANY_OWNER)),
                                new CompanyMembershipView(UUID.randomUUID(), adminUserId, companyId, "ACTIVE", Instant.now(), null, Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)),
                                new CompanyMembershipView(UUID.randomUUID(), staffUserId, companyId, "ACTIVE", Instant.now(), null, Set.of(SystemRoleCodes.WAREHOUSE_STAFF))
                        ),
                        0, 100, 3, 1
                ));
        when(userRepository.findAllByIdIn(List.of(adminUserId))).thenReturn(List.of(adminUser));

        List<UserManagementService.CompanyUserView> admins = service.listCompanyAdministrators(ownerPrincipal, companyId);
        assertThat(admins).hasSize(1);
        assertThat(admins.get(0).email()).isEqualTo("admin@acme.et");
        assertThat(admins.get(0).roles()).containsExactly(SystemRoleCodes.COMPANY_ADMINISTRATOR);
    }

    @Test
    void companyAdministratorListsAndManagesOnlyUsersBelowRoleInHierarchy() {
        UUID adminUserId = UUID.randomUUID();
        AuthenticatedPrincipal adminPrincipal = new AuthenticatedPrincipal(
                adminUserId,
                "admin@acme.et",
                "Company Admin",
                "INTERNAL_USER",
                UUID.randomUUID(),
                companyId,
                UUID.randomUUID(),
                Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR),
                Set.of("USER_VIEW", "USER_MANAGE"),
                Set.of(),
                Set.of(),
                true,
                false
        );

        UUID staffUserId = UUID.randomUUID();
        UserEntity staffUser = new UserEntity("Staff User", "staff@acme.et", null, "$2a$10$h", AccountStatus.ACTIVE, true);
        ReflectionTestUtils.setField(staffUser, "id", staffUserId);
        Pageable pageable = PageRequest.of(0, 20);

        when(membershipService.listVisibleCompanyMemberships(
                companyId, Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR), pageable
        )).thenReturn(new PagedResponse<>(
                List.of(new CompanyMembershipView(
                        UUID.randomUUID(), staffUserId, companyId, "ACTIVE", Instant.now(), null,
                        Set.of(SystemRoleCodes.WAREHOUSE_STAFF)
                )),
                0, 20, 1, 1
        ));
        when(userRepository.findAllByIdIn(List.of(staffUserId))).thenReturn(List.of(staffUser));

        PagedResponse<UserManagementService.CompanyUserView> listed = service.listCompanyUsers(adminPrincipal, pageable);
        assertThat(listed.totalElements()).isEqualTo(1);
        assertThat(listed.items()).hasSize(1);
        assertThat(listed.items().get(0).email()).isEqualTo("staff@acme.et");

        // Direct get/update of Company Owner or peer Company Administrator is denied
        when(membershipService.findUserMembershipInCompany(ownerId, companyId))
                .thenReturn(Optional.of(new CompanyMembershipView(
                        UUID.randomUUID(), ownerId, companyId, "ACTIVE", Instant.now(), null,
                        Set.of(SystemRoleCodes.COMPANY_OWNER)
                )));
        assertThatThrownBy(() -> service.getCompanyUser(adminPrincipal, ownerId))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.updateCompanyUser(
                adminPrincipal,
                ownerId,
                new UserManagementService.UpdateCompanyUserCommand("Hacked", null, null),
                "127.0.0.1"
        )).isInstanceOf(ForbiddenException.class);

        UUID peerAdminId = UUID.randomUUID();
        when(membershipService.findUserMembershipInCompany(peerAdminId, companyId))
                .thenReturn(Optional.of(new CompanyMembershipView(
                        UUID.randomUUID(), peerAdminId, companyId, "ACTIVE", Instant.now(), null,
                        Set.of(SystemRoleCodes.COMPANY_ADMINISTRATOR)
                )));
        assertThatThrownBy(() -> service.getCompanyUser(adminPrincipal, peerAdminId))
                .isInstanceOf(ForbiddenException.class);

        // Direct get of subordinate user succeeds
        when(membershipService.findUserMembershipInCompany(staffUserId, companyId))
                .thenReturn(Optional.of(new CompanyMembershipView(
                        UUID.randomUUID(), staffUserId, companyId, "ACTIVE", Instant.now(), null,
                        Set.of(SystemRoleCodes.WAREHOUSE_STAFF)
                )));
        when(userRepository.findById(staffUserId)).thenReturn(Optional.of(staffUser));
        UserManagementService.CompanyUserView staffView = service.getCompanyUser(adminPrincipal, staffUserId);
        assertThat(staffView.email()).isEqualTo("staff@acme.et");
    }

    private AuthenticatedPrincipal ownerPrincipal(UUID activeCompanyId) {
        return new AuthenticatedPrincipal(
                ownerId,
                "owner@acme.et",
                "Owner",
                "INTERNAL_USER",
                UUID.randomUUID(),
                activeCompanyId,
                activeCompanyId != null ? UUID.randomUUID() : null,
                activeCompanyId != null ? Set.of(SystemRoleCodes.COMPANY_OWNER) : Set.of(),
                activeCompanyId != null ? Set.of("USER_MANAGE") : Set.of(),
                Set.of(),
                Set.of(),
                activeCompanyId != null,
                true
        );
    }

    private void mockActiveCompanyAndOwnerMembership(UUID userId, UUID targetCompanyId) {
        when(companyManagementPort.requireActiveCompany(targetCompanyId)).thenReturn(
                new CompanyView(targetCompanyId, "ACME", "Acme PLC", null, null, null, null, null, null, "ETB", "en", "ACTIVE", Instant.now())
        );
        when(membershipService.requireActiveMembership(userId, targetCompanyId)).thenReturn(
                new ResolvedMembershipAuthorization(
                        UUID.randomUUID(),
                        targetCompanyId,
                        "ACME",
                        "Acme PLC",
                        Set.of(SystemRoleCodes.COMPANY_OWNER),
                        Set.of("USER_MANAGE")
                )
        );
    }
}

