package com.company.inventory.procurement.application;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface ProcurementPolicyService {

    ProcurementPolicyView getPolicy(AuthenticatedPrincipal principal);

    ProcurementPolicyView updatePolicy(
            AuthenticatedPrincipal principal,
            UpdateProcurementPolicyCommand command,
            String ipAddress
    );

    record UpdateProcurementPolicyCommand(
            @NotNull(message = "approvalRequired is required")
            Boolean approvalRequired,
            @DecimalMin(value = "0.0", inclusive = true, message = "autoApproveBelowAmount must be zero or greater")
            BigDecimal autoApproveBelowAmount,
            Boolean clearAutoApproveBelowAmount,
            @NotNull(message = "allowCreatorSelfApproval is required")
            Boolean allowCreatorSelfApproval
    ) {
    }

    record ProcurementPolicyView(
            UUID id,
            UUID companyId,
            boolean approvalRequired,
            BigDecimal autoApproveBelowAmount,
            boolean allowCreatorSelfApproval,
            Instant updatedAt
    ) {
    }
}

