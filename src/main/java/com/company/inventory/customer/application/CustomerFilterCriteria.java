package com.company.inventory.customer.application;

import com.company.inventory.common.api.BaseFilterCriteria;

public class CustomerFilterCriteria extends BaseFilterCriteria {

    private String customerType;

    public String getCustomerType() {
        return customerType;
    }

    public void setCustomerType(String customerType) {
        this.customerType = customerType;
    }
}

