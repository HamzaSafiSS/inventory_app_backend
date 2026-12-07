package com.company.inventory.common.domain;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DomainBaseConventionsTest {

    @Test
    void appendOnlyEntityRejectsUpdateAndDeleteLifecycleHooks() throws Exception {
        SampleAppendOnlyEntity entity = new SampleAppendOnlyEntity();
        entity.onCreateTimestamp();
        assertThat(entity.getCreatedAt()).isNotNull();

        Method updateHook = AppendOnlyEntity.class.getDeclaredMethod("rejectMutationOnUpdate");
        updateHook.setAccessible(true);
        assertThatThrownBy(() -> updateHook.invoke(entity))
                .hasCauseInstanceOf(IllegalStateException.class);

        Method deleteHook = AppendOnlyEntity.class.getDeclaredMethod("rejectMutationOnDelete");
        deleteHook.setAccessible(true);
        assertThatThrownBy(() -> deleteHook.invoke(entity))
                .hasCauseInstanceOf(IllegalStateException.class);
    }

    @Test
    void tenantScopedEntityEnforcesImmutableCompanyId() {
        SampleTenantEntity entity = new SampleTenantEntity();
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();

        assertThatThrownBy(() -> entity.initCompany(null))
                .isInstanceOf(IllegalArgumentException.class);

        entity.initCompany(companyA);
        entity.initCompany(companyA); // Idempotent assignment of same company is safe
        assertThat(entity.getCompanyId()).isEqualTo(companyA);

        assertThatThrownBy(() -> entity.initCompany(companyB))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void moneyConstantsNormalizePrecisionUsingDecimalArithmetic() {
        assertThat(MoneyConstants.DEFAULT_CURRENCY_CODE).isEqualTo("ETB");
        assertThat(MoneyConstants.normalizeStorageAmount(new BigDecimal("125.45678")))
                .isEqualByComparingTo("125.4568");
        assertThat(MoneyConstants.normalizeDisplayAmount(new BigDecimal("125.455")))
                .isEqualByComparingTo("125.46");
        assertThat(MoneyConstants.normalizeStorageAmount(null)).isNull();
    }

    static class SampleAppendOnlyEntity extends AppendOnlyEntity {
    }

    static class SampleTenantEntity extends TenantScopedEntity {
        void initCompany(UUID companyId) {
            assignCompanyId(companyId);
        }
    }
}

