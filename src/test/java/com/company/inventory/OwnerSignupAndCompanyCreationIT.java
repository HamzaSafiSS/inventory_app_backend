package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.identity.application.PlatformProvisioningPort;
import com.company.inventory.testing.PostgresIntegrationTest;
import com.company.inventory.testing.TestAuthNotificationConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
class OwnerSignupAndCompanyCreationIT {

    private static final String STRONG_PASS = "OwnerPass!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformProvisioningPort platformProvisioningPort;

    @Test
    void seededSuperAdminExistsAndSuperAdminCanLoginAndManagePlatform() throws Exception {
        Integer seededCount = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM users u
                JOIN platform_role_assignments pra ON pra.user_id = u.id AND pra.status = 'ACTIVE'
                JOIN roles r ON r.id = pra.role_id AND r.role_code = 'SUPER_ADMINISTRATOR'
                WHERE LOWER(u.email) = 'superadmin@enterpriseinventory.com'
                  AND u.account_status = 'ACTIVE'
                """,
                Integer.class
        );
        assertThat(seededCount).isEqualTo(1);

        String superEmail = "it-super-" + shortRand() + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("IT SuperAdmin", superEmail, STRONG_PASS);

        MvcResult loginRes = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", superEmail,
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.actorType").value("SUPER_ADMIN"))
                .andExpect(jsonPath("$.data.user.companyOwner").value(false))
                .andReturn();

        String superToken = readJson(loginRes).get("data").get("accessToken").asString();

        mockMvc.perform(get(ApiPaths.PLATFORM_BASE + "/companies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.PLATFORM_BASE + "/users")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken))
                .andExpect(status().isOk());

        // Super Admin must use /platform/companies, not the owner self-service /companies endpoint
        mockMvc.perform(post(ApiPaths.COMPANIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "SA-DENY-" + shortRand(),
                                "companyName", "Denied SuperAdmin Self Create"
                        ))))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerMustSignupAndLoginBeforeCreatingCompanyAndNonOwnersAreRejected() throws Exception {
        String suffix = shortRand();
        String ownerEmail = "owner-" + suffix + "@business.et";

        // Unauthenticated company creation is rejected
        mockMvc.perform(post(ApiPaths.COMPANIES_BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "UNAUTH-" + suffix,
                                "companyName", "Unauthenticated Co"
                        ))))
                .andExpect(status().isUnauthorized());

        // 1. Register as a Company Owner (supports 4+ character passwords including numbers only)
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/register-owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Numeric Pass Owner",
                                "email", "num-" + ownerEmail,
                                "password", "1234"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.companyOwner").value(true));

        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/register-owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Abebe Owner",
                                "email", ownerEmail,
                                "phoneNumber", "+251911223344",
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.email").value(ownerEmail))
                .andExpect(jsonPath("$.data.accountStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.companyOwner").value(true));

        // 2. Log in as the registered Company Owner (initially zero memberships)
        MvcResult loginRes = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", ownerEmail, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.actorType").value("INTERNAL_USER"))
                .andExpect(jsonPath("$.data.user.companyOwner").value(true))
                .andExpect(jsonPath("$.data.activeCompany").doesNotExist())
                .andReturn();

        String ownerAccessToken = readJson(loginRes).get("data").get("accessToken").asString();

        // 3. Create a company while authenticated as Company Owner
        String companyCode = "OWN-" + suffix;
        MvcResult createCompanyRes = mockMvc.perform(post(ApiPaths.COMPANIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", companyCode,
                                "companyName", "Abebe Enterprise PLC",
                                "defaultCurrency", "ETB"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.companyCode").value(companyCode.toUpperCase()))
                .andExpect(jsonPath("$.data.companyName").value("Abebe Enterprise PLC"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();

        UUID companyId = UUID.fromString(readJson(createCompanyRes).get("data").get("id").asString());

        // 4. Switch active company context -> receives COMPANY_OWNER role and company permissions
        MvcResult switchRes = mockMvc.perform(post(ApiPaths.ME_BASE + "/active-company")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAccessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("companyId", companyId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeCompany.companyId").value(companyId.toString()))
                .andExpect(jsonPath("$.data.activeCompany.roles", hasItem("COMPANY_OWNER")))
                .andReturn();

        String scopedOwnerToken = readJson(switchRes).get("data").get("accessToken").asString();

        mockMvc.perform(get(ApiPaths.COMPANIES_BASE + "/current")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + scopedOwnerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.companyName").value("Abebe Enterprise PLC"));

        // 5. Ordinary invited employee (non-owner) cannot create a company
        UUID companyAdminRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM roles WHERE role_code = 'COMPANY_ADMINISTRATOR' AND company_id IS NULL",
                UUID.class
        );
        String staffEmail = "staff-" + suffix + "@business.et";
        mockMvc.perform(post(ApiPaths.USERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + scopedOwnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Invited Staff",
                                "email", staffEmail,
                                "initialPassword", STRONG_PASS,
                                "sendActivationToken", false,
                                "roleIds", java.util.List.of(companyAdminRoleId)
                        ))))
                .andExpect(status().isCreated());

        Boolean staffIsOwner = jdbcTemplate.queryForObject(
                "SELECT is_company_owner FROM users WHERE LOWER(email) = LOWER(?)",
                Boolean.class,
                staffEmail
        );
        assertThat(staffIsOwner).isFalse();

        MvcResult staffLoginRes = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", staffEmail, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.companyOwner").value(false))
                .andReturn();

        String staffToken = readJson(staffLoginRes).get("data").get("accessToken").asString();

        mockMvc.perform(post(ApiPaths.COMPANIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "STAFF-" + suffix,
                                "companyName", "Unauthorized Staff Company"
                        ))))
                .andExpect(status().isForbidden());

        // 6. Customer portal account cannot create a company
        String portalEmail = "portal-" + suffix + "@mail.et";
        mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Portal Customer",
                                "email", portalEmail,
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isCreated());

        MvcResult portalLoginRes = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", portalEmail, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andReturn();

        String portalToken = readJson(portalLoginRes).get("data").get("accessToken").asString();

        mockMvc.perform(post(ApiPaths.COMPANIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "PORTAL-" + suffix,
                                "companyName", "Unauthorized Portal Company"
                        ))))
                .andExpect(status().isForbidden());
    }

    @Test
    void companyOwnerCanCreateAndAssignCompanyAdministratorToExistingCompany() throws Exception {
        String suffix = shortRand();
        String ownerEmail = "owner-adm-" + suffix + "@business.et";

        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/register-owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Multi Co Owner",
                                "email", ownerEmail,
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isCreated());

        MvcResult ownerLogin = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", ownerEmail, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andReturn();
        String ownerToken = readJson(ownerLogin).get("data").get("accessToken").asString();

        // Create two existing companies as the Company Owner
        MvcResult comp1Res = mockMvc.perform(post(ApiPaths.COMPANIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "CO1-" + suffix,
                                "companyName", "Existing Company One"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID company1Id = UUID.fromString(readJson(comp1Res).get("data").get("id").asString());

        MvcResult comp2Res = mockMvc.perform(post(ApiPaths.COMPANIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "CO2-" + suffix,
                                "companyName", "Existing Company Two"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID company2Id = UUID.fromString(readJson(comp2Res).get("data").get("id").asString());

        // Owner creates and assigns a Company Administrator to Existing Company Two (even without switching active company)
        String adminEmail = "comp2-admin-" + suffix + "@business.et";
        mockMvc.perform(post(ApiPaths.COMPANIES_BASE + "/" + company2Id + "/administrators")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Hana Company Admin",
                                "email", adminEmail,
                                "phoneNumber", "+251911223355",
                                "initialPassword", STRONG_PASS,
                                "sendActivationToken", false
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.companyId").value(company2Id.toString()))
                .andExpect(jsonPath("$.data.email").value(adminEmail))
                .andExpect(jsonPath("$.data.accountStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.membershipStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.roles", hasItem("COMPANY_ADMINISTRATOR")));

        // Verify the assigned Company Administrator appears in the company's administrators list
        mockMvc.perform(get(ApiPaths.COMPANIES_BASE + "/" + company2Id + "/administrators")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].email", hasItem(adminEmail)));

        // Verify the newly created Company Administrator can log into Existing Company Two with COMPANY_ADMINISTRATOR role
        MvcResult adminLoginRes = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", adminEmail, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.companyOwner").value(false))
                .andExpect(jsonPath("$.data.activeCompany.companyId").value(company2Id.toString()))
                .andExpect(jsonPath("$.data.activeCompany.roles", hasItem("COMPANY_ADMINISTRATOR")))
                .andReturn();

        String adminToken = readJson(adminLoginRes).get("data").get("accessToken").asString();

        // The Company Administrator cannot create another Company Administrator via the owner-only endpoint
        mockMvc.perform(post(ApiPaths.COMPANIES_BASE + "/" + company2Id + "/administrators")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Denied Admin",
                                "email", "denied-" + suffix + "@business.et",
                                "initialPassword", STRONG_PASS,
                                "sendActivationToken", false
                        ))))
                .andExpect(status().isForbidden());

        // Another Company Owner cannot create a Company Administrator in a company they do not own
        String otherOwnerEmail = "other-owner-" + suffix + "@business.et";
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/register-owner")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Other Owner",
                                "email", otherOwnerEmail,
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isCreated());
        String otherOwnerToken = readJson(mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", otherOwnerEmail, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andReturn()).get("data").get("accessToken").asString();

        mockMvc.perform(post(ApiPaths.COMPANIES_BASE + "/" + company1Id + "/administrators")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + otherOwnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Intruder Admin",
                                "email", "intruder-" + suffix + "@business.et",
                                "initialPassword", STRONG_PASS,
                                "sendActivationToken", false
                        ))))
                .andExpect(status().isForbidden());
    }

    private String json(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String shortRand() {
        return UUID.randomUUID().toString().substring(0, 8);
    }
}

