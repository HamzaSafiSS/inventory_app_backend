package com.company.inventory.organization.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.organization.application.BranchView;
import com.company.inventory.organization.application.CreateBranchCommand;
import com.company.inventory.organization.application.CreateLocationAssignmentCommand;
import com.company.inventory.organization.application.CreateWarehouseCommand;
import com.company.inventory.organization.application.LocationAssignmentSpec;
import com.company.inventory.organization.application.LocationAssignmentView;
import com.company.inventory.organization.application.LocationScopePort;
import com.company.inventory.organization.application.LocationScopeSnapshot;
import com.company.inventory.organization.application.OrganizationHierarchyBranchView;
import com.company.inventory.organization.application.OrganizationService;
import com.company.inventory.organization.application.UpdateBranchCommand;
import com.company.inventory.organization.application.UpdateWarehouseCommand;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.organization.application.WarehouseView;
import com.company.inventory.organization.domain.BranchEntity;
import com.company.inventory.organization.domain.LocationAssignmentEntity;
import com.company.inventory.organization.domain.LocationAssignmentType;
import com.company.inventory.organization.domain.OrganizationStatus;
import com.company.inventory.organization.domain.WarehouseEntity;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.MembershipService;
import com.company.inventory.tenant.application.SystemRoleCodes;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
class JpaOrganizationService implements OrganizationService, LocationScopePort, WarehouseLookupPort {

