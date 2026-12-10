package com.company.inventory.order.application;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface OrderTaxPolicyService {

    OrderTaxPolicyView getTaxPolicy(AuthenticatedPrincipal principal);

    OrderTaxPolicyView updateTaxPolicy(
            AuthenticatedPrincipal principal,
            UpdateOrderTaxPolicyCommand command,
            String ipAddress
    );

    record UpdateOrderTaxPolicyCommand(
            @NotBlank(message = "taxLabel is required") @Size(max = 60) String taxLabel,
            @NotNull(message = "defaultTaxRatePercent is required")
            @DecimalMin(value = "0.0", inclusive = true, message = "defaultTaxRatePercent must be >= 0")
            @DecimalMax(value = "100.0", inclusive = true, message = "defaultTaxRatePercent must be <= 100")
            BigDecimal defaultTaxRatePercent,
            @NotNull(message = "shippingTaxable is required") Boolean shippingTaxable
    ) {
    }

    record OrderTaxPolicyView(
            UUID id,
            UUID companyId,
            String taxLabel,
            BigDecimal defaultTaxRatePercent,
            boolean shippingTaxable,
            Instant updatedAt
    ) {
    }
}

