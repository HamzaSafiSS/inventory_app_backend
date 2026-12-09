package com.company.inventory.supplier.domain;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.customer.domain.CustomerAddressEntity;
import com.company.inventory.customer.domain.CustomerAddressType;
import com.company.inventory.customer.domain.CustomerContactEntity;
import com.company.inventory.customer.domain.CustomerRecordStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SupplierAndCustomerDomainRulesTest {

    @Test
    void supplierProductNormalizesMonetaryPrecisionAndValidatesCurrencyAndPrice() {
        UUID companyId = UUID.randomUUID();
        UUID supplierId = UUID.randomUUID();
        UUID variantId = UUID.randomUUID();

        assertThatThrownBy(() -> new SupplierProductEntity(
                companyId, supplierId, variantId, "SUP-1", new BigDecimal("-1.00"), "ETB", false
        )).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Last purchase price must not be negative");

        assertThatThrownBy(() -> new SupplierProductEntity(
                companyId, supplierId, variantId, "SUP-1", new BigDecimal("10.00"), "EURO", false
        )).isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("3-letter ISO code");

        SupplierProductEntity mapping = new SupplierProductEntity(
                companyId, supplierId, variantId, "SUP-1", new BigDecimal("250.12346"), "etb", true
        );
        assertThat(mapping.getLastPurchasePrice()).isEqualByComparingTo("250.1235");
        assertThat(mapping.getCurrency()).isEqualTo("ETB");
        assertThat(mapping.isPreferredSupplier()).isTrue();

        mapping.update(null, false, null, false, null, null, SupplierStatus.INACTIVE);
        assertThat(mapping.getStatus()).isEqualTo(SupplierStatus.INACTIVE);
        assertThat(mapping.isPreferredSupplier()).isFalse();
    }

    @Test
    void deactivatingContactsAndAddressesClearsPrimaryAndDefaultFlags() {
        UUID companyId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

        SupplierContactEntity supplierContact = new SupplierContactEntity(
                companyId, ownerId, "Abebe Bikila", "abebe@supplier.et", "+251911000001", "Sales", true
        );
        supplierContact.update(null, null, null, null, null, SupplierStatus.INACTIVE);
        assertThat(supplierContact.isPrimaryContact()).isFalse();

        CustomerContactEntity customerContact = new CustomerContactEntity(
                companyId, ownerId, "Sara Tadesse", "sara@customer.et", "+251911000002", "Buyer", true
        );
        customerContact.update(null, null, null, null, null, CustomerRecordStatus.INACTIVE);
        assertThat(customerContact.isPrimaryContact()).isFalse();

        CustomerAddressEntity address = new CustomerAddressEntity(
                companyId, ownerId, CustomerAddressType.DELIVERY, "Ethiopia", "Addis Ababa", "Addis Ababa",
                "Bole", "Cameroon St", "Near Medhanialem", true
        );
        address.update(null, null, null, null, null, null, null, null, CustomerRecordStatus.INACTIVE);
        assertThat(address.isDefault()).isFalse();
    }
}

