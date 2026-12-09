package com.company.inventory.procurement.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "company_procurement_policies")
public class CompanyProcurementPolicyEntity extends TenantScopedEntity {

    @Column(name = "approval_required", nullable = false)
    private boolean approvalRequired;

    @Column(
            name = "auto_approve_below_amount",
            precision = MoneyConstants.DATABASE_PRECISION,
            scale = MoneyConstants.DATABASE_SCALE
    )
    private BigDecimal autoApproveBelowAmount;

    @Column(name = "allow_creator_self_approval", nullable = false)
    private boolean allowCreatorSelfApproval;

    protected CompanyProcurementPolicyEntity() {
    }

    public CompanyProcurementPolicyEntity(
            UUID companyId,
            boolean approvalRequired,
            BigDecimal autoApproveBelowAmount,
            boolean allowCreatorSelfApproval
    ) {
        assignCompanyId(companyId);
        this.approvalRequired = approvalRequired;
        this.autoApproveBelowAmount = validateThreshold(autoApproveBelowAmount);
        this.allowCreatorSelfApproval = allowCreatorSelfApproval;
    }

    public void updatePolicy(
            boolean approvalRequired,
            BigDecimal autoApproveBelowAmount,
            boolean allowCreatorSelfApproval
    ) {
        this.approvalRequired = approvalRequired;
        this.autoApproveBelowAmount = validateThreshold(autoApproveBelowAmount);
        this.allowCreatorSelfApproval = allowCreatorSelfApproval;
    }

    public boolean requiresApprovalForAmount(BigDecimal totalAmount) {
        if (!approvalRequired) {
            return false;
        }
        if (autoApproveBelowAmount != null && totalAmount != null
                && totalAmount.compareTo(autoApproveBelowAmount) < 0) {
            return false;
        }
        return true;
    }

    private BigDecimal validateThreshold(BigDecimal raw) {
        if (raw == null) {
            return null;
        }
        BigDecimal norm = MoneyConstants.normalizeStorageAmount(raw);
        if (norm.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException(
                    "INVALID_APPROVAL_THRESHOLD",
                    "autoApproveBelowAmount must be zero or greater"
            );
        }
        return norm;
    }

    public boolean isApprovalRequired() {
        return approvalRequired;
    }

    public BigDecimal getAutoApproveBelowAmount() {
        return autoApproveBelowAmount;
    }

    public boolean isAllowCreatorSelfApproval() {
        return allowCreatorSelfApproval;
    }
}

