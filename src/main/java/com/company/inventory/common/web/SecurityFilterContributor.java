package com.company.inventory.common.web;

import jakarta.servlet.Filter;
import org.springframework.core.Ordered;

/**
 * Extension point allowing {@code identity} / {@code tenant} security filters to plug
 * into {@code common.config.SecurityConfig} without creating reverse dependencies from
 * {@code common} to business modules.
 */
public interface SecurityFilterContributor extends Ordered {

    Filter securityFilter();

    @Override
    default int getOrder() {
        return 0;
    }
}

