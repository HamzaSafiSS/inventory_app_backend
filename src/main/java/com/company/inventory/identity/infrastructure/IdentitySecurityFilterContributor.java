package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.web.SecurityFilterContributor;
import jakarta.servlet.Filter;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
class IdentitySecurityFilterContributor implements SecurityFilterContributor {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    IdentitySecurityFilterContributor(
            PrincipalAuthenticationResolver resolver,
            ObjectMapper objectMapper
    ) {
        this.jwtAuthenticationFilter = new JwtAuthenticationFilter(resolver, objectMapper);
    }

    @Override
    public Filter securityFilter() {
        return jwtAuthenticationFilter;
    }

    @Override
    public int getOrder() {
        return 10;
    }
}

