package com.company.inventory.identity.api;

import com.company.inventory.common.api.ApiPaths;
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
import org.springframework.http.MediaType;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CompanyAdministratorController.class)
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
class CompanyAdministratorControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserManagementService userManagementService;

    @Test
    void registeredCompanyOwnerCanCreateAndListCompanyAdministrators() throws Exception {
        UUID companyId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        UUID adminUserId = UUID.randomUUID();
        UUID membershipId = UUID.randomUUID();

        AuthenticatedPrincipal owner = new AuthenticatedPrincipal(
                ownerId, "owner@acme.et", "Owner", "INTERNAL_USER",
                UUID.randomUUID(), null, null, Set.of(), Set.of(), Set.of(), Set.of(), false, true
        );
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(owner, null, List.of());

        UserManagementService.CompanyUserView view = new UserManagementService.CompanyUserView(
                adminUserId,
                membershipId,
                companyId,
                "Hana Admin",
                "hana@acme.et",
                "+251911223344",
                "ACTIVE",
                "ACTIVE",
                Set.of("COMPANY_ADMINISTRATOR"),
                null
        );

        when(userManagementService.createCompanyAdministrator(eq(owner), eq(companyId), any(), any()))
                .thenReturn(view);
        when(userManagementService.listCompanyAdministrators(owner, companyId))
                .thenReturn(List.of(view));

        mockMvc.perform(post(ApiPaths.COMPANIES_BASE + "/" + companyId + "/administrators")
                        .with(authentication(auth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Hana Admin",
                                  "email": "hana@acme.et",
                                  "phoneNumber": "+251911223344",
                                  "initialPassword": "Password123",
                                  "sendActivationToken": false
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.userId").value(adminUserId.toString()))
                .andExpect(jsonPath("$.data.companyId").value(companyId.toString()))
                .andExpect(jsonPath("$.data.roles[0]").value("COMPANY_ADMINISTRATOR"));

        mockMvc.perform(get(ApiPaths.COMPANIES_BASE + "/" + companyId + "/administrators")
                        .with(authentication(auth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].email").value("hana@acme.et"));
    }

    @Test
    void nonCompanyOwnerIsRejectedWithForbidden() throws Exception {
        UUID companyId = UUID.randomUUID();
        AuthenticatedPrincipal staff = new AuthenticatedPrincipal(
                UUID.randomUUID(), "staff@acme.et", "Staff", "INTERNAL_USER",
                UUID.randomUUID(), companyId, UUID.randomUUID(),
                Set.of("COMPANY_ADMINISTRATOR"), Set.of("USER_MANAGE"), Set.of(), Set.of(), true, false
        );
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(staff, null, List.of());

        mockMvc.perform(post(ApiPaths.COMPANIES_BASE + "/" + companyId + "/administrators")
                        .with(authentication(auth))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Other Admin",
                                  "email": "other@acme.et",
                                  "initialPassword": "Password123",
                                  "sendActivationToken": false
                                }
                                """))
                .andExpect(status().isForbidden());
    }
}

