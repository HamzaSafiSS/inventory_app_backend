package com.company.inventory.catalog.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "units_of_measure")
public class UnitOfMeasureEntity extends TenantScopedEntity {

    @Column(name = "unit_name", nullable = false, length = 100)
    private String unitName;

    @Column(name = "unit_symbol", nullable = false, length = 30)
    private String unitSymbol;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private CatalogStatus status;

    protected UnitOfMeasureEntity() {
    }

    public UnitOfMeasureEntity(
            UUID companyId,
            String unitName,
            String unitSymbol,
            String description
    ) {
        assignCompanyId(companyId);
        this.unitName = Objects.requireNonNull(unitName, "unitName is required");
        this.unitSymbol = Objects.requireNonNull(unitSymbol, "unitSymbol is required");
        this.description = description;
        this.status = CatalogStatus.ACTIVE;
    }

    public void update(String unitName, String unitSymbol, String description, CatalogStatus status) {
        if (unitName != null && !unitName.isBlank()) {
            this.unitName = unitName.trim();
        }
        if (unitSymbol != null && !unitSymbol.isBlank()) {
            this.unitSymbol = unitSymbol.trim();
        }
        if (description != null) {
            this.description = description.trim();
        }
        if (status != null) {
            this.status = status;
        }
    }

    public String getUnitName() {
        return unitName;
    }

    public String getUnitSymbol() {
        return unitSymbol;
    }

    public String getDescription() {
        return description;
    }

    public CatalogStatus getStatus() {
        return status;
    }
}

