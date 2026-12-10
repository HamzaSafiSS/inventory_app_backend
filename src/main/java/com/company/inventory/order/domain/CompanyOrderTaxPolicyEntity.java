package com.company.inventory.order.domain;

import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "company_order_tax_policies")
public class CompanyOrderTaxPolicyEntity extends TenantScopedEntity {

    @Column(name = "tax_label", nullable = false, length = 60)
    private String taxLabel;

    @Column(name = "default_tax_rate_percent", nullable = false, precision = 7, scale = 4)
    private BigDecimal defaultTaxRatePercent;

    @Column(name = "shipping_taxable", nullable = false)
    private boolean shippingTaxable;

    protected CompanyOrderTaxPolicyEntity() {
    }

    public CompanyOrderTaxPolicyEntity(
            UUID companyId,
            String taxLabel,
            BigDecimal defaultTaxRatePercent,
            boolean shippingTaxable
    ) {
        assignCompanyId(companyId);
        this.taxLabel = normalizeLabel(taxLabel);
        this.defaultTaxRatePercent = validateRate(defaultTaxRatePercent);
        this.shippingTaxable = shippingTaxable;
    }

    public void update(String taxLabel, BigDecimal defaultTaxRatePercent, boolean shippingTaxable) {
        this.taxLabel = normalizeLabel(taxLabel);
        this.defaultTaxRatePercent = validateRate(defaultTaxRatePercent);
        this.shippingTaxable = shippingTaxable;
    }

    private String normalizeLabel(String raw) {
        if (raw == null || raw.isBlank()) {
            return "VAT";
        }
        return raw.trim();
    }

    private BigDecimal validateRate(BigDecimal raw) {
        BigDecimal rate = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (rate.compareTo(BigDecimal.ZERO) < 0 || rate.compareTo(new BigDecimal("100")) > 0) {
            throw new BusinessRuleException(
                    "INVALID_TAX_RATE",
                    "defaultTaxRatePercent must be between 0 and 100"
            );
        }
        return rate;
    }

    public String getTaxLabel() {
        return taxLabel;
    }

    public BigDecimal getDefaultTaxRatePercent() {
        return defaultTaxRatePercent;
    }

    public boolean isShippingTaxable() {
        return shippingTaxable;
    }
}

