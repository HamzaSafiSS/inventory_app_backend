package com.company.inventory.tenant.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.tenant.application.CreateRoleCommand;
import com.company.inventory.tenant.application.PermissionView;
import com.company.inventory.tenant.application.RolePermissionService;
import com.company.inventory.tenant.application.RoleView;
import com.company.inventory.tenant.application.SystemRoleCodes;
import com.company.inventory.tenant.application.TenantContextPort;
import com.company.inventory.tenant.domain.PermissionEntity;
import com.company.inventory.tenant.domain.PermissionScope;
import com.company.inventory.tenant.domain.RoleEntity;
import com.company.inventory.tenant.domain.RolePermissionEntity;
import com.company.inventory.tenant.domain.RoleScope;
import com.company.inventory.tenant.domain.RoleStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
class JpaRolePermissionService implements RolePermissionService {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaRolePermissionService(
            RoleRepository roleRepository,
            PermissionRepository permissionRepository,
            RolePermissionRepository rolePermissionRepository,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.roleRepository = roleRepository;
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RoleView> listAccessibleCompanyRoles(UUID companyId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        List<RoleEntity> roles = roleRepository.findAccessibleRoles(companyId, RoleScope.COMPANY, RoleStatus.ACTIVE);
        Map<UUID, Set<String>> permissionMap = loadPermissionsByRoleIds(roles.stream().map(RoleEntity::getId).toList());
        return roles.stream()
                .map(role -> toRoleView(role, permissionMap.getOrDefault(role.getId(), Set.of())))
                .toList();
    }

    @Override
    @Transactional
    public RoleView createCompanyRole(
            UUID companyId,
            CreateRoleCommand command,
            UUID actorUserId,
            Set<String> actorPermissions,
            String ipAddress
    ) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        String normalizedCode = command.roleCode().trim().toUpperCase(Locale.ROOT);
        if (SystemRoleCodes.SYSTEM_ROLE_CODES.contains(normalizedCode)) {
            throw new ConflictException("RESERVED_ROLE_CODE", "Cannot override reserved system role code: " + normalizedCode);
        }
        if (roleRepository.existsByCompanyIdAndRoleCodeIgnoreCase(companyId, normalizedCode)) {
            throw new ConflictException("DUPLICATE_ROLE_CODE", "Role code already exists in this company: " + normalizedCode);
        }

        Set<String> requestedCodes = command.permissionCodes().stream()
                .map(code -> code.trim().toUpperCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        List<PermissionEntity> matchedPermissions = permissionRepository.findAllByPermissionCodeIn(requestedCodes);
        if (matchedPermissions.size() != requestedCodes.size()) {
            Set<String> found = matchedPermissions.stream().map(PermissionEntity::getPermissionCode).collect(Collectors.toSet());
            List<String> unknown = requestedCodes.stream().filter(c -> !found.contains(c)).toList();
            throw new BadRequestException("UNKNOWN_PERMISSION", "Unknown permission codes: " + String.join(", ", unknown));
        }

        for (PermissionEntity permission : matchedPermissions) {
            if (permission.getPermissionScope() != PermissionScope.COMPANY) {
                auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                        companyId, actorUserId, "INTERNAL_USER",
                        "PRIVILEGE_ESCALATION_ATTEMPT", "Role", null, ipAddress,
                        "Attempted to assign platform permission " + permission.getPermissionCode() + " to company role"
                ));
                throw new ForbiddenException(
                        "PRIVILEGE_ESCALATION_DENIED",
                        "Company roles cannot include platform-level permission: " + permission.getPermissionCode()
                );
            }
            if (actorPermissions == null || !actorPermissions.contains(permission.getPermissionCode())) {
                auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                        companyId, actorUserId, "INTERNAL_USER",
                        "PRIVILEGE_ESCALATION_ATTEMPT", "Role", null, ipAddress,
                        "Actor attempted to grant permission not held: " + permission.getPermissionCode()
                ));
                throw new ForbiddenException(
                        "PRIVILEGE_ESCALATION_DENIED",
                        "Cannot grant permission you do not possess: " + permission.getPermissionCode()
                );
            }
        }

        RoleEntity savedRole = roleRepository.save(new RoleEntity(
                companyId,
                normalizedCode,
                command.roleName().trim(),
                command.description() != null ? command.description().trim() : null,
                RoleScope.COMPANY,
                false
        ));

        for (PermissionEntity permission : matchedPermissions) {
            rolePermissionRepository.save(new RolePermissionEntity(savedRole.getId(), permission.getId()));
        }

        Set<String> grantedCodes = matchedPermissions.stream()
                .map(PermissionEntity::getPermissionCode)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                actorUserId,
                "INTERNAL_USER",
                "COMPANY_ROLE_CREATED",
                "Role",
                savedRole.getId(),
                null,
                Map.of("roleCode", savedRole.getRoleCode(), "permissions", grantedCodes),
                ipAddress
        ));

        return toRoleView(savedRole, grantedCodes);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PermissionView> listCompanyPermissions() {
        return permissionRepository.findAllByPermissionScopeOrderByModuleNameAscPermissionCodeAsc(PermissionScope.COMPANY)
                .stream()
                .map(this::toPermissionView)
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<PermissionView> listAllPermissionsForPlatform() {
        return permissionRepository.findAllByOrderByPermissionScopeAscModuleNameAscPermissionCodeAsc()
                .stream()
                .map(this::toPermissionView)
                .toList();
    }

    private Map<UUID, Set<String>> loadPermissionsByRoleIds(Collection<UUID> roleIds) {
        if (roleIds.isEmpty()) {
            return Map.of();
        }
        List<RolePermissionEntity> links = rolePermissionRepository.findAllByRoleIdIn(roleIds);
        if (links.isEmpty()) {
            return Map.of();
        }
        Map<UUID, String> permissionCodeById = permissionRepository
                .findAllById(links.stream().map(RolePermissionEntity::getPermissionId).collect(Collectors.toSet()))
                .stream()
                .collect(Collectors.toMap(PermissionEntity::getId, PermissionEntity::getPermissionCode));

        Map<UUID, Set<String>> result = new LinkedHashMap<>();
        for (RolePermissionEntity link : links) {
            String code = permissionCodeById.get(link.getPermissionId());
            if (code != null) {
                result.computeIfAbsent(link.getRoleId(), _ -> new LinkedHashSet<>()).add(code);
            }
        }
        return result;
    }

    private RoleView toRoleView(RoleEntity role, Set<String> permissions) {
        return new RoleView(
                role.getId(),
                role.getCompanyId(),
                role.getRoleCode(),
                role.getRoleName(),
                role.getDescription(),
                role.getRoleScope().name(),
                role.isSystemDefined(),
                role.getStatus().name(),
                permissions
        );
    }

    private PermissionView toPermissionView(PermissionEntity entity) {
        return new PermissionView(
                entity.getId(),
                entity.getPermissionCode(),
                entity.getPermissionName(),
                entity.getDescription(),
                entity.getModuleName(),
                entity.getPermissionScope().name()
        );
    }
}

