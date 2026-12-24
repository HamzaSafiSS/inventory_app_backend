package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.web.HttpHeaderConstants;
import com.company.inventory.identity.application.PlatformProvisioningPort;
import com.company.inventory.testing.PostgresIntegrationTest;
import com.company.inventory.testing.TestAuthNotificationConfig;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.AbstractSerializer;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL + MockMvc security verification suite covering Phase 6:
 * authentication, password policy, JWT validation, HttpOnly refresh cookie rotation & reuse detection,
 * CSRF protection, multi-company memberships, context switching, RBAC, location scope,
 * customer portal isolation, Super Administrator restrictions/auditing, and anti-escalation controls.
 */
@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase6SecurityAndAuthIT {

    private static final String STRONG_PASS = "StrongPass!2026";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private PlatformProvisioningPort platformProvisioningPort;

    @Autowired
    private SecurityProperties securityProperties;

    @Autowired
    private TestAuthNotificationConfig.TokenCaptureNotificationAdapter notificationCollector;

    private String superAdminEmail;
    private UUID companyAId;
    private UUID companyBId;
    private UUID roleOwnerId;
    private UUID roleAdminId;
    private UUID roleBranchManagerId;
    private UUID roleWarehouseStaffId;
    private UUID roleSalesCashierId;
    private UUID roleDeliveryId;
    private UUID roleSuperAdminId;
    private UUID roleCustomerId;

    @BeforeAll
    void setUpPlatformAndCompanies() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        superAdminEmail = "superadmin-" + suffix + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Platform Root", superAdminEmail, STRONG_PASS);

        roleSuperAdminId = roleId("SUPER_ADMINISTRATOR");
        roleOwnerId = roleId("COMPANY_OWNER");
        roleAdminId = roleId("COMPANY_ADMINISTRATOR");
        roleBranchManagerId = roleId("BRANCH_WAREHOUSE_MANAGER");
        roleWarehouseStaffId = roleId("WAREHOUSE_STAFF");
        roleSalesCashierId = roleId("SALES_STAFF_CASHIER");
        roleDeliveryId = roleId("DELIVERY_PERSONNEL");
        roleCustomerId = roleId("CUSTOMER");

        AuthCookiesAndToken superLogin = loginInternal(superAdminEmail, STRONG_PASS, null);

        MvcResult resA = mockMvc.perform(post(ApiPaths.PLATFORM_BASE + "/companies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "ACME-" + suffix,
                                "companyName", "Acme Ethiopia Trading"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        companyAId = UUID.fromString(readJson(resA).get("data").get("id").asString());

        MvcResult resB = mockMvc.perform(post(ApiPaths.PLATFORM_BASE + "/companies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "BLUE-" + suffix,
                                "companyName", "Blue Nile Distributors"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        companyBId = UUID.fromString(readJson(resB).get("data").get("id").asString());
    }

    @Test
    void internalSelfRegistrationIsDisabledByPolicy() throws Exception {
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Rogue User",
                                "email", "rogue-" + UUID.randomUUID() + "@evil.et",
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("INTERNAL_SELF_REGISTRATION_DISABLED"));
    }

    @Test
    void loginSetsSecureHttpOnlyCookiesHashesPasswordAndProtectsAgainstBruteForceAndDisabledAccounts() throws Exception {
        String email = "owner-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.et";
        UUID userId = provisionUserWithMembership(companyAId, "Acme Owner", email, STRONG_PASS, roleOwnerId);

        // Verify password is BCrypt hashed in DB and never stored plaintext
        String storedHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE id = ?", String.class, userId
        );
        assertThat(storedHash).isNotBlank().startsWith("$2").isNotEqualTo(STRONG_PASS);

        // Successful login returns Bearer token and HttpOnly Secure SameSite=Lax refresh cookie
        MvcResult loginResult = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.rawRefreshToken").doesNotExist())
                .andExpect(jsonPath("$.data.activeCompany.companyId").value(companyAId.toString()))
                .andReturn();

        List<String> setCookies = loginResult.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(setCookies).anySatisfy(cookie -> assertThat(cookie)
                .contains("ei_refresh_token=")
                .contains("HttpOnly")
                .contains("Secure")
                .contains("SameSite=Lax")
                .contains("Path=/api/v1/auth"));
        assertThat(setCookies).anySatisfy(cookie -> assertThat(cookie).contains("XSRF-TOKEN="));

        // Verify raw refresh token is hashed in DB (not stored raw)
        Cookie refreshCookie = loginResult.getResponse().getCookie("ei_refresh_token");
        assertThat(refreshCookie).isNotNull();
        Integer rawCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM refresh_sessions WHERE token_hash = ?",
                Integer.class,
                refreshCookie.getValue()
        );
        assertThat(rawCount).isZero();

        // Unknown email and wrong password produce generic 401 without email enumeration
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "nonexistent@acme.et", "password", STRONG_PASS))))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_CREDENTIALS"));

        // Brute-force protection locks account after maxFailedAttempts (5)
        String lockEmail = "lockme-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.et";
        provisionUserWithMembership(companyAId, "Lock Target", lockEmail, STRONG_PASS, roleSalesCashierId);

        for (int i = 0; i < 4; i++) {
            mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("email", lockEmail, "password", "WrongPass!2026"))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.errors[0].code").value("INVALID_CREDENTIALS"));
        }
        // 5th failed attempt triggers lockout -> 429
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", lockEmail, "password", "WrongPass!2026"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.errors[0].code").value("RATE_LIMIT_EXCEEDED"));

        // Even with the CORRECT password while locked, login is blocked with 429
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", lockEmail, "password", STRONG_PASS))))
                .andExpect(status().isTooManyRequests());

        // Disabled account login is rejected with 403 ACCOUNT_DISABLED
        String disabledEmail = "disabled-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.et";
        UUID disabledUserId = provisionUserWithMembership(companyAId, "Disabled User", disabledEmail, STRONG_PASS, roleSalesCashierId);
        AuthCookiesAndToken superLogin = loginInternal(superAdminEmail, STRONG_PASS, null);
        mockMvc.perform(patch(ApiPaths.PLATFORM_BASE + "/users/" + disabledUserId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("accountStatus", "DISABLED", "reason", "Left company"))))
                .andExpect(status().isOk());

        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", disabledEmail, "password", STRONG_PASS))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void refreshTokenRotationCsrfProtectionReuseDetectionAndSessionRevocationWorkEndToEnd() throws Exception {
        String email = "session-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.et";
        provisionUserWithMembership(companyAId, "Session User", email, STRONG_PASS, roleAdminId);

        AuthCookiesAndToken login1 = loginInternal(email, STRONG_PASS, null);
        AuthCookiesAndToken login2 = loginInternal(email, STRONG_PASS, null);

        // Missing or mismatched CSRF token on /auth/refresh must be rejected with 403 CSRF_TOKEN_INVALID
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/refresh")
                        .cookie(login1.refreshCookie(), login1.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("CSRF_TOKEN_INVALID"));

        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/refresh")
                        .cookie(login1.refreshCookie(), login1.csrfCookie())
                        .header(HttpHeaderConstants.CSRF_HEADER, "tampered-csrf-value"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("CSRF_TOKEN_INVALID"));

        // Valid CSRF + refresh cookie rotates refresh token
        MvcResult refreshedRes = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/refresh")
                        .cookie(login1.refreshCookie(), login1.csrfCookie())
                        .header(HttpHeaderConstants.CSRF_HEADER, login1.csrfCookie().getValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andReturn();

        Cookie rotatedRefreshCookie = refreshedRes.getResponse().getCookie("ei_refresh_token");
        Cookie rotatedCsrfCookie = refreshedRes.getResponse().getCookie("XSRF-TOKEN");
        assertThat(rotatedRefreshCookie).isNotNull();
        assertThat(rotatedRefreshCookie.getValue()).isNotEqualTo(login1.refreshCookie().getValue());
        String rotatedAccessToken = readJson(refreshedRes).get("data").get("accessToken").asString();

        // Token reuse detection: replaying the ALREADY-ROTATED original cookie revokes the ENTIRE family!
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/refresh")
                        .cookie(login1.refreshCookie(), rotatedCsrfCookie)
                        .header(HttpHeaderConstants.CSRF_HEADER, rotatedCsrfCookie.getValue()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("REFRESH_TOKEN_REUSED"));

        // Even the legitimate child session in the compromised family can NO LONGER refresh or call APIs
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/refresh")
                        .cookie(rotatedRefreshCookie, rotatedCsrfCookie)
                        .header(HttpHeaderConstants.CSRF_HEADER, rotatedCsrfCookie.getValue()))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get(ApiPaths.ME_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + rotatedAccessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("SESSION_REVOKED"));

        // Independent session login2 remains valid; test session listing, individual revocation, and logout
        AuthCookiesAndToken login3 = loginInternal(email, STRONG_PASS, null);
        MvcResult sessionsRes = mockMvc.perform(get(ApiPaths.ME_BASE + "/sessions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login2.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andReturn();

        JsonNode sessionsJson = readJson(sessionsRes).get("data");
        String otherSessionId = null;
        for (JsonNode node : sessionsJson) {
            if (!node.get("current").asBoolean()) {
                otherSessionId = node.get("sessionId").asString();
            }
        }
        assertThat(otherSessionId).isNotNull();

        // Revoke login3 via login2's session management API
        mockMvc.perform(delete(ApiPaths.ME_BASE + "/sessions/" + otherSessionId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login2.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.ME_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login3.accessToken()))
                .andExpect(status().isUnauthorized());

        // Logout with CSRF revokes login2 and blocks subsequent access token reuse
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/logout")
                        .cookie(login2.refreshCookie(), login2.csrfCookie())
                        .header(HttpHeaderConstants.CSRF_HEADER, login2.csrfCookie().getValue()))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.ME_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + login2.accessToken()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredAndTamperedAccessTokensAreRejected() throws Exception {
        String email = "jwt-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.et";
        UUID userId = provisionUserWithMembership(companyAId, "JWT User", email, STRONG_PASS, roleAdminId);
        AuthCookiesAndToken login = loginInternal(email, STRONG_PASS, null);

        // Extract session_id from valid login DB session
        UUID sessionId = jdbcTemplate.queryForObject(
                "SELECT id FROM refresh_sessions WHERE principal_id = ? AND status = 'ACTIVE' LIMIT 1",
                UUID.class,
                userId
        );

        String expiredJwt = Jwts.builder()
                .json(new AbstractSerializer<Map<String, ?>>() {
                    @Override
                    protected void doSerialize(Map<String, ?> map, OutputStream out) throws Exception {
                        out.write(objectMapper.writeValueAsBytes(map));
                    }
                })
                .id(UUID.randomUUID().toString())
                .issuer(securityProperties.jwt().issuer())
                .subject(userId.toString())
                .issuedAt(Date.from(Instant.now().minusSeconds(3600)))
                .expiration(Date.from(Instant.now().minusSeconds(120)))
                .claim("token_type", "ACCESS")
                .claim("actor_type", "INTERNAL_USER")
                .claim("email", email)
                .claim("full_name", "JWT User")
                .claim("session_id", sessionId.toString())
                .claim("company_id", companyAId.toString())
                .signWith(Keys.hmacShaKeyFor(securityProperties.jwt().secret().getBytes(StandardCharsets.UTF_8)), Jwts.SIG.HS256)
                .compact();

        mockMvc.perform(get(ApiPaths.ME_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredJwt))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("TOKEN_EXPIRED"));

        String tampered = login.accessToken().substring(0, login.accessToken().length() - 5) + "ZZZZZ";
        mockMvc.perform(get(ApiPaths.ME_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_TOKEN"));
    }

    @Test
    void passwordRecoveryResetChangeAndAccountActivationWorkEndToEnd() throws Exception {
        String adminEmail = "adm-act-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.et";
        provisionUserWithMembership(companyAId, "Admin Act", adminEmail, STRONG_PASS, roleAdminId);
        AuthCookiesAndToken adminLogin = loginInternal(adminEmail, STRONG_PASS, null);

        String newEmpEmail = "pending-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.et";
        mockMvc.perform(post(ApiPaths.USERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fullName", "Pending Employee",
                                "email", newEmpEmail,
                                "sendActivationToken", true,
                                "roleIds", List.of(roleSalesCashierId)
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.accountStatus").value("PENDING_ACTIVATION"));

        String activationToken = notificationCollector.getActivationToken("INTERNAL_USER", newEmpEmail);
        assertThat(activationToken).isNotBlank();

        // Activate account with initial strong password
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "token", activationToken,
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accountStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.data.emailVerified").value(true));

        AuthCookiesAndToken empLogin = loginInternal(newEmpEmail, STRONG_PASS, null);

        // Forgot password returns 200 identically for unknown & known emails
        String recoveryIp = "198.51.101." + (10 + Math.abs(UUID.randomUUID().hashCode()) % 200);
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/forgot-password")
                        .with(req -> {
                            req.setRemoteAddr(recoveryIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", "missing-person@acme.et"))))
                .andExpect(status().isOk());

        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/forgot-password")
                        .with(req -> {
                            req.setRemoteAddr(recoveryIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", newEmpEmail))))
                .andExpect(status().isOk());

        String resetToken = notificationCollector.getResetToken("INTERNAL_USER", newEmpEmail);
        assertThat(resetToken).isNotBlank();

        String newPass = "ResetPass#2027";
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", resetToken, "newPassword", newPass))))
                .andExpect(status().isOk());

        // Prior active session is revoked after password reset
        mockMvc.perform(get(ApiPaths.ME_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + empLogin.accessToken()))
                .andExpect(status().isUnauthorized());

        // Reset token cannot be reused
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", resetToken, "newPassword", "AnotherPass#2027"))))
                .andExpect(status().isBadRequest());

        // Old password fails, new password succeeds
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", newEmpEmail, "password", STRONG_PASS))))
                .andExpect(status().isUnauthorized());

        AuthCookiesAndToken afterReset = loginInternal(newEmpEmail, newPass, null);

        // Authenticated password change revokes sessions too
        String thirdPass = "ChangedPass#2028";
        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/change-password")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + afterReset.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("currentPassword", newPass, "newPassword", thirdPass))))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.ME_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + afterReset.accessToken()))
                .andExpect(status().isUnauthorized());
        loginInternal(newEmpEmail, thirdPass, null);
    }

    @Test
    void employeeInvitationAndLocationBasedAuthorizationEnforceWarehouseScope() throws Exception {
        String adminEmail = "org-admin-" + UUID.randomUUID().toString().substring(0, 8) + "@acme.et";
        provisionUserWithMembership(companyAId, "Org Admin", adminEmail, STRONG_PASS, roleAdminId);
        AuthCookiesAndToken adminLogin = loginInternal(adminEmail, STRONG_PASS, null);

        // Create Branch 1 (W1, W2) and Branch 2 (W3) in Company A
        UUID branch1 = createBranch(adminLogin.accessToken(), "BR1-" + shortRand(), "Addis Main Branch");
        UUID branch2 = createBranch(adminLogin.accessToken(), "BR2-" + shortRand(), "Adama Branch");
        UUID w1 = createWarehouse(adminLogin.accessToken(), branch1, "WH1-" + shortRand(), "Bole Warehouse");
        UUID w2 = createWarehouse(adminLogin.accessToken(), branch1, "WH2-" + shortRand(), "Kaliti Warehouse");
        UUID w3 = createWarehouse(adminLogin.accessToken(), branch2, "WH3-" + shortRand(), "Adama Warehouse");

        // 1. Manager with ZERO location assignments must NOT automatically access any warehouse
        String unassignedMgrEmail = "unassigned-mgr-" + shortRand() + "@acme.et";
        provisionUserWithMembership(companyAId, "Unassigned Manager", unassignedMgrEmail, STRONG_PASS, roleBranchManagerId);
        AuthCookiesAndToken unassignedMgrLogin = loginInternal(unassignedMgrEmail, STRONG_PASS, null);

        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unassignedMgrLogin.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(0)));

        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE + "/" + w1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unassignedMgrLogin.accessToken()))
                .andExpect(status().isForbidden());

        // 2. Invite an employee as WAREHOUSE_STAFF scoped strictly to Warehouse W1
        String staffEmail = "wh-staff-" + shortRand() + "@acme.et";
        MvcResult invRes = mockMvc.perform(post(ApiPaths.EMPLOYEES_BASE + "/invitations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "email", staffEmail,
                                "fullName", "Warehouse Operator",
                                "roleIds", List.of(roleWarehouseStaffId),
                                "locationAssignments", List.of(Map.of(
                                        "assignmentType", "WAREHOUSE",
                                        "warehouseId", w1
                                ))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andReturn();

        String invitationToken = notificationCollector.getInvitationToken(companyAId, staffEmail);
        assertThat(invitationToken).isNotBlank();

        // Employee accepts invitation & sets password
        mockMvc.perform(post(ApiPaths.EMPLOYEES_BASE + "/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "token", invitationToken,
                                "password", STRONG_PASS
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.companyId").value(companyAId.toString()))
                .andExpect(jsonPath("$.data.roles", hasItem("WAREHOUSE_STAFF")));

        // Token cannot be reused
        mockMvc.perform(post(ApiPaths.EMPLOYEES_BASE + "/invitations/accept")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("token", invitationToken, "password", STRONG_PASS))))
                .andExpect(status().isBadRequest());

        AuthCookiesAndToken staffLogin = loginInternal(staffEmail, STRONG_PASS, null);

        // Staff sees ONLY W1 in listing, gets 200 on W1, and gets 403 on W2 and W3!
        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffLogin.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(1)))
                .andExpect(jsonPath("$.data[0].id").value(w1.toString()));

        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE + "/" + w1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffLogin.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(w1.toString()));

        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE + "/" + w2)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffLogin.accessToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE + "/" + w3)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffLogin.accessToken()))
                .andExpect(status().isForbidden());

        // 3. Assign Branch B1 to unassignedMgrEmail -> grants access to W1 and W2, still denies W3!
        UUID mgrMembershipId = findMembershipIdInDb(companyAId, unassignedMgrEmail);
        mockMvc.perform(post(ApiPaths.LOCATIONS_BASE + "/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "membershipId", mgrMembershipId,
                                "assignmentType", "BRANCH",
                                "branchId", branch1
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE + "/" + w1)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unassignedMgrLogin.accessToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE + "/" + w2)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unassignedMgrLogin.accessToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get(ApiPaths.WAREHOUSES_BASE + "/" + w3)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + unassignedMgrLogin.accessToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void multiCompanySwitchingCrossTenantPreventionAndMembershipDeactivation() throws Exception {
        String multiEmail = "multi-" + shortRand() + "@group.et";
        UUID userId = provisionUserWithMembership(companyAId, "Multi Company User", multiEmail, STRONG_PASS, roleAdminId);
        // Add second membership in Company B with ONLY WAREHOUSE_STAFF (not admin!)
        UUID membershipBId = provisionAdditionalMembership(companyBId, userId, roleWarehouseStaffId);

        // Login returns requiresCompanySelection=true and activeCompany=null when multiple memberships exist
        MvcResult loginRes = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", multiEmail, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.requiresCompanySelection").value(true))
                .andExpect(jsonPath("$.data.memberships", hasSize(2)))
                .andReturn();

        String baseToken = readJson(loginRes).get("data").get("accessToken").asString();

        // Without company context selected, company-scoped endpoints are denied
        mockMvc.perform(get(ApiPaths.USERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + baseToken))
                .andExpect(status().isForbidden());

        // Switch into Company A -> succeeds with Company A COMPANY_ADMINISTRATOR permissions
        MvcResult switchA = mockMvc.perform(post(ApiPaths.ME_BASE + "/active-company")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + baseToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("companyId", companyAId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeCompany.companyId").value(companyAId.toString()))
                .andExpect(jsonPath("$.data.activeCompany.roles", hasItem("COMPANY_ADMINISTRATOR")))
                .andReturn();

        String tokenA = readJson(switchA).get("data").get("accessToken").asString();
        mockMvc.perform(get(ApiPaths.USERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk());

        // Switch into Company B -> Company A admin permissions MUST NOT bleed into Company B!
        MvcResult switchB = mockMvc.perform(post(ApiPaths.MEMBERSHIPS_BASE + "/switch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("companyId", companyBId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.activeCompany.companyId").value(companyBId.toString()))
                .andExpect(jsonPath("$.data.activeCompany.roles", hasItem("WAREHOUSE_STAFF")))
                .andReturn();

        String tokenB = readJson(switchB).get("data").get("accessToken").asString();
        mockMvc.perform(get(ApiPaths.USERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden());

        // Spoofing X-Company-Id for an unauthorized company C returns 403 COMPANY_ACCESS_DENIED
        UUID unauthorizedCompanyC = UUID.randomUUID();
        mockMvc.perform(get(ApiPaths.ME_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .header(HttpHeaderConstants.COMPANY_ID_HEADER, unauthorizedCompanyC.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("COMPANY_ACCESS_DENIED"));

        mockMvc.perform(post(ApiPaths.ME_BASE + "/active-company")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("companyId", unauthorizedCompanyC))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("COMPANY_ACCESS_DENIED"));

        // Deactivating membership in Company B immediately invalidates Company B access even with tokenB!
        String adminBEmail = "admin-b-" + shortRand() + "@blue.et";
        provisionUserWithMembership(companyBId, "Blue Admin", adminBEmail, STRONG_PASS, roleOwnerId);
        AuthCookiesAndToken adminBLogin = loginInternal(adminBEmail, STRONG_PASS, null);

        mockMvc.perform(post(ApiPaths.MEMBERSHIPS_BASE + "/" + membershipBId + "/deactivate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminBLogin.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INACTIVE"));

        mockMvc.perform(get(ApiPaths.ME_BASE + "/context")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenB))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("COMPANY_ACCESS_DENIED"));

        // Membership in Company A still works!
        mockMvc.perform(get(ApiPaths.USERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + tokenA))
                .andExpect(status().isOk());
    }

    @Test
    void rbacAndAntiPrivilegeEscalationBlockUnauthorizedRolesAndPermissions() throws Exception {
        String adminEmail = "rbac-admin-" + shortRand() + "@acme.et";
        provisionUserWithMembership(companyAId, "RBAC Admin", adminEmail, STRONG_PASS, roleAdminId);
        AuthCookiesAndToken adminLogin = loginInternal(adminEmail, STRONG_PASS, null);

        String cashierEmail = "cashier-" + shortRand() + "@acme.et";
        UUID cashierUserId = provisionUserWithMembership(companyAId, "Cashier", cashierEmail, STRONG_PASS, roleSalesCashierId);
        AuthCookiesAndToken cashierLogin = loginInternal(cashierEmail, STRONG_PASS, null);

        // Cashier lacks USER_INVITE, BRANCH_MANAGE, AUDIT_VIEW, and PLATFORM_*
        mockMvc.perform(post(ApiPaths.BRANCHES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("branchCode", "BR-NO", "branchName", "No"))))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ApiPaths.AUDIT_EVENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierLogin.accessToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ApiPaths.PLATFORM_BASE + "/companies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminLogin.accessToken()))
                .andExpect(status().isForbidden());

        // Privilege escalation: Company Admin cannot create a role with PLATFORM_* permission
        mockMvc.perform(post(ApiPaths.ROLES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "roleCode", "ROGUE_PLATFORM",
                                "roleName", "Rogue",
                                "permissionCodes", List.of("PLATFORM_COMPANY_CREATE")
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("PRIVILEGE_ESCALATION_DENIED"));

        // Privilege escalation: Company Admin cannot assign SUPER_ADMINISTRATOR, CUSTOMER, or COMPANY_OWNER
        UUID cashierMembershipId = findMembershipIdByUserIdInDb(companyAId, cashierUserId);
        for (UUID forbiddenRoleId : List.of(roleSuperAdminId, roleCustomerId, roleOwnerId)) {
            mockMvc.perform(put(ApiPaths.MEMBERSHIPS_BASE + "/" + cashierMembershipId + "/roles")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminLogin.accessToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("roleIds", List.of(forbiddenRoleId)))))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errors[0].code").value("PRIVILEGE_ESCALATION_DENIED"));
        }

        // Non-owner Company Admin cannot modify own membership roles
        UUID adminMembershipId = findMembershipIdInDb(companyAId, adminEmail);
        mockMvc.perform(put(ApiPaths.MEMBERSHIPS_BASE + "/" + adminMembershipId + "/roles")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("roleIds", List.of(roleDeliveryId)))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("PRIVILEGE_ESCALATION_DENIED"));
    }

    @Test
    void companyAdministratorOnlySeesAndManagesUsersBelowTheirRoleInHierarchy() throws Exception {
        String suffix = shortRand();
        MvcResult compRes = mockMvc.perform(post(ApiPaths.PLATFORM_BASE + "/companies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + loginInternal(superAdminEmail, STRONG_PASS, null).accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "companyCode", "VIS-" + suffix,
                                "companyName", "Visibility Test Co"
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID visCompanyId = UUID.fromString(readJson(compRes).get("data").get("id").asString());

        String ownerEmail = "vis-owner-" + suffix + "@acme.et";
        String admin1Email = "vis-admin1-" + suffix + "@acme.et";
        String admin2Email = "vis-admin2-" + suffix + "@acme.et";
        String mgrEmail = "vis-mgr-" + suffix + "@acme.et";
        String staffEmail = "vis-staff-" + suffix + "@acme.et";
        String cashierEmail = "vis-cashier-" + suffix + "@acme.et";
        String deliveryEmail = "vis-delivery-" + suffix + "@acme.et";

        UUID ownerUserId = provisionUserWithMembership(visCompanyId, "Owner User", ownerEmail, STRONG_PASS, roleOwnerId);
        provisionUserWithMembership(visCompanyId, "Admin One", admin1Email, STRONG_PASS, roleAdminId);
        UUID admin2UserId = provisionUserWithMembership(visCompanyId, "Admin Two", admin2Email, STRONG_PASS, roleAdminId);
        provisionUserWithMembership(visCompanyId, "Branch Manager", mgrEmail, STRONG_PASS, roleBranchManagerId);
        UUID staffUserId = provisionUserWithMembership(visCompanyId, "Warehouse Staff", staffEmail, STRONG_PASS, roleWarehouseStaffId);
        provisionUserWithMembership(visCompanyId, "Sales Cashier", cashierEmail, STRONG_PASS, roleSalesCashierId);
        provisionUserWithMembership(visCompanyId, "Delivery Person", deliveryEmail, STRONG_PASS, roleDeliveryId);

        AuthCookiesAndToken ownerLogin = loginInternal(ownerEmail, STRONG_PASS, null);
        AuthCookiesAndToken admin1Login = loginInternal(admin1Email, STRONG_PASS, null);

        // Create a custom role and assign a user to verify custom roles below COMPANY_ADMINISTRATOR remain visible
        MvcResult customRoleRes = mockMvc.perform(post(ApiPaths.ROLES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "roleCode", "INVENTORY_AUDITOR",
                                "roleName", "Inventory Auditor",
                                "permissionCodes", List.of("INVENTORY_VIEW")
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID customRoleId = UUID.fromString(readJson(customRoleRes).get("data").get("id").asString());
        String customEmail = "vis-custom-" + suffix + "@acme.et";
        provisionUserWithMembership(visCompanyId, "Custom Role User", customEmail, STRONG_PASS, customRoleId);

        // Company Owner sees ALL 8 users (including owner, admins, managers, staff, custom)
        mockMvc.perform(get(ApiPaths.USERS_BASE + "?size=20")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerLogin.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(8))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(ownerEmail)))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(admin1Email)))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(admin2Email)))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(mgrEmail)))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(customEmail)));

        // Company Administrator sees ONLY the 5 users strictly below COMPANY_ADMINISTRATOR (no Owner, no Admins)
        mockMvc.perform(get(ApiPaths.USERS_BASE + "?size=20")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(5))
                .andExpect(jsonPath("$.data.items", hasSize(5)))
                .andExpect(jsonPath("$.data.items[*].email", not(hasItem(ownerEmail))))
                .andExpect(jsonPath("$.data.items[*].email", not(hasItem(admin1Email))))
                .andExpect(jsonPath("$.data.items[*].email", not(hasItem(admin2Email))))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(mgrEmail)))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(staffEmail)))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(cashierEmail)))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(deliveryEmail)))
                .andExpect(jsonPath("$.data.items[*].email", hasItem(customEmail)));

        // Membership listing endpoint also enforces the same hierarchy filter
        UUID ownerMembershipId = findMembershipIdByUserIdInDb(visCompanyId, ownerUserId);
        UUID admin2MembershipId = findMembershipIdByUserIdInDb(visCompanyId, admin2UserId);
        mockMvc.perform(get(ApiPaths.MEMBERSHIPS_BASE + "/company?size=20")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(5))
                .andExpect(jsonPath("$.data.items[*].userId", not(hasItem(ownerUserId.toString()))))
                .andExpect(jsonPath("$.data.items[*].userId", not(hasItem(admin2UserId.toString()))));

        // Direct user inspection, updates, role updates, and deactivation against Owner/peer Admin are forbidden
        mockMvc.perform(get(ApiPaths.USERS_BASE + "/" + ownerUserId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.USERS_BASE + "/" + admin2UserId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken()))
                .andExpect(status().isForbidden());
        mockMvc.perform(patch(ApiPaths.USERS_BASE + "/" + ownerUserId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", "Tampered Owner"))))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ApiPaths.MEMBERSHIPS_BASE + "/" + ownerMembershipId + "/deactivate")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken()))
                .andExpect(status().isForbidden());
        mockMvc.perform(put(ApiPaths.MEMBERSHIPS_BASE + "/" + admin2MembershipId + "/roles")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("roleIds", List.of(roleDeliveryId)))))
                .andExpect(status().isForbidden());

        // Direct user inspection of subordinate user succeeds
        mockMvc.perform(get(ApiPaths.USERS_BASE + "/" + staffUserId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + admin1Login.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(staffEmail));
    }

    @Test
    void customerPortalIsStrictlyIsolatedFromInternalApisAndOtherCustomers() throws Exception {
        String staffEmail = "cust-mgr-" + shortRand() + "@acme.et";
        provisionUserWithMembership(companyAId, "Sales Mgr", staffEmail, STRONG_PASS, roleAdminId);
        AuthCookiesAndToken staffLogin = loginInternal(staffEmail, STRONG_PASS, null);

        // Register two independent customer portal accounts
        String custAEmail = "portal-a-" + shortRand() + "@gmail.com";
        String custBEmail = "portal-b-" + shortRand() + "@gmail.com";

        MvcResult regA = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", "Customer A", "email", custAEmail, "password", STRONG_PASS))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID portalAccAId = UUID.fromString(readJson(regA).get("data").get("id").asString());

        MvcResult regB = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", "Customer B", "email", custBEmail, "password", STRONG_PASS))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID portalAccBId = UUID.fromString(readJson(regB).get("data").get("id").asString());

        // Create two company Customer records in Company A and link them respectively
        UUID customerAId = createCustomerAndLink(staffLogin.accessToken(), "Customer Record A", portalAccAId);
        UUID customerBId = createCustomerAndLink(staffLogin.accessToken(), "Customer Record B", portalAccBId);

        AuthCookiesAndToken portalLoginA = loginPortal(custAEmail, STRONG_PASS);

        // Portal user can refresh using portal cookie + CSRF, and CANNOT use portal cookie on internal /auth/refresh
        mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/refresh")
                        .cookie(portalLoginA.refreshCookie(), portalLoginA.csrfCookie()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("CSRF_TOKEN_INVALID"));

        MvcResult portalRefresh = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/refresh")
                        .cookie(portalLoginA.refreshCookie(), portalLoginA.csrfCookie())
                        .header(HttpHeaderConstants.CSRF_HEADER, portalLoginA.csrfCookie().getValue()))
                .andExpect(status().isOk())
                .andReturn();
        String portalTokenA = readJson(portalRefresh).get("data").get("accessToken").asString();

        mockMvc.perform(post(ApiPaths.AUTH_BASE + "/refresh")
                        .cookie(portalLoginA.refreshCookie(), portalLoginA.csrfCookie())
                        .header(HttpHeaderConstants.CSRF_HEADER, portalLoginA.csrfCookie().getValue()))
                .andExpect(status().isUnauthorized());

        // Customer A accesses own profile, linked companies, and Customer A record
        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.linkedCompanies", hasSize(1)));

        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/customers/" + customerAId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.customerName").value("Customer Record A"));

        // IDOR check: Customer A CANNOT access Customer B's record
        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/customers/" + customerBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("CUSTOMER_ACCESS_DENIED"));

        // Boundary isolation: Customer A CANNOT access ANY internal or platform route even with X-Company-Id!
        for (String forbiddenPath : List.of(
                ApiPaths.ME_BASE,
                ApiPaths.USERS_BASE,
                ApiPaths.ROLES_BASE,
                ApiPaths.BRANCHES_BASE,
                ApiPaths.WAREHOUSES_BASE,
                ApiPaths.AUDIT_EVENTS_BASE,
                ApiPaths.PLATFORM_BASE + "/companies"
        )) {
            mockMvc.perform(get(forbiddenPath)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA)
                            .header(HttpHeaderConstants.COMPANY_ID_HEADER, companyAId.toString()))
                    .andExpect(status().isForbidden());
        }

        // Reverse boundary isolation: internal staff CANNOT access customer portal endpoints
        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/me")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffLogin.accessToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void superAdministratorRequiresJustifiedAuditedGrantForCompanyDataAndCannotBypassCompanyMembership() throws Exception {
        AuthCookiesAndToken superLogin = loginInternal(superAdminEmail, STRONG_PASS, null);

        // Super Admin does NOT automatically gain ordinary company membership by sending X-Company-Id
        mockMvc.perform(get(ApiPaths.ROLES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken())
                        .header(HttpHeaderConstants.COMPANY_ID_HEADER, companyAId.toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("COMPANY_ACCESS_DENIED"));

        // Super Admin cannot inspect company overview without an active justified support grant
        mockMvc.perform(get(ApiPaths.PLATFORM_BASE + "/companies/" + companyBId + "/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("SUPPORT_ACCESS_JUSTIFICATION_REQUIRED"));

        // Requesting support grant requires password re-verification
        mockMvc.perform(post(ApiPaths.PLATFORM_BASE + "/companies/" + companyBId + "/support-access")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "currentPassword", "WrongPassword!99",
                                "justification", "Ticket INC-402 investigation"
                        ))))
                .andExpect(status().isUnauthorized());

        MvcResult grantRes = mockMvc.perform(post(ApiPaths.PLATFORM_BASE + "/companies/" + companyBId + "/support-access")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "currentPassword", STRONG_PASS,
                                "justification", "Ticket INC-402 warehouse count verification"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andReturn();
        String grantId = readJson(grantRes).get("data").get("grantId").asString();

        // With active grant, overview succeeds and is audited
        mockMvc.perform(get(ApiPaths.PLATFORM_BASE + "/companies/" + companyBId + "/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.company.id").value(companyBId.toString()))
                .andExpect(jsonPath("$.data.supportGrantId").value(grantId));

        // Platform audit log contains the support grant & company data access events and zero raw secrets
        MvcResult auditRes = mockMvc.perform(get(ApiPaths.PLATFORM_BASE + "/audit-events?companyId=" + companyBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].action", hasItem("PLATFORM_SUPPORT_ACCESS_GRANTED")))
                .andExpect(jsonPath("$.data.items[*].action", hasItem("PLATFORM_COMPANY_DATA_ACCESSED")))
                .andReturn();
        assertThat(auditRes.getResponse().getContentAsString())
                .doesNotContain(STRONG_PASS)
                .doesNotContain("ei_refresh_token");

        // Revoke grant -> subsequent access denied
        mockMvc.perform(delete(ApiPaths.PLATFORM_BASE + "/support-access/" + grantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken()))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.PLATFORM_BASE + "/companies/" + companyBId + "/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superLogin.accessToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void auditEventsAreTenantIsolatedAndReadOnlyViaApi() throws Exception {
        String adminAEmail = "aud-a-" + shortRand() + "@acme.et";
        String adminBEmail = "aud-b-" + shortRand() + "@blue.et";
        provisionUserWithMembership(companyAId, "Audit Admin A", adminAEmail, STRONG_PASS, roleOwnerId);
        provisionUserWithMembership(companyBId, "Audit Admin B", adminBEmail, STRONG_PASS, roleOwnerId);

        AuthCookiesAndToken loginA = loginInternal(adminAEmail, STRONG_PASS, null);
        AuthCookiesAndToken loginB = loginInternal(adminBEmail, STRONG_PASS, null);

        // Create a branch in Company B so Company B has a tenant-specific audit event
        createBranch(loginB.accessToken(), "BR-AUD-" + shortRand(), "Company B Audit Branch");

        MvcResult auditBList = mockMvc.perform(get(ApiPaths.AUDIT_EVENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + loginB.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[*].action", hasItem("BRANCH_CREATED")))
                .andReturn();
        String eventBId = readJson(auditBList).get("data").get("items").get(0).get("id").asString();

        // Company A cannot read Company B's audit event (404) or see it in Company A's list
        mockMvc.perform(get(ApiPaths.AUDIT_EVENTS_BASE + "/" + eventBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + loginA.accessToken()))
                .andExpect(status().isNotFound());

        // Audit API rejects modification/deletion attempts
        mockMvc.perform(delete(ApiPaths.AUDIT_EVENTS_BASE + "/" + eventBId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + loginB.accessToken()))
                .andExpect(status().isMethodNotAllowed());
    }

    // --- Helper methods ---

    private UUID roleId(String roleCode) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM roles WHERE role_code = ? AND company_id IS NULL",
                UUID.class,
                roleCode
        );
    }

    private UUID provisionUserWithMembership(
            UUID companyId,
            String fullName,
            String email,
            String password,
            UUID roleId
    ) {
        String hash = new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(10).encode(password);
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, full_name, email, password_hash, account_status, is_email_verified, is_phone_verified, failed_login_attempts) "
                        + "VALUES (?, ?, ?, ?, 'ACTIVE', true, false, 0)",
                userId, fullName, email.toLowerCase(), hash
        );
        provisionMembershipInDb(companyId, userId, roleId);
        return userId;
    }

    private UUID findMembershipIdInDb(UUID companyId, String email) {
        return transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyId.toString());
            return jdbcTemplate.queryForObject(
                    "SELECT m.id FROM memberships m JOIN users u ON u.id = m.user_id WHERE LOWER(u.email) = LOWER(?) AND m.company_id = ?",
                    UUID.class, email, companyId
            );
        });
    }

    private UUID findMembershipIdByUserIdInDb(UUID companyId, UUID userId) {
        return transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyId.toString());
            return jdbcTemplate.queryForObject(
                    "SELECT id FROM memberships WHERE user_id = ? AND company_id = ?",
                    UUID.class, userId, companyId
            );
        });
    }

    private UUID provisionAdditionalMembership(UUID companyId, UUID userId, UUID roleId) {
        return provisionMembershipInDb(companyId, userId, roleId);
    }

    private UUID provisionMembershipInDb(UUID companyId, UUID userId, UUID roleId) {
        UUID membershipId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(
                    "INSERT INTO memberships (id, company_id, user_id, status, joined_at) VALUES (?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP)",
                    membershipId, companyId, userId
            );
            jdbcTemplate.update(
                    "INSERT INTO membership_roles (id, company_id, membership_id, role_id, assigned_at) VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)",
                    UUID.randomUUID(), companyId, membershipId, roleId
            );
        });
        return membershipId;
    }

    private AuthCookiesAndToken loginInternal(String email, String password, UUID companyId) throws Exception {
        Map<String, Object> body = companyId != null
                ? Map.of("email", email, "password", password, "companyId", companyId)
                : Map.of("email", email, "password", password);

        MvcResult res = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk())
                .andReturn();

        return new AuthCookiesAndToken(
                readJson(res).get("data").get("accessToken").asString(),
                res.getResponse().getCookie("ei_refresh_token"),
                res.getResponse().getCookie("XSRF-TOKEN")
        );
    }

    private AuthCookiesAndToken loginPortal(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", password))))
                .andExpect(status().isOk())
                .andReturn();

        return new AuthCookiesAndToken(
                readJson(res).get("data").get("accessToken").asString(),
                res.getResponse().getCookie("ei_portal_refresh_token"),
                res.getResponse().getCookie("XSRF-TOKEN")
        );
    }

    private UUID createBranch(String accessToken, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.BRANCHES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("branchCode", code, "branchName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createWarehouse(String accessToken, UUID branchId, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.WAREHOUSES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("branchId", branchId, "warehouseCode", code, "warehouseName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createCustomerAndLink(String accessToken, String customerName, UUID portalAccountId) throws Exception {
        MvcResult custRes = mockMvc.perform(post(ApiPaths.BASE_V1 + "/customers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerType", "INDIVIDUAL", "customerName", customerName))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID customerId = UUID.fromString(readJson(custRes).get("data").get("id").asString());

        mockMvc.perform(post(ApiPaths.BASE_V1 + "/customers/" + customerId + "/portal-links")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerAccountId", portalAccountId))))
                .andExpect(status().isCreated());
        return customerId;
    }

    private String json(Object value) {
        return objectMapper.writeValueAsString(value);
    }

    private JsonNode readJson(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String shortRand() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private record AuthCookiesAndToken(String accessToken, Cookie refreshCookie, Cookie csrfCookie) {
    }
}
