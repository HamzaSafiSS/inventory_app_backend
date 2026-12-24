package com.company.inventory.identity.api;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.SecurityConfig;
import com.company.inventory.common.exception.GlobalExceptionHandler;
import com.company.inventory.common.web.CompanyContextFilter;
import com.company.inventory.common.web.CorrelationIdFilter;
import com.company.inventory.identity.application.UserManagementService;
import com.company.inventory.identity.infrastructure.AuthorizationGuard;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserManagementController.class)
@Import({
        SecurityConfig.class,
        GlobalExceptionHandler.class,
        CorrelationIdFilter.class,
        CompanyContextFilter.class,
        AuthorizationGuard.class
})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
        "app.name=Enterprise Inventory Test",
        "app.default-currency=ETB",
        "app.cors.allowed-origins[0]=http://localhost:5173",
        "app.open-api.enabled=false",
        "app.open-api.title=Test API",
        "app.open-api.version=v1",
        "app.open-api.description=Test",
        "app.pagination.default-size=20",
        "app.pagination.max-size=100",
        "app.idempotency.ttl-hours=24"
})
class UserManagementControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserManagementService userManagementService;

    @Test
    void companyAdministratorCallsListUsersWithPrincipalContext() throws Exception {
        UUID companyId = UUID.randomUUID();
        UUID adminId = UUID.randomUUID();
        UUID staffId = UUID.randomUUID();

        AuthenticatedPrincipal admin = new AuthenticatedPrincipal(
                adminId, "admin@acme.et", "Company Admin", "INTERNAL_USER",
                UUID.randomUUID(), companyId, UUID.randomUUID(),
                Set.of("COMPANY_ADMINISTRATOR"), Set.of("USER_VIEW"),
                Set.of(), Set.of(), true, false
        );
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(admin, null, List.of());

        UserManagementService.CompanyUserView staffView = new UserManagementService.CompanyUserView(
                staffId,
                UUID.randomUUID(),
                companyId,
                "Staff User",
                "staff@acme.et",
                null,
                "ACTIVE",
                "ACTIVE",
                Set.of("WAREHOUSE_STAFF"),
                null
        );

        when(userManagementService.listCompanyUsers(eq(admin), any()))
                .thenReturn(new PagedResponse<>(List.of(staffView), 0, 20, 1, 1));

        mockMvc.perform(get(ApiPaths.USERS_BASE).with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].email").value("staff@acme.et"));
    }
}

