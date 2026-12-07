package com.company.inventory.organization.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Public application interface of {@code organization} used by authorization
 * and employee invitation workflows to resolve and validate branch/warehouse scope.
 */
public interface LocationScopePort {

    LocationScopeSnapshot resolveScope(UUID companyId, UUID membershipId, Set<String> roleCodes);

    void validateLocationsBelongToCompany(UUID companyId, List<LocationAssignmentSpec> specs);

    void assignLocationsForMembership(
            UUID companyId,
            UUID membershipId,
            List<LocationAssignmentSpec> specs,
            UUID actorUserId,
            String ipAddress
    );

    OrganizationSummaryView getCompanyOrganizationSummary(UUID companyId);

    record OrganizationSummaryView(long branchCount, long warehouseCount) {
    }
}

