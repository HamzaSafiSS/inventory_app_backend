package com.company.inventory.customer.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class CustomerDomainRulesTest {

    @Test
    void deactivatingContactsAndAddressesClearsPrimaryAndDefaultFlags() {
        UUID companyId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();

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

