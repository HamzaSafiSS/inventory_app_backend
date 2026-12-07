package com.company.inventory.tenant.application;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TenantContextHolderTest {

    @AfterEach
    void cleanup() {
        TenantContextHolder.clear();
    }

    @Test
    void storesAndClearsVerifiedTenantContext() {
        UUID companyId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        TenantContext context = new TenantContext(companyId, actorId, ActorType.INTERNAL_USER, "corr-1");

        TenantContextHolder.set(context);

        assertThat(TenantContextHolder.get()).contains(context);
        assertThat(TenantContextHolder.requireContext()).isEqualTo(context);
        assertThat(TenantContextHolder.requireCompanyId()).isEqualTo(companyId);

        TenantContextHolder.clear();
        assertThat(TenantContextHolder.get()).isEmpty();
    }

    @Test
    void throwsWhenContextOrCompanyIdMissing() {
        assertThatThrownBy(TenantContextHolder::requireContext)
                .isInstanceOf(IllegalStateException.class);

        TenantContextHolder.set(new TenantContext(null, UUID.randomUUID(), ActorType.SUPER_ADMIN, "corr-2"));
        assertThatThrownBy(TenantContextHolder::requireCompanyId)
                .isInstanceOf(IllegalStateException.class);
    }
}

