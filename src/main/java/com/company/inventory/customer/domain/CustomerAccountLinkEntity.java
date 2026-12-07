package com.company.inventory.customer.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "customer_account_links")
public class CustomerAccountLinkEntity extends TenantScopedEntity {

    @Column(name = "customer_account_id", nullable = false, updatable = false)
    private UUID customerAccountId;

    @Column(name = "customer_id", nullable = false, updatable = false)
    private UUID customerId;

    @Column(name = "linked_at", nullable = false)
    private Instant linkedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "link_status", nullable = false, length = 30)
    private CustomerLinkStatus linkStatus;

    protected CustomerAccountLinkEntity() {
    }

    public CustomerAccountLinkEntity(UUID companyId, UUID customerAccountId, UUID customerId, Instant linkedAt) {
        assignCompanyId(companyId);
        this.customerAccountId = customerAccountId;
        this.customerId = customerId;
        this.linkedAt = linkedAt != null ? linkedAt : Instant.now();
        this.linkStatus = CustomerLinkStatus.ACTIVE;
    }

    public void updateLinkStatus(CustomerLinkStatus linkStatus) {
        this.linkStatus = linkStatus;
    }

    public UUID getCustomerAccountId() {
        return customerAccountId;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public Instant getLinkedAt() {
        return linkedAt;
    }

    public CustomerLinkStatus getLinkStatus() {
        return linkStatus;
    }
}

