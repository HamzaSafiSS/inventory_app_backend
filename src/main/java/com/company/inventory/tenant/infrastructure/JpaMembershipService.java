package com.company.inventory.tenant.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.tenant.application.CompanyMembershipView;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.MembershipSummaryView;
import com.company.inventory.tenant.application.ResolvedMembershipAuthorization;
import com.company.inventory.tenant.application.SystemRoleCodes;
import com.company.inventory.tenant.application.TenantContextPort;
import com.company.inventory.tenant.domain.CompanyEntity;
import com.company.inventory.tenant.domain.CompanyStatus;
import com.company.inventory.tenant.domain.MembershipEntity;
import com.company.inventory.tenant.domain.MembershipRoleEntity;
import com.company.inventory.tenant.domain.MembershipStatus;
import com.company.inventory.tenant.domain.PermissionEntity;
import com.company.inventory.tenant.domain.RoleEntity;
import com.company.inventory.tenant.domain.RolePermissionEntity;
import com.company.inventory.tenant.domain.RoleScope;
import com.company.inventory.tenant.domain.RoleStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaMembershipService implements MembershipService {

    private final MembershipRepository membershipRepository;
    private final MembershipRoleRepository membershipRoleRepository;
    private final CompanyRepository companyRepository;
    private final RoleRepository roleRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final PermissionRepository permissionRepository;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaMembershipService(
            MembershipRepository membershipRepository,
            MembershipRoleRepository membershipRoleRepository,
            CompanyRepository companyRepository,
            RoleRepository roleRepository,
            RolePermissionRepository rolePermissionRepository,
            PermissionRepository permissionRepository,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.membershipRepository = membershipRepository;
        this.membershipRoleRepository = membershipRoleRepository;
        this.companyRepository = companyRepository;
        this.roleRepository = roleRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.permissionRepository = permissionRepository;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<MembershipSummaryView> listUserMemberships(UUID userId) {
        return loadUserMemberships(userId, false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<MembershipSummaryView> listActiveUserMemberships(UUID userId) {
        return loadUserMemberships(userId, true);
    }

    private List<MembershipSummaryView> loadUserMemberships(UUID userId, boolean activeOnly) {
        tenantContextPort.applyTransactionUserContext(userId);
        tenantContextPort.applyTransactionRlsScope("AUTH_MEMBERSHIP_DISCOVERY");

        List<MembershipEntity> memberships = activeOnly
                ? membershipRepository.findAllByUserIdAndStatusOrderByCreatedAtAsc(userId, MembershipStatus.ACTIVE)
                : membershipRepository.findAllByUserIdOrderByCreatedAtAsc(userId);
        if (memberships.isEmpty()) {
            return List.of();
        }

        Map<UUID, CompanyEntity> companiesById = companyRepository
                .findAllById(memberships.stream().map(MembershipEntity::getCompanyId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(CompanyEntity::getId, c -> c));

        List<MembershipRoleEntity> roleLinks = membershipRoleRepository
                .findAllByMembershipIdIn(memberships.stream().map(MembershipEntity::getId).toList());
        Map<UUID, RoleEntity> rolesById = roleLinks.isEmpty()
                ? Map.of()
                : roleRepository.findAllByIdIn(roleLinks.stream().map(MembershipRoleEntity::getRoleId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(RoleEntity::getId, r -> r));

        Map<UUID, Set<String>> roleCodesByMembership = new LinkedHashMap<>();
        for (MembershipRoleEntity link : roleLinks) {
            RoleEntity role = rolesById.get(link.getRoleId());
            if (role != null) {
                roleCodesByMembership.computeIfAbsent(link.getMembershipId(), _ -> new LinkedHashSet<>())
                        .add(role.getRoleCode());
            }
        }

        return memberships.stream()
                .filter(m -> {
                    CompanyEntity company = companiesById.get(m.getCompanyId());
                    return company != null && (!activeOnly || company.getStatus() == CompanyStatus.ACTIVE);
                })
                .map(m -> {
                    CompanyEntity company = companiesById.get(m.getCompanyId());
                    return new MembershipSummaryView(
                            m.getId(),
                            company.getId(),
                            company.getCompanyCode(),
                            company.getCompanyName(),
                            company.getStatus().name(),
                            m.getStatus().name(),
                            m.getJoinedAt(),
                            Set.copyOf(roleCodesByMembership.getOrDefault(m.getId(), Set.of()))
                    );
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public ResolvedMembershipAuthorization requireActiveMembership(UUID userId, UUID companyId) {
        return findActiveMembership(userId, companyId)
                .orElseThrow(() -> new ForbiddenException(
                        "COMPANY_ACCESS_DENIED",
                        "You do not have an active membership in the requested company"
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<ResolvedMembershipAuthorization> findActiveMembership(UUID userId, UUID companyId) {
        if (userId == null || companyId == null) {
            return Optional.empty();
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        tenantContextPort.applyTransactionUserContext(userId);

        Optional<CompanyEntity> companyOpt = companyRepository.findById(companyId);
        if (companyOpt.isEmpty() || companyOpt.get().getStatus() != CompanyStatus.ACTIVE) {
            return Optional.empty();
        }

        Optional<MembershipEntity> membershipOpt = membershipRepository.findByUserIdAndCompanyId(userId, companyId);
        if (membershipOpt.isEmpty() || membershipOpt.get().getStatus() != MembershipStatus.ACTIVE) {
            return Optional.empty();
        }

        CompanyEntity company = companyOpt.get();
        MembershipEntity membership = membershipOpt.get();
        List<MembershipRoleEntity> links = membershipRoleRepository.findAllByCompanyIdAndMembershipId(companyId, membership.getId());
        if (links.isEmpty()) {
            return Optional.of(new ResolvedMembershipAuthorization(
                    membership.getId(),
                    company.getId(),
                    company.getCompanyCode(),
                    company.getCompanyName(),
                    Set.of(),
                    Set.of()
            ));
        }

        List<RoleEntity> roles = roleRepository.findAllByIdIn(
                links.stream().map(MembershipRoleEntity::getRoleId).collect(Collectors.toSet())
        ).stream()
                .filter(r -> r.getStatus() == RoleStatus.ACTIVE && r.getRoleScope() == RoleScope.COMPANY)
                .toList();

        Set<String> roleCodes = roles.stream()
                .map(RoleEntity::getRoleCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        Set<String> permissionCodes = loadPermissionCodesForRoles(roles.stream().map(RoleEntity::getId).toList());

        return Optional.of(new ResolvedMembershipAuthorization(
                membership.getId(),
                company.getId(),
                company.getCompanyCode(),
                company.getCompanyName(),
                Set.copyOf(roleCodes),
                Set.copyOf(permissionCodes)
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasActiveMembershipInCompany(UUID userId, UUID companyId) {
        return findActiveMembership(userId, companyId).isPresent();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean membershipExistsInCompany(UUID companyId, UUID membershipId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return membershipRepository.existsByIdAndCompanyId(membershipId, companyId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CompanyMembershipView> findMembershipInCompany(UUID companyId, UUID membershipId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return membershipRepository.findByIdAndCompanyId(membershipId, companyId)
                .map(m -> toCompanyMembershipView(m, loadRoleCodes(companyId, m.getId())));
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CompanyMembershipView> findUserMembershipInCompany(UUID userId, UUID companyId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return membershipRepository.findByUserIdAndCompanyId(userId, companyId)
                .map(m -> toCompanyMembershipView(m, loadRoleCodes(companyId, m.getId())));
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CompanyMembershipView> listCompanyMemberships(UUID companyId, Pageable pageable) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        Page<MembershipEntity> page = membershipRepository.findAllByCompanyId(companyId, pageable);
        return toMembershipPage(page);
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<CompanyMembershipView> listVisibleCompanyMemberships(
            UUID companyId,
            Set<String> actorRoles,
            Pageable pageable
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        Set<String> excludedRoleCodes = SystemRoleCodes.excludedTargetRoleCodesForListing(actorRoles);
        boolean excludeCustomRoles = SystemRoleCodes.shouldExcludeCustomRolesForListing(actorRoles);
        Page<MembershipEntity> page = membershipRepository.findAllByCompanyIdExcludingRoles(
                companyId,
                excludedRoleCodes,
                excludeCustomRoles,
                pageable
        );
        return toMembershipPage(page);
    }

    private PagedResponse<CompanyMembershipView> toMembershipPage(Page<MembershipEntity> page) {
        List<UUID> membershipIds = page.getContent().stream().map(MembershipEntity::getId).toList();
        Map<UUID, Set<String>> rolesByMembership = loadRoleCodesForMemberships(membershipIds);

        Page<CompanyMembershipView> mapped = page.map(m -> toCompanyMembershipView(
                m,
                rolesByMembership.getOrDefault(m.getId(), Set.of())
        ));
        return PagedResponse.from(mapped);
    }

    @Override
    @Transactional
    public CompanyMembershipView provisionMembership(
            UUID companyId,
            UUID targetUserId,
            Set<UUID> roleIds,
            UUID actorUserId,
            boolean actorIsSuperAdmin,
            Set<String> actorRoles,
            Set<String> actorPermissions,
            String ipAddress
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        if (actorIsSuperAdmin) {
            tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        }
        CompanyEntity company = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company", companyId));
        if (company.getStatus() != CompanyStatus.ACTIVE) {
            throw new BusinessRuleException("COMPANY_NOT_ACTIVE", "Target company is not active");
        }

        List<RoleEntity> validatedRoles = validateAndLoadAssignableRoles(
                companyId, roleIds, actorIsSuperAdmin, actorRoles, actorPermissions, actorUserId, ipAddress
        );

        Instant now = Instant.now();
        MembershipEntity membership = membershipRepository.findByUserIdAndCompanyId(targetUserId, companyId)
                .orElseGet(() -> new MembershipEntity(companyId, targetUserId, MembershipStatus.ACTIVE, now, actorUserId));
        membership.activate(now);
        MembershipEntity saved = membershipRepository.save(membership);

        membershipRoleRepository.deleteAllByCompanyIdAndMembershipId(companyId, saved.getId());
        membershipRoleRepository.flush();
        for (RoleEntity role : validatedRoles) {
            membershipRoleRepository.save(new MembershipRoleEntity(companyId, saved.getId(), role.getId(), actorUserId, now));
        }

        Set<String> assignedRoleCodes = validatedRoles.stream()
                .map(RoleEntity::getRoleCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                actorUserId,
                actorIsSuperAdmin ? "SUPER_ADMIN" : "INTERNAL_USER",
                "MEMBERSHIP_PROVISIONED",
                "Membership",
                saved.getId(),
                null,
                Map.of("targetUserId", targetUserId, "roles", assignedRoleCodes, "status", saved.getStatus().name()),
                ipAddress
        ));

        return toCompanyMembershipView(saved, assignedRoleCodes);
    }

    @Override
    @Transactional
    public CompanyMembershipView provisionOwnerMembership(UUID companyId, UUID ownerUserId, String ipAddress) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        tenantContextPort.applyTransactionUserContext(ownerUserId);

        CompanyEntity company = companyRepository.findById(companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Company", companyId));
        if (company.getStatus() != CompanyStatus.ACTIVE) {
            throw new BusinessRuleException("COMPANY_NOT_ACTIVE", "Target company is not active");
        }

        RoleEntity ownerRole = roleRepository.findByRoleCodeAndCompanyIdIsNull(SystemRoleCodes.COMPANY_OWNER)
                .orElseThrow(() -> new IllegalStateException("COMPANY_OWNER system role seed missing"));

        Instant now = Instant.now();
        MembershipEntity membership = membershipRepository.findByUserIdAndCompanyId(ownerUserId, companyId)
                .orElseGet(() -> new MembershipEntity(companyId, ownerUserId, MembershipStatus.ACTIVE, now, ownerUserId));
        membership.activate(now);
        MembershipEntity saved = membershipRepository.save(membership);

        membershipRoleRepository.deleteAllByCompanyIdAndMembershipId(companyId, saved.getId());
        membershipRoleRepository.flush();
        membershipRoleRepository.save(new MembershipRoleEntity(companyId, saved.getId(), ownerRole.getId(), ownerUserId, now));

        Set<String> assignedRoleCodes = Set.of(SystemRoleCodes.COMPANY_OWNER);
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                ownerUserId,
                "INTERNAL_USER",
                "MEMBERSHIP_PROVISIONED",
                "Membership",
                saved.getId(),
                null,
                Map.of("targetUserId", ownerUserId, "roles", assignedRoleCodes, "status", saved.getStatus().name()),
                ipAddress
        ));

        return toCompanyMembershipView(saved, assignedRoleCodes);
    }

    @Override
    @Transactional
    public CompanyMembershipView activateMembership(
            UUID companyId,
            UUID membershipId,
            UUID actorUserId,
            Set<String> actorRoles,
            String ipAddress
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        MembershipEntity membership = membershipRepository.findByIdAndCompanyId(membershipId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));

        Set<String> targetRoles = loadRoleCodes(companyId, membership.getId());
        requireHierarchyAuthorityForTarget(companyId, membershipId, actorUserId, actorRoles, targetRoles, ipAddress);

        String previousStatus = membership.getStatus().name();
        membership.activate(Instant.now());
        MembershipEntity saved = membershipRepository.save(membership);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                actorUserId,
                "INTERNAL_USER",
                "MEMBERSHIP_ACTIVATED",
                "Membership",
                saved.getId(),
                Map.of("status", previousStatus),
                Map.of("status", saved.getStatus().name()),
                ipAddress
        ));

        return toCompanyMembershipView(saved, targetRoles);
    }

    @Override
    @Transactional
    public CompanyMembershipView deactivateMembership(
            UUID companyId,
            UUID membershipId,
            UUID actorUserId,
            Set<String> actorRoles,
            String ipAddress
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        MembershipEntity membership = membershipRepository.findByIdAndCompanyId(membershipId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));

        if (membership.getUserId().equals(actorUserId)) {
            throw new BusinessRuleException("SELF_DEACTIVATION_FORBIDDEN", "You cannot deactivate your own active membership");
        }

        Set<String> targetRoles = loadRoleCodes(companyId, membership.getId());
        requireHierarchyAuthorityForTarget(companyId, membershipId, actorUserId, actorRoles, targetRoles, ipAddress);

        String previousStatus = membership.getStatus().name();
        membership.deactivate(Instant.now());
        MembershipEntity saved = membershipRepository.save(membership);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                actorUserId,
                "INTERNAL_USER",
                "MEMBERSHIP_DEACTIVATED",
                "Membership",
                saved.getId(),
                Map.of("status", previousStatus),
                Map.of("status", saved.getStatus().name()),
                ipAddress
        ));

        return toCompanyMembershipView(saved, targetRoles);
    }

    @Override
    @Transactional
    public CompanyMembershipView replaceMembershipRoles(
            UUID companyId,
            UUID membershipId,
            Set<UUID> roleIds,
            UUID actorUserId,
            Set<String> actorRoles,
            Set<String> actorPermissions,
            String ipAddress
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        MembershipEntity membership = membershipRepository.findByIdAndCompanyId(membershipId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Membership", membershipId));

        boolean actorIsOwner = SystemRoleCodes.isCompanyOwner(actorRoles);
        if (membership.getUserId().equals(actorUserId) && !actorIsOwner) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    companyId, actorUserId, "INTERNAL_USER",
                    "PRIVILEGE_ESCALATION_ATTEMPT", "Membership", membershipId, ipAddress,
                    "Non-owner attempted to modify own membership roles"
            ));
            throw new ForbiddenException("PRIVILEGE_ESCALATION_DENIED", "You cannot modify your own membership roles");
        }

        Set<String> previousRoles = loadRoleCodes(companyId, membership.getId());
        requireHierarchyAuthorityForTarget(companyId, membershipId, actorUserId, actorRoles, previousRoles, ipAddress);

        List<RoleEntity> validatedRoles = validateAndLoadAssignableRoles(
                companyId, roleIds, false, actorRoles, actorPermissions, actorUserId, ipAddress
        );

        membershipRoleRepository.deleteAllByCompanyIdAndMembershipId(companyId, membership.getId());
        membershipRoleRepository.flush();
        Instant now = Instant.now();
        for (RoleEntity role : validatedRoles) {
            membershipRoleRepository.save(new MembershipRoleEntity(companyId, membership.getId(), role.getId(), actorUserId, now));
        }

        Set<String> newRoles = validatedRoles.stream()
                .map(RoleEntity::getRoleCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                actorUserId,
                "INTERNAL_USER",
                "MEMBERSHIP_ROLES_UPDATED",
                "Membership",
                membership.getId(),
                Map.of("roles", previousRoles),
                Map.of("roles", newRoles),
                ipAddress
        ));

        return toCompanyMembershipView(membership, newRoles);
    }

    @Override
    @Transactional(readOnly = true)
    public void validateAssignableRoleIds(
            UUID companyId,
            Set<UUID> roleIds,
            boolean actorIsSuperAdmin,
            Set<String> actorRoles,
            Set<String> actorPermissions
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        validateAndLoadAssignableRoles(companyId, roleIds, actorIsSuperAdmin, actorRoles, actorPermissions, null, null);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<UUID> resolveCompanyRoleIdsByCodes(UUID companyId, Set<String> roleCodes) {
        if (roleCodes == null || roleCodes.isEmpty()) {
            throw new BadRequestException("MISSING_ROLES", "At least one role is required");
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        Set<String> normalized = roleCodes.stream()
                .map(c -> c.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<RoleEntity> roles = roleRepository.findCompanyRolesByCodes(
                companyId, RoleScope.COMPANY, RoleStatus.ACTIVE, normalized
        );
        if (roles.size() != normalized.size()) {
            Set<String> found = roles.stream().map(RoleEntity::getRoleCode).collect(Collectors.toSet());
            List<String> missing = normalized.stream().filter(c -> !found.contains(c)).toList();
            throw new BadRequestException("INVALID_ROLE_CODE", "Invalid or non-company role codes: " + String.join(", ", missing));
        }
        return roles.stream().map(RoleEntity::getId).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<String> resolvePlatformPermissions(Set<String> platformRoleCodes) {
        if (platformRoleCodes == null || platformRoleCodes.isEmpty()) {
            return Set.of();
        }
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        List<RoleEntity> roles = roleRepository.findSystemRolesByCodes(
                RoleScope.PLATFORM, RoleStatus.ACTIVE, platformRoleCodes
        );
        return Set.copyOf(loadPermissionCodesForRoles(roles.stream().map(RoleEntity::getId).toList()));
    }

    private List<RoleEntity> validateAndLoadAssignableRoles(
            UUID companyId,
            Set<UUID> roleIds,
            boolean actorIsSuperAdmin,
            Set<String> actorRoles,
            Set<String> actorPermissions,
            UUID actorUserId,
            String ipAddress
    ) {
        if (roleIds == null || roleIds.isEmpty()) {
            throw new BadRequestException("MISSING_ROLES", "At least one role must be assigned");
        }
        List<RoleEntity> roles = roleRepository.findAllByIdIn(roleIds);
        if (roles.size() != roleIds.size()) {
            throw new BadRequestException("INVALID_ROLE", "One or more specified roles do not exist");
        }

        boolean actorIsOwner = actorRoles != null && actorRoles.contains(SystemRoleCodes.COMPANY_OWNER);
        Map<UUID, Set<String>> permsByRole = loadPermissionsByRoleMap(roles.stream().map(RoleEntity::getId).toList());

        for (RoleEntity role : roles) {
            if (role.getRoleScope() != RoleScope.COMPANY || role.getStatus() != RoleStatus.ACTIVE) {
                auditDeniedEscalation(companyId, actorUserId, ipAddress,
                        "Attempted to assign non-company or inactive role: " + role.getRoleCode());
                throw new ForbiddenException(
                        "PRIVILEGE_ESCALATION_DENIED",
                        "Role cannot be assigned to a company membership: " + role.getRoleCode()
                );
            }
            if (role.getCompanyId() != null && !role.getCompanyId().equals(companyId)) {
                auditDeniedEscalation(companyId, actorUserId, ipAddress,
                        "Attempted to assign role from another company: " + role.getId());
                throw new ForbiddenException(
                        "PRIVILEGE_ESCALATION_DENIED",
                        "Cannot assign a role belonging to another company"
                );
            }
            if (!actorIsSuperAdmin) {
                if (SystemRoleCodes.COMPANY_OWNER.equals(role.getRoleCode()) && !actorIsOwner) {
                    auditDeniedEscalation(companyId, actorUserId, ipAddress,
                            "Non-owner attempted to assign COMPANY_OWNER role");
                    throw new ForbiddenException(
                            "PRIVILEGE_ESCALATION_DENIED",
                            "Only a Company Owner may assign the COMPANY_OWNER role"
                    );
                }
                Set<String> rolePerms = permsByRole.getOrDefault(role.getId(), Set.of());
                if (actorPermissions == null || !actorPermissions.containsAll(rolePerms)) {
                    auditDeniedEscalation(companyId, actorUserId, ipAddress,
                            "Attempted to assign role exceeding actor permissions: " + role.getRoleCode());
                    throw new ForbiddenException(
                            "PRIVILEGE_ESCALATION_DENIED",
                            "Cannot assign a role containing permissions you do not possess: " + role.getRoleCode()
                    );
                }
            }
        }
        return roles;
    }

    private void requireHierarchyAuthorityForTarget(
            UUID companyId,
            UUID membershipId,
            UUID actorUserId,
            Set<String> actorRoles,
            Set<String> targetRoles,
            String ipAddress
    ) {
        if (SystemRoleCodes.canManageOrViewTargetRoles(actorRoles, targetRoles)) {
            return;
        }
        auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                companyId, actorUserId, "INTERNAL_USER",
                "PRIVILEGE_ESCALATION_ATTEMPT", "Membership", membershipId, ipAddress,
                "Actor attempted to manage membership not below their role in the hierarchy"
        ));
        throw new ForbiddenException(
                "PRIVILEGE_ESCALATION_DENIED",
                "You can only manage memberships below your role in the company hierarchy"
        );
    }

    private void auditDeniedEscalation(UUID companyId, UUID actorUserId, String ipAddress, String reason) {
        if (actorUserId == null) {
            return;
        }
        auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                companyId, actorUserId, "INTERNAL_USER",
                "PRIVILEGE_ESCALATION_ATTEMPT", "Role", null, ipAddress, reason
        ));
    }

    private Set<String> loadRoleCodes(UUID companyId, UUID membershipId) {
        List<MembershipRoleEntity> links = membershipRoleRepository.findAllByCompanyIdAndMembershipId(companyId, membershipId);
        if (links.isEmpty()) {
            return Set.of();
        }
        return roleRepository.findAllByIdIn(links.stream().map(MembershipRoleEntity::getRoleId).collect(Collectors.toSet()))
                .stream()
                .map(RoleEntity::getRoleCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Map<UUID, Set<String>> loadRoleCodesForMemberships(Collection<UUID> membershipIds) {
        if (membershipIds.isEmpty()) {
            return Map.of();
        }
        List<MembershipRoleEntity> links = membershipRoleRepository.findAllByMembershipIdIn(membershipIds);
        if (links.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> roleCodeById = roleRepository
                .findAllByIdIn(links.stream().map(MembershipRoleEntity::getRoleId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(RoleEntity::getId, RoleEntity::getRoleCode));

        Map<UUID, Set<String>> result = new LinkedHashMap<>();
        for (MembershipRoleEntity link : links) {
            String code = roleCodeById.get(link.getRoleId());
            if (code != null) {
                result.computeIfAbsent(link.getMembershipId(), _ -> new LinkedHashSet<>()).add(code);
            }
        }
        return result;
    }

    private Set<String> loadPermissionCodesForRoles(Collection<UUID> roleIds) {
        if (roleIds.isEmpty()) {
            return Set.of();
        }
        List<RolePermissionEntity> links = rolePermissionRepository.findAllByRoleIdIn(roleIds);
        if (links.isEmpty()) {
            return Set.of();
        }
        return permissionRepository
                .findAllById(links.stream().map(RolePermissionEntity::getPermissionId).collect(Collectors.toSet()))
                .stream()
                .map(PermissionEntity::getPermissionCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private Map<UUID, Set<String>> loadPermissionsByRoleMap(Collection<UUID> roleIds) {
        if (roleIds.isEmpty()) {
            return Map.of();
        }
        List<RolePermissionEntity> links = rolePermissionRepository.findAllByRoleIdIn(roleIds);
        if (links.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> permCodeById = permissionRepository
                .findAllById(links.stream().map(RolePermissionEntity::getPermissionId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(PermissionEntity::getId, PermissionEntity::getPermissionCode));

        Map<UUID, Set<String>> map = new LinkedHashMap<>();
        for (RolePermissionEntity link : links) {
            String code = permCodeById.get(link.getPermissionId());
            if (code != null) {
                map.computeIfAbsent(link.getRoleId(), _ -> new LinkedHashSet<>()).add(code);
            }
        }
        return map;
    }

    private CompanyMembershipView toCompanyMembershipView(MembershipEntity entity, Set<String> roles) {
        return new CompanyMembershipView(
                entity.getId(),
                entity.getUserId(),
                entity.getCompanyId(),
                entity.getStatus().name(),
                entity.getJoinedAt(),
                entity.getDeactivatedAt(),
                Set.copyOf(roles)
        );
    }
}