    private final BranchRepository branchRepository;
    private final WarehouseRepository warehouseRepository;
    private final LocationAssignmentRepository locationAssignmentRepository;
    private final MembershipService membershipService;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaOrganizationService(
            BranchRepository branchRepository,
            WarehouseRepository warehouseRepository,
            LocationAssignmentRepository locationAssignmentRepository,
            MembershipService membershipService,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.branchRepository = branchRepository;
        this.warehouseRepository = warehouseRepository;
        this.locationAssignmentRepository = locationAssignmentRepository;
        this.membershipService = membershipService;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public LocationScopeSnapshot resolveScope(UUID companyId, UUID membershipId, Set<String> roleCodes) {
        if (companyId == null || membershipId == null) {
            return new LocationScopeSnapshot(false, Set.of(), Set.of());
        }
        tenantContextPort.applyTransactionTenantContext(companyId);

        boolean companyWide = roleCodes != null && roleCodes.stream()
                .anyMatch(SystemRoleCodes.COMPANY_WIDE_ADMIN_ROLES::contains);
        if (companyWide) {
            return new LocationScopeSnapshot(true, Set.of(), Set.of());
        }

        List<LocationAssignmentEntity> assignments =
                locationAssignmentRepository.findAllByCompanyIdAndMembershipIdOrderByCreatedAtAsc(companyId, membershipId);
        if (assignments.isEmpty()) {
            return new LocationScopeSnapshot(false, Set.of(), Set.of());
        }

        Set<UUID> branchIds = new LinkedHashSet<>();
        Set<UUID> warehouseIds = new LinkedHashSet<>();

        for (LocationAssignmentEntity assignment : assignments) {
            if (assignment.getAssignmentType() == LocationAssignmentType.BRANCH && assignment.getBranchId() != null) {
                branchIds.add(assignment.getBranchId());
            } else if (assignment.getAssignmentType() == LocationAssignmentType.WAREHOUSE && assignment.getWarehouseId() != null) {
                warehouseIds.add(assignment.getWarehouseId());
            }
        }

        if (!branchIds.isEmpty()) {
            warehouseRepository.findAllByCompanyIdAndBranchIdInAndStatus(companyId, branchIds, OrganizationStatus.ACTIVE)
                    .forEach(w -> warehouseIds.add(w.getId()));
        }

        return new LocationScopeSnapshot(false, Set.copyOf(branchIds), Set.copyOf(warehouseIds));
    }

    @Override
    @Transactional(readOnly = true)
    public void validateLocationsBelongToCompany(UUID companyId, List<LocationAssignmentSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            return;
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        for (LocationAssignmentSpec spec : specs) {
            resolveValidatedAssignmentTarget(companyId, spec.assignmentType(), spec.branchId(), spec.warehouseId());
        }
    }

    @Override
    @Transactional
    public void assignLocationsForMembership(
            UUID companyId,
            UUID membershipId,
            List<LocationAssignmentSpec> specs,
            UUID actorUserId,
            String ipAddress
    ) {
        if (specs == null || specs.isEmpty()) {
            return;
        }
        tenantContextPort.applyTransactionTenantContext(companyId);
        for (LocationAssignmentSpec spec : specs) {
            ValidatedTarget target = resolveValidatedAssignmentTarget(
                    companyId, spec.assignmentType(), spec.branchId(), spec.warehouseId()
            );
            persistAssignmentIfAbsent(companyId, membershipId, target, actorUserId, ipAddress, false);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<WarehouseSummary> findWarehouse(UUID companyId, UUID warehouseId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return warehouseRepository.findByIdAndCompanyId(warehouseId, companyId)
                .map(w -> new WarehouseSummary(
                        w.getId(),
                        w.getCompanyId(),
                        w.getBranchId(),
                        w.getWarehouseCode(),
                        w.getWarehouseName(),
                        w.getStatus().name()
                ));
    }

    @Override
    @Transactional(readOnly = true)
    public WarehouseSummary requireWarehouse(UUID companyId, UUID warehouseId) {
        return findWarehouse(companyId, warehouseId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", warehouseId));
    }

    @Override
    @Transactional(readOnly = true)
    public WarehouseSummary requireActiveWarehouse(UUID companyId, UUID warehouseId) {
        WarehouseSummary summary = requireWarehouse(companyId, warehouseId);
        if (!OrganizationStatus.ACTIVE.name().equals(summary.status())) {
            throw new BusinessRuleException("WAREHOUSE_NOT_ACTIVE", "Warehouse must be ACTIVE");
        }
        return summary;
    }

    @Override
    @Transactional(readOnly = true)
    public List<WarehouseSummary> listActiveWarehouses(UUID companyId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return warehouseRepository.findAllByCompanyIdOrderByWarehouseCodeAsc(companyId).stream()
                .filter(w -> w.getStatus() == OrganizationStatus.ACTIVE)
                .map(w -> new WarehouseSummary(
                        w.getId(),
                        w.getCompanyId(),
                        w.getBranchId(),
                        w.getWarehouseCode(),
                        w.getWarehouseName(),
                        w.getStatus().name()
                ))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public OrganizationSummaryView getCompanyOrganizationSummary(UUID companyId) {
        tenantContextPort.applyTransactionTenantContext(companyId);
        return new OrganizationSummaryView(
                branchRepository.countByCompanyId(companyId),
                warehouseRepository.countByCompanyId(companyId)
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<BranchView> listBranches(AuthenticatedPrincipal principal) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        if (principal.companyWideLocationAccess()) {
            return branchRepository.findAllByCompanyIdOrderByBranchCodeAsc(companyId).stream()
                    .map(this::toBranchView)
                    .toList();
        }
        if (principal.allowedBranchIds().isEmpty()) {
            return List.of();
        }
        return branchRepository.findAllByCompanyIdAndIdInOrderByBranchCodeAsc(companyId, principal.allowedBranchIds())
                .stream()
                .map(this::toBranchView)
                .toList();
    }

    @Override
    @Transactional
    public BranchView createBranch(AuthenticatedPrincipal principal, CreateBranchCommand command, String ipAddress) {
        UUID companyId = requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        String code = command.branchCode().trim().toUpperCase(Locale.ROOT);
        if (branchRepository.existsByCompanyIdAndBranchCodeIgnoreCase(companyId, code)) {
            throw new ConflictException("DUPLICATE_BRANCH_CODE", "Branch code already exists in this company: " + code);
        }
        BranchEntity saved = branchRepository.save(new BranchEntity(
                companyId,
                code,
                command.branchName().trim(),
                trimToNull(command.address()),
                trimToNull(command.phoneNumber())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "BRANCH_CREATED",
                "Branch",
                saved.getId(),
                null,
                Map.of("branchCode", saved.getBranchCode(), "branchName", saved.getBranchName()),
                ipAddress
        ));
        return toBranchView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public BranchView getBranch(AuthenticatedPrincipal principal, UUID branchId) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        BranchEntity branch = branchRepository.findByIdAndCompanyId(branchId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Branch", branchId));
        enforceBranchScope(principal, branchId, "BRANCH_VIEW");
        return toBranchView(branch);
    }

    @Override
    @Transactional
    public BranchView updateBranch(AuthenticatedPrincipal principal, UUID branchId, UpdateBranchCommand command, String ipAddress) {
        UUID companyId = requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        BranchEntity branch = branchRepository.findByIdAndCompanyId(branchId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Branch", branchId));
        enforceBranchScope(principal, branchId, "BRANCH_MANAGE");

        OrganizationStatus status = parseStatus(command.status());
        if (status == OrganizationStatus.INACTIVE
                && branch.getStatus() != OrganizationStatus.INACTIVE
                && !warehouseRepository.findAllByCompanyIdAndBranchIdInAndStatus(
                        companyId,
                        List.of(branchId),
                        OrganizationStatus.ACTIVE
                ).isEmpty()) {
            throw new BusinessRuleException(
                    "BRANCH_HAS_ACTIVE_WAREHOUSES",
                    "Cannot deactivate branch while active warehouses still belong to it"
            );
        }
        branch.update(command.branchName(), command.address(), command.phoneNumber(), status);
        BranchEntity saved = branchRepository.save(branch);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "BRANCH_UPDATED",
                "Branch",
                saved.getId(),
                null,
                Map.of("branchName", saved.getBranchName(), "status", saved.getStatus().name()),
                ipAddress
        ));
        return toBranchView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<WarehouseView> listWarehouses(AuthenticatedPrincipal principal, UUID branchIdFilter) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        if (branchIdFilter != null) {
            if (!branchRepository.findByIdAndCompanyId(branchIdFilter, companyId).isPresent()) {
                throw new ResourceNotFoundException("Branch", branchIdFilter);
            }
            if (!principal.companyWideLocationAccess() && !principal.allowedBranchIds().contains(branchIdFilter)) {
                List<WarehouseView> scoped = warehouseRepository.findAllByCompanyIdAndBranchIdOrderByWarehouseCodeAsc(companyId, branchIdFilter)
                        .stream()
                        .filter(w -> principal.allowedWarehouseIds().contains(w.getId()))
                        .map(this::toWarehouseView)
                        .toList();
                if (scoped.isEmpty()) {
                    throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this branch");
                }
                return scoped;
            }
        }

        if (principal.companyWideLocationAccess()) {
            List<WarehouseEntity> warehouses = branchIdFilter != null
                    ? warehouseRepository.findAllByCompanyIdAndBranchIdOrderByWarehouseCodeAsc(companyId, branchIdFilter)
                    : warehouseRepository.findAllByCompanyIdOrderByWarehouseCodeAsc(companyId);
            return warehouses.stream().map(this::toWarehouseView).toList();
        }

        if (principal.allowedWarehouseIds().isEmpty()) {
            return List.of();
        }
        return warehouseRepository.findAllByCompanyIdAndIdInOrderByWarehouseCodeAsc(companyId, principal.allowedWarehouseIds())
                .stream()
                .filter(w -> branchIdFilter == null || w.getBranchId().equals(branchIdFilter))
                .map(this::toWarehouseView)
                .toList();
    }

    @Override
    @Transactional
    public WarehouseView createWarehouse(AuthenticatedPrincipal principal, CreateWarehouseCommand command, String ipAddress) {
        UUID companyId = requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        BranchEntity branch = branchRepository.findByIdAndCompanyId(command.branchId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Branch", command.branchId()));
        enforceBranchScope(principal, branch.getId(), "WAREHOUSE_MANAGE");
        if (branch.getStatus() != OrganizationStatus.ACTIVE) {
            throw new BusinessRuleException(
                    "BRANCH_NOT_ACTIVE",
                    "Cannot create a warehouse under an inactive branch"
            );
        }

        String code = command.warehouseCode().trim().toUpperCase(Locale.ROOT);
        if (warehouseRepository.existsByCompanyIdAndWarehouseCodeIgnoreCase(companyId, code)) {
            throw new ConflictException("DUPLICATE_WAREHOUSE_CODE", "Warehouse code already exists in this company: " + code);
        }

        WarehouseEntity saved = warehouseRepository.save(new WarehouseEntity(
                companyId,
                branch.getId(),
                code,
                command.warehouseName().trim(),
                trimToNull(command.address())
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "WAREHOUSE_CREATED",
                "Warehouse",
                saved.getId(),
                null,
                Map.of("branchId", branch.getId(), "warehouseCode", saved.getWarehouseCode()),
                ipAddress
        ));
        return toWarehouseView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public WarehouseView getWarehouse(AuthenticatedPrincipal principal, UUID warehouseId) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        WarehouseEntity warehouse = warehouseRepository.findByIdAndCompanyId(warehouseId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", warehouseId));
        enforceWarehouseScope(principal, warehouseId, "WAREHOUSE_VIEW");
        return toWarehouseView(warehouse);
    }

    @Override
    @Transactional
    public WarehouseView updateWarehouse(
            AuthenticatedPrincipal principal,
            UUID warehouseId,
            UpdateWarehouseCommand command,
            String ipAddress
    ) {
        UUID companyId = requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        WarehouseEntity warehouse = warehouseRepository.findByIdAndCompanyId(warehouseId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", warehouseId));
        enforceWarehouseScope(principal, warehouseId, "WAREHOUSE_MANAGE");

        OrganizationStatus status = parseStatus(command.status());
        if (status == OrganizationStatus.ACTIVE && warehouse.getStatus() != OrganizationStatus.ACTIVE) {
            BranchEntity branch = branchRepository.findByIdAndCompanyId(warehouse.getBranchId(), companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Branch", warehouse.getBranchId()));
            if (branch.getStatus() != OrganizationStatus.ACTIVE) {
                throw new BusinessRuleException(
                        "BRANCH_NOT_ACTIVE",
                        "Cannot activate a warehouse belonging to an inactive branch"
                );
            }
        }
        warehouse.update(command.warehouseName(), command.address(), status);
        WarehouseEntity saved = warehouseRepository.save(warehouse);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "WAREHOUSE_UPDATED",
                "Warehouse",
                saved.getId(),
                null,
                Map.of("warehouseName", saved.getWarehouseName(), "status", saved.getStatus().name()),
                ipAddress
        ));
        return toWarehouseView(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LocationAssignmentView> listLocationAssignments(AuthenticatedPrincipal principal, UUID membershipIdFilter) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        if (!principal.companyWideLocationAccess()) {
            if (membershipIdFilter != null && !membershipIdFilter.equals(principal.membershipId())) {
                throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You can only view your own location assignments");
            }
            return locationAssignmentRepository
                    .findAllByCompanyIdAndMembershipIdOrderByCreatedAtAsc(companyId, principal.membershipId())
                    .stream()
                    .map(this::toAssignmentView)
                    .toList();
        }

        List<LocationAssignmentEntity> list = membershipIdFilter != null
                ? locationAssignmentRepository.findAllByCompanyIdAndMembershipIdOrderByCreatedAtAsc(companyId, membershipIdFilter)
                : locationAssignmentRepository.findAllByCompanyIdOrderByCreatedAtAsc(companyId);
        return list.stream().map(this::toAssignmentView).toList();
    }

    @Override
    @Transactional
    public LocationAssignmentView createLocationAssignment(
            AuthenticatedPrincipal principal,
            CreateLocationAssignmentCommand command,
            String ipAddress
    ) {
        UUID companyId = requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        if (!membershipService.membershipExistsInCompany(companyId, command.membershipId())) {
            throw new ResourceNotFoundException("Membership", command.membershipId());
        }

        ValidatedTarget target = resolveValidatedAssignmentTarget(
                companyId,
                command.assignmentType(),
                command.branchId(),
                command.warehouseId()
        );
        LocationAssignmentEntity saved = persistAssignmentIfAbsent(
                companyId,
                command.membershipId(),
                target,
                principal.principalId(),
                ipAddress,
                true
        );
        return toAssignmentView(saved);
    }

    @Override
    @Transactional
    public void deleteLocationAssignment(AuthenticatedPrincipal principal, UUID assignmentId, String ipAddress) {
        UUID companyId = requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        LocationAssignmentEntity existing = locationAssignmentRepository.findByIdAndCompanyId(assignmentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("LocationAssignment", assignmentId));
        locationAssignmentRepository.delete(existing);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "LOCATION_ASSIGNMENT_DELETED",
                "LocationAssignment",
                assignmentId,
                Map.of("membershipId", existing.getMembershipId(), "assignmentType", existing.getAssignmentType().name()),
                null,
                ipAddress
        ));
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrganizationHierarchyBranchView> getHierarchy(AuthenticatedPrincipal principal) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);

        List<WarehouseView> scopedWarehouses = listWarehouses(principal, null);
        Map<UUID, List<WarehouseView>> warehousesByBranch = new LinkedHashMap<>();
        for (WarehouseView warehouse : scopedWarehouses) {
            warehousesByBranch.computeIfAbsent(warehouse.branchId(), ignored -> new ArrayList<>()).add(warehouse);
        }

        List<BranchEntity> branches;
        if (principal.companyWideLocationAccess()) {
            branches = branchRepository.findAllByCompanyIdOrderByBranchCodeAsc(companyId);
        } else {
            Set<UUID> visibleBranchIds = new LinkedHashSet<>(principal.allowedBranchIds());
            visibleBranchIds.addAll(warehousesByBranch.keySet());
            if (visibleBranchIds.isEmpty()) {
                return List.of();
            }
            branches = branchRepository.findAllByCompanyIdAndIdInOrderByBranchCodeAsc(companyId, visibleBranchIds);
        }

        return branches.stream()
                .map(branch -> new OrganizationHierarchyBranchView(
                        toBranchView(branch),
                        List.copyOf(warehousesByBranch.getOrDefault(branch.getId(), List.of()))
                ))
                .toList();
    }

    private LocationAssignmentEntity persistAssignmentIfAbsent(
            UUID companyId,
            UUID membershipId,
            ValidatedTarget target,
            UUID actorUserId,
            String ipAddress,
            boolean failOnDuplicate
    ) {
        boolean duplicate = target.type() == LocationAssignmentType.BRANCH
                ? locationAssignmentRepository.existsByMembershipIdAndAssignmentTypeAndBranchId(
                        membershipId, LocationAssignmentType.BRANCH, target.branchId())
                : locationAssignmentRepository.existsByMembershipIdAndAssignmentTypeAndWarehouseId(
                        membershipId, LocationAssignmentType.WAREHOUSE, target.warehouseId());

        if (duplicate) {
            if (failOnDuplicate) {
                throw new ConflictException("DUPLICATE_LOCATION_ASSIGNMENT", "Location assignment already exists for membership");
            }
            return locationAssignmentRepository.findAllByCompanyIdAndMembershipIdOrderByCreatedAtAsc(companyId, membershipId)
                    .stream()
                    .filter(a -> a.getAssignmentType() == target.type()
                            && (target.type() == LocationAssignmentType.BRANCH
                            ? target.branchId().equals(a.getBranchId())
                            : target.warehouseId().equals(a.getWarehouseId())))
                    .findFirst()
                    .orElseThrow();
        }

        LocationAssignmentEntity saved = locationAssignmentRepository.save(new LocationAssignmentEntity(
                companyId,
                membershipId,
                target.branchId(),
                target.warehouseId(),
                target.type()
        ));

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                actorUserId,
                "INTERNAL_USER",
                "LOCATION_ASSIGNMENT_CREATED",
                "LocationAssignment",
                saved.getId(),
                null,
                Map.of(
                        "membershipId", membershipId,
                        "assignmentType", target.type().name(),
                        "branchId", String.valueOf(target.branchId()),
                        "warehouseId", String.valueOf(target.warehouseId())
                ),
                ipAddress
        ));
        return saved;
    }

    private ValidatedTarget resolveValidatedAssignmentTarget(
            UUID companyId,
            String rawType,
            UUID branchId,
            UUID warehouseId
    ) {
        LocationAssignmentType type;
        try {
            type = LocationAssignmentType.valueOf(rawType.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_ASSIGNMENT_TYPE", "Assignment type must be BRANCH or WAREHOUSE");
        }

        if (type == LocationAssignmentType.BRANCH) {
            if (branchId == null || warehouseId != null) {
                throw new BadRequestException(
                        "INVALID_LOCATION_SCOPE",
                        "BRANCH assignment requires branchId and must not specify warehouseId"
                );
            }
            BranchEntity branch = branchRepository.findByIdAndCompanyId(branchId, companyId)
                    .orElseThrow(() -> new ResourceNotFoundException("Branch", branchId));
            return new ValidatedTarget(LocationAssignmentType.BRANCH, branch.getId(), null);
        }

        if (warehouseId == null) {
            throw new BadRequestException("INVALID_LOCATION_SCOPE", "WAREHOUSE assignment requires warehouseId");
        }
        WarehouseEntity warehouse = warehouseRepository.findByIdAndCompanyId(warehouseId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Warehouse", warehouseId));
        if (branchId != null && !warehouse.getBranchId().equals(branchId)) {
            throw new BadRequestException(
                    "INVALID_LOCATION_SCOPE",
                    "Specified branchId does not match the warehouse's parent branch"
            );
        }
        return new ValidatedTarget(LocationAssignmentType.WAREHOUSE, warehouse.getBranchId(), warehouse.getId());
    }

    private void enforceBranchScope(AuthenticatedPrincipal principal, UUID branchId, String action) {
        if (!principal.companyWideLocationAccess() && !principal.allowedBranchIds().contains(branchId)) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    principal.activeCompanyId(),
                    principal.principalId(),
                    principal.actorType(),
                    action + "_SCOPE_DENIED",
                    "Branch",
                    branchId,
                    null,
                    "Branch is outside membership location assignment"
            ));
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this branch");
        }
    }

    private void enforceWarehouseScope(AuthenticatedPrincipal principal, UUID warehouseId, String action) {
        if (!principal.companyWideLocationAccess() && !principal.allowedWarehouseIds().contains(warehouseId)) {
            auditEventPublisher.recordImmediate(AuditEventRequest.denied(
                    principal.activeCompanyId(),
                    principal.principalId(),
                    principal.actorType(),
                    action + "_SCOPE_DENIED",
                    "Warehouse",
                    warehouseId,
                    null,
                    "Warehouse is outside membership location assignment"
            ));
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this warehouse");
        }
    }

    private UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    private OrganizationStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OrganizationStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_STATUS", "Invalid organization status: " + raw);
        }
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private BranchView toBranchView(BranchEntity entity) {
        return new BranchView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getBranchCode(),
                entity.getBranchName(),
                entity.getAddress(),
                entity.getPhoneNumber(),
                entity.getStatus().name(),
                entity.getCreatedAt()
        );
    }

    private WarehouseView toWarehouseView(WarehouseEntity entity) {
        return new WarehouseView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getBranchId(),
                entity.getWarehouseCode(),
                entity.getWarehouseName(),
                entity.getAddress(),
                entity.getStatus().name(),
                entity.getCreatedAt()
        );
    }

    private LocationAssignmentView toAssignmentView(LocationAssignmentEntity entity) {
        return new LocationAssignmentView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getMembershipId(),
                entity.getBranchId(),
                entity.getWarehouseId(),
                entity.getAssignmentType().name(),
                entity.getCreatedAt()
        );
    }

    private record ValidatedTarget(LocationAssignmentType type, UUID branchId, UUID warehouseId) {
    }
}

