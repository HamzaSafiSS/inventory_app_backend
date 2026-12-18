package com.company.inventory.tenant.application;

import com.company.inventory.common.api.PagedResponse;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CompanyManagementPort {

    CompanyView createCompany(CreateCompanyCommand command, UUID actorUserId, String ipAddress);

    CompanyView createCompanyForOwner(CreateCompanyCommand command, UUID ownerUserId, String ipAddress);

    CompanyView updateCompany(UUID companyId, UpdateCompanyCommand command, UUID actorUserId, String ipAddress);

    CompanyView getCompany(UUID companyId);

    Optional<CompanyView> findCompany(UUID companyId);

    CompanyView requireActiveCompany(UUID companyId);

    PagedResponse<CompanyView> listCompanies(String search, String status, Pageable pageable);

    List<UUID> findActiveCompanyIds();

    InventoryPolicySnapshot getInventoryPolicyForCompany(UUID companyId);

    record InventoryPolicySnapshot(
            UUID companyId,
            int onlineReservationDurationMinutes,
            String defaultReservationPolicy,
            boolean staffOrderAutoExpire
    ) {
    }
}

