package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.web.HttpHeaderConstants;
import com.company.inventory.identity.application.PlatformProvisioningPort;
import com.company.inventory.testing.TestAuthNotificationConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 15.6 Live HTTP + PostgreSQL End-to-End Integration Verification Suite.
 *
 * Uses a real embedded Tomcat HTTP server (RANDOM_PORT), real java.net.http.HttpClient sessions with
 * CookieManager (browser-grade cookie jar and CORS Origin http://localhost:5173), and direct local
 * PostgreSQL 18 with FORCE ROW LEVEL SECURITY enabled for inventory_app.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestAuthNotificationConfig.class)
@TestPropertySource(properties = {
        "app.security.cookie.secure=false",
        "app.security.rate-limit.enabled=false"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase156EndToEndWorkflowIT {

    private static final String STRONG_PASS = "Phase156Pass!2026";
    private static final String FRONTEND_ORIGIN = "http://localhost:5173";

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Autowired
    private PlatformProvisioningPort platformProvisioningPort;

    private String superAdminEmail;
    private UUID companyAId;
    private UUID companyBId;
    private UUID branchA1Id;
    private UUID warehouseA1Id;
    private UUID warehouseA2Id;
    private UUID branchB1Id;
    private UUID warehouseB1Id;

    private String ownerAEmail;
    private String staffW1Email;
    private String zeroScopeEmail;
    private String cashierAEmail;
    private String driverAEmail;
    private String ownerBEmail;
    private String portalEmail;
    private String portalOtherEmail;

    private UUID driverAMembershipId;
    private UUID categoryAId;
    private UUID uomAId;
    private UUID categoryBId;
    private UUID uomBId;
    private UUID customerAId;
    private UUID customerAAddressId;
    private UUID customerBId;
    private UUID customerBAddressId;
    private UUID portalAccountId;
    private UUID portalOtherAccountId;

    private UUID roleOwnerId;
    private UUID roleAdminId;
    private UUID roleWarehouseStaffId;
    private UUID roleCashierId;
    private UUID roleDeliveryId;

    @BeforeAll
    void setUpLivePlatformFixture() throws Exception {
        String s = shortRand();
        roleOwnerId = roleId("COMPANY_OWNER");
        roleAdminId = roleId("COMPANY_ADMINISTRATOR");
        roleWarehouseStaffId = roleId("WAREHOUSE_STAFF");
        roleCashierId = roleId("SALES_STAFF_CASHIER");
        roleDeliveryId = roleId("DELIVERY_PERSONNEL");

        superAdminEmail = "p156-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase156 SuperAdmin", superAdminEmail, STRONG_PASS);

        BrowserHttpSession superClient = newSession();
        loginEmployee(superClient, superAdminEmail, STRONG_PASS, null);

        companyAId = createCompany(superClient, "P156A-" + s, "Acme Trading P156 PLC");
        companyBId = createCompany(superClient, "P156B-" + s, "Blue Nile P156 PLC");

        ownerAEmail = "p156-owner-a-" + s + "@acme.et";
        staffW1Email = "p156-wh1-" + s + "@acme.et";
        zeroScopeEmail = "p156-zero-" + s + "@acme.et";
        cashierAEmail = "p156-cashier-" + s + "@acme.et";
        driverAEmail = "p156-driver-" + s + "@acme.et";
        ownerBEmail = "p156-owner-b-" + s + "@blue.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, roleOwnerId);
        UUID staffW1MembershipId = provisionUserWithMembership(companyAId, "WH1 Staff", staffW1Email, roleWarehouseStaffId);
        provisionUserWithMembership(companyAId, "Zero Scope Staff", zeroScopeEmail, roleWarehouseStaffId);
        UUID cashierAMembershipId = provisionUserWithMembership(companyAId, "Cashier A", cashierAEmail, roleCashierId);
        driverAMembershipId = provisionUserWithMembership(companyAId, "Driver A", driverAEmail, roleDeliveryId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, roleOwnerId);

        BrowserHttpSession ownerA = newSession();
        loginEmployee(ownerA, ownerAEmail, STRONG_PASS, companyAId);
        BrowserHttpSession ownerB = newSession();
        loginEmployee(ownerB, ownerBEmail, STRONG_PASS, companyBId);

        branchA1Id = createBranch(ownerA, "BRA1-" + s, "Addis Main Branch");
        warehouseA1Id = createWarehouse(ownerA, branchA1Id, "WHA1-" + s, "Bole Warehouse");
        warehouseA2Id = createWarehouse(ownerA, branchA1Id, "WHA2-" + s, "Kaliti Warehouse");
        assignWarehouse(ownerA, staffW1MembershipId, warehouseA1Id);
        assignWarehouse(ownerA, cashierAMembershipId, warehouseA1Id);

        branchB1Id = createBranch(ownerB, "BRB1-" + s, "Hawassa Branch");
        warehouseB1Id = createWarehouse(ownerB, branchB1Id, "WHB1-" + s, "Hawassa Warehouse");

        categoryAId = createCategory(ownerA, "Electronics-" + s);
        uomAId = createUom(ownerA, "Piece-" + s, "EA-" + s);
        categoryBId = createCategory(ownerB, "Industrial-" + s);
        uomBId = createUom(ownerB, "Box-" + s, "BX-" + s);

        // Portal customers
        portalEmail = "p156-portal-" + s + "@customer.et";
        portalOtherEmail = "p156-other-" + s + "@customer.et";
        portalAccountId = registerPortalAccount(newSession(), "Portal Buyer", portalEmail);
        portalOtherAccountId = registerPortalAccount(newSession(), "Other Buyer", portalOtherEmail);

        customerAId = createCustomer(ownerA, "Abyssinia Retail PLC");
        customerAAddressId = addCustomerDeliveryAddress(ownerA, customerAId, "Addis Ababa", "Bole Road 12");
        linkPortalCustomer(ownerA, customerAId, portalAccountId);

        customerBId = createCustomer(ownerB, "Abyssinia Retail Secondary Account");
        customerBAddressId = addCustomerDeliveryAddress(ownerB, customerBId, "Hawassa", "Lake Side 4");
        linkPortalCustomer(ownerB, customerBId, portalAccountId);
    }

    @Test
    void liveHttpAuthCookiesCsrfSessionRestorationAndPortalPlatformIsolation() throws Exception {
        BrowserHttpSession client = newSession();

        // 1. Bootstrap CSRF cookie before auth mutation
        HttpResponse<String> csrfRes = client.get(ApiPaths.AUTH_BASE + "/csrf", false);
        assertThat(csrfRes.statusCode()).isEqualTo(200);
        Optional<HttpCookie> xsrfBeforeLogin = client.findCookie("XSRF-TOKEN");
        assertThat(xsrfBeforeLogin).isPresent();
        assertThat(xsrfBeforeLogin.get().getValue()).isNotBlank();

        // 2. Employee login over HTTP with frontend CORS Origin verifies HttpOnly refresh cookie + no rawRefreshToken
        HttpResponse<String> loginRes = client.post(ApiPaths.AUTH_BASE + "/login", Map.of(
                "email", ownerAEmail,
                "password", STRONG_PASS,
                "companyId", companyAId
        ), null, false);
        assertThat(loginRes.statusCode()).isEqualTo(200);
        assertThat(loginRes.headers().firstValue("Access-Control-Allow-Origin")).contains(FRONTEND_ORIGIN);
        assertThat(loginRes.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");

        JsonNode loginJson = readJson(loginRes).get("data");
        assertThat(loginJson.get("accessToken").asString()).isNotBlank();
        assertThat(loginJson.has("rawRefreshToken")).isFalse();
        client.setAccessToken(loginJson.get("accessToken").asString());

        List<String> setCookies = loginRes.headers().allValues("Set-Cookie");
        assertThat(setCookies).anySatisfy(c -> assertThat(c)
                .contains("ei_refresh_token=")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .contains("Path=/api/v1/auth"));
        assertThat(client.findCookie("ei_refresh_token")).isPresent();

        // 3. CSRF failure & recovery on cookie-authenticated refresh
        HttpResponse<String> csrfFail = client.post(ApiPaths.AUTH_BASE + "/refresh", Map.of(), null, false);
        assertThat(csrfFail.statusCode()).isEqualTo(403);
        assertThat(readJson(csrfFail).get("errors").get(0).get("code").asString()).isEqualTo("CSRF_TOKEN_INVALID");

        assertThat(client.get(ApiPaths.AUTH_BASE + "/csrf", false).statusCode()).isEqualTo(200);
        HttpResponse<String> refreshOk = client.post(ApiPaths.AUTH_BASE + "/refresh", Map.of(), null, true);
        assertThat(refreshOk.statusCode())
                .withFailMessage("Refresh status=%s body=%s cookies=%s uriCookies=%s",
                        refreshOk.statusCode(), refreshOk.body(), client.cookieSummary(), client.cookiesFor(ApiPaths.AUTH_BASE + "/refresh"))
                .isEqualTo(200);
        String refreshedToken = readJson(refreshOk).get("data").get("accessToken").asString();
        assertThat(refreshedToken).isNotBlank();
        client.setAccessToken(refreshedToken);

        // Restoring context after refresh works
        HttpResponse<String> contextRes = client.get(ApiPaths.ME_BASE + "/context", true);
        assertThat(contextRes.statusCode()).isEqualTo(200);
        assertThat(readJson(contextRes).get("data").get("companyId").asString()).isEqualTo(companyAId.toString());

        // 4. Logout clears refresh session cookie
        HttpResponse<String> logoutRes = client.post(ApiPaths.AUTH_BASE + "/logout", Map.of(), null, true);
        assertThat(logoutRes.statusCode())
                .withFailMessage("Logout status=%s body=%s csrfSetCookies=%s loginSetCookies=%s refreshSetCookies=%s ctxSetCookies=%s logoutSetCookies=%s jarXsrf=%s storeSummary=%s uriCookies=%s",
                        logoutRes.statusCode(), logoutRes.body(),
                        csrfRes.headers().allValues("Set-Cookie"),
                        loginRes.headers().allValues("Set-Cookie"),
                        refreshOk.headers().allValues("Set-Cookie"),
                        contextRes.headers().allValues("Set-Cookie"),
                        logoutRes.headers().allValues("Set-Cookie"),
                        client.jarXsrf(),
                        client.cookieSummary(),
                        client.cookiesFor(ApiPaths.AUTH_BASE + "/logout"))
                .isEqualTo(200);
        assertThat(client.get(ApiPaths.AUTH_BASE + "/csrf", false).statusCode()).isEqualTo(200);
        HttpResponse<String> refreshAfterLogout = client.post(ApiPaths.AUTH_BASE + "/refresh", Map.of(), null, true);
        assertThat(refreshAfterLogout.statusCode()).isEqualTo(401);

        // 5. Logout-all revokes multiple active sessions across independent clients
        BrowserHttpSession sess1 = newSession();
        BrowserHttpSession sess2 = newSession();
        loginEmployee(sess1, ownerAEmail, STRONG_PASS, companyAId);
        loginEmployee(sess2, ownerAEmail, STRONG_PASS, companyAId);
        assertThat(sess1.post(ApiPaths.AUTH_BASE + "/logout-all", Map.of(), null, true).statusCode()).isEqualTo(200);
        assertThat(sess1.get(ApiPaths.AUTH_BASE + "/csrf", false).statusCode()).isEqualTo(200);
        assertThat(sess1.post(ApiPaths.AUTH_BASE + "/refresh", Map.of(), null, true).statusCode()).isEqualTo(401);
        assertThat(sess2.post(ApiPaths.AUTH_BASE + "/refresh", Map.of(), null, true).statusCode()).isEqualTo(401);

        // 6. Super Admin vs Tenant vs Customer Portal boundary isolation
        BrowserHttpSession superClient = newSession();
        loginEmployee(superClient, superAdminEmail, STRONG_PASS, null);
        assertThat(superClient.get(ApiPaths.PLATFORM_BASE + "/companies", true).statusCode()).isEqualTo(200);
        assertThat(superClient.get(ApiPaths.PRODUCTS_BASE, true).statusCode()).isEqualTo(403);

        BrowserHttpSession ownerClient = newSession();
        loginEmployee(ownerClient, ownerAEmail, STRONG_PASS, companyAId);
        assertThat(ownerClient.get(ApiPaths.PLATFORM_BASE + "/companies", true).statusCode()).isEqualTo(403);
        assertThat(ownerClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders", true).statusCode()).isEqualTo(403);

        BrowserHttpSession portalClient = newSession();
        HttpResponse<String> portalLoginRes = portalClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login", Map.of(
                "email", portalEmail,
                "password", STRONG_PASS
        ), null, false);
        assertThat(portalLoginRes.statusCode()).isEqualTo(200);
        List<String> portalCookies = portalLoginRes.headers().allValues("Set-Cookie");
        assertThat(portalCookies).anySatisfy(c -> assertThat(c)
                .contains("ei_portal_refresh_token=")
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .contains("Path=/api/v1/customer-portal/auth"));
        portalClient.setAccessToken(readJson(portalLoginRes).get("data").get("accessToken").asString());
        assertThat(portalClient.get(ApiPaths.ORDERS_BASE, true).statusCode()).isEqualTo(403);
        assertThat(portalClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/refresh", Map.of(), null, true).statusCode()).isEqualTo(200);
    }

    @Test
    void liveHttpMultiCompanySwitchingLocationScopingZeroLocationsCostingSecurityAndRls() throws Exception {
        String s = shortRand();
        String multiEmail = "p156-multi-" + s + "@group.et";
        provisionUserWithMembership(companyAId, "Multi User", multiEmail, roleAdminId);
        // Secondary company membership with restricted WAREHOUSE_STAFF role
        UUID multiUserId = jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE lower(email) = lower(?)", UUID.class, multiEmail);
        UUID memB = provisionAdditionalMembership(companyBId, multiUserId, roleWarehouseStaffId);

        BrowserHttpSession multiClient = newSession();
        HttpResponse<String> loginRes = multiClient.post(ApiPaths.AUTH_BASE + "/login", Map.of(
                "email", multiEmail,
                "password", STRONG_PASS
        ), null, false);
        assertThat(loginRes.statusCode()).isEqualTo(200);
        JsonNode loginData = readJson(loginRes).get("data");
        assertThat(loginData.get("requiresCompanySelection").asBoolean()).isTrue();
        assertThat(loginData.get("memberships").size()).isEqualTo(2);
        multiClient.setAccessToken(loginData.get("accessToken").asString());

        // Switch into Company A
        HttpResponse<String> switchA = multiClient.post(ApiPaths.ME_BASE + "/active-company",
                Map.of("companyId", companyAId), null, true);
        assertThat(switchA.statusCode()).isEqualTo(200);
        multiClient.setAccessToken(readJson(switchA).get("data").get("accessToken").asString());
        assertThat(multiClient.get(ApiPaths.USERS_BASE, true).statusCode()).isEqualTo(200);

        // Switch into Company B: Company A admin role must not leak into Company B
        HttpResponse<String> switchB = multiClient.post(ApiPaths.ME_BASE + "/active-company",
                Map.of("companyId", companyBId), null, true);
        assertThat(switchB.statusCode()).isEqualTo(200);
        multiClient.setAccessToken(readJson(switchB).get("data").get("accessToken").asString());
        assertThat(multiClient.get(ApiPaths.USERS_BASE, true).statusCode()).isEqualTo(403);

        // Revoke Company B membership -> further refresh/switch rejected cleanly
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update("UPDATE memberships SET status = 'INACTIVE' WHERE id = ?", memB);
        });
        assertThat(multiClient.post(ApiPaths.ME_BASE + "/active-company",
                Map.of("companyId", companyBId), null, true).statusCode()).isEqualTo(403);

        // Seed inventory in Company A WH1 to verify WAREHOUSE_STAFF scoping & INVENTORY_COST_VIEW redaction
        BrowserHttpSession ownerA = newSession();
        loginEmployee(ownerA, ownerAEmail, STRONG_PASS, companyAId);
        UUID varId = createProductAndVariant(ownerA, categoryAId, uomAId, "SEC-" + s, new BigDecimal("500.00"), false, false);
        assertThat(ownerA.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", varId,
                "quantity", new BigDecimal("5"),
                "unitCost", new BigDecimal("180.00"),
                "referenceCode", "STK-SEC-" + s
        ), idem(), true).statusCode()).isEqualTo(201);

        // WH1 staff allowed on WH1, blocked on WH2, and blocked/redacted from all cost data
        BrowserHttpSession wh1Client = newSession();
        loginEmployee(wh1Client, staffW1Email, STRONG_PASS, companyAId);
        assertThat(wh1Client.get(ApiPaths.INVENTORY_BASE + "/balances?warehouseId=" + warehouseA1Id, true).statusCode()).isEqualTo(200);
        assertThat(wh1Client.get(ApiPaths.INVENTORY_BASE + "/balances?warehouseId=" + warehouseA2Id, true).statusCode()).isEqualTo(403);
        assertThat(wh1Client.get(ApiPaths.COSTING_BASE + "/layers?warehouseId=" + warehouseA1Id, true).statusCode()).isEqualTo(403);
        assertThat(wh1Client.get(ApiPaths.COSTING_BASE + "/transactions?warehouseId=" + warehouseA1Id, true).statusCode()).isEqualTo(403);

        HttpResponse<String> whMovements = wh1Client.get(
                ApiPaths.INVENTORY_BASE + "/movements?warehouseId=" + warehouseA1Id + "&productVariantId=" + varId, true);
        assertThat(whMovements.statusCode()).isEqualTo(200);
        JsonNode mov = readJson(whMovements).get("data").get("items").get(0);
        assertThat(!mov.has("unitCost") || mov.get("unitCost").isNull()).isTrue();
        assertThat(!mov.has("totalCost") || mov.get("totalCost").isNull()).isTrue();

        // Zero-assigned-location user gets zero authorized warehouses & 403 on WH1
        BrowserHttpSession zeroClient = newSession();
        loginEmployee(zeroClient, zeroScopeEmail, STRONG_PASS, companyAId);
        HttpResponse<String> zeroHier = zeroClient.get(ApiPaths.ORGANIZATION_BASE + "/hierarchy", true);
        assertThat(zeroHier.statusCode()).isEqualTo(200);
        assertThat(readJson(zeroHier).get("data").size()).isEqualTo(0);
        assertThat(zeroClient.get(ApiPaths.INVENTORY_BASE + "/balances?warehouseId=" + warehouseA1Id, true).statusCode()).isEqualTo(403);

        // PostgreSQL direct FORCE RLS check
        Integer visibleInA = transactionTemplate.execute(st -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM products WHERE company_id = ?", Integer.class, companyAId);
        });
        Integer visibleFromB = transactionTemplate.execute(st -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyBId.toString());
            return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM products WHERE company_id = ?", Integer.class, companyAId);
        });
        Integer visibleWithoutTenant = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM products WHERE company_id = ?", Integer.class, companyAId);
        assertThat(visibleInA).isGreaterThan(0);
        assertThat(visibleFromB).isZero();
        assertThat(visibleWithoutTenant).isZero();
    }

    @Test
    void liveHttpCompleteWorkflowsAThroughEUsingFixedFrontendDtos() throws Exception {
        String s = shortRand();
        BrowserHttpSession ownerA = newSession();
        BrowserHttpSession wh1Client = newSession();
        BrowserHttpSession cashierA = newSession();
        BrowserHttpSession driverA = newSession();
        loginEmployee(ownerA, ownerAEmail, STRONG_PASS, companyAId);
        loginEmployee(wh1Client, staffW1Email, STRONG_PASS, companyAId);
        loginEmployee(cashierA, cashierAEmail, STRONG_PASS, companyAId);
        loginEmployee(driverA, driverAEmail, STRONG_PASS, companyAId);

        // -------- Workflow A + B: Product, Variant (batch+expiry), Direct Stock-In (Owner initial cost + WH1 Staff fallback cost), Adjust, Transfer --------
        UUID variantId = createProductAndVariant(ownerA, categoryAId, uomAId, "E2E-" + s, new BigDecimal("500.00"), true, true);
        LocalDate expiry = LocalDate.now(ZoneOffset.UTC).plusDays(120);

        // WH1 staff cannot submit unitCost or perform initial stock-in without prior cost layer
        HttpResponse<String> staffWithCost = wh1Client.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", variantId,
                "quantity", new BigDecimal("5"),
                "unitCost", new BigDecimal("200.00"),
                "batchNumber", "LOT-E2E-" + s,
                "expiryDate", expiry.toString()
        ), idem(), true);
        assertThat(staffWithCost.statusCode()).isEqualTo(403);

        HttpResponse<String> staffNoPriorLayer = wh1Client.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", variantId,
                "quantity", new BigDecimal("5"),
                "batchNumber", "LOT-E2E-" + s,
                "expiryDate", expiry.toString()
        ), idem(), true);
        assertThat(staffNoPriorLayer.statusCode()).isEqualTo(422);

        // Owner establishes initial FIFO cost layer via Direct Stock-In (10 units @ 200 ETB)
        HttpResponse<String> ownerStockIn = ownerA.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", variantId,
                "quantity", new BigDecimal("10"),
                "unitCost", new BigDecimal("200.00"),
                "currency", "ETB",
                "batchNumber", "LOT-E2E-" + s,
                "expiryDate", expiry.toString(),
                "referenceCode", "STK-INIT-" + s,
                "reason", "Initial stock-in"
        ), idem(), true);
        assertThat(ownerStockIn.statusCode()).isEqualTo(201);
        assertThat(readJson(ownerStockIn).get("data").get("referenceType").asString()).isEqualTo("STOCK_IN");

        // WH1 staff adds 4 more units without submitting unitCost (resolves 200 ETB fallback, cost redacted in response)
        HttpResponse<String> staffStockIn = wh1Client.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", variantId,
                "quantity", new BigDecimal("4"),
                "batchNumber", "LOT-E2E-" + s,
                "expiryDate", expiry.toString(),
                "referenceCode", "STK-WH1-" + s,
                "reason", "Replenishment stock-in"
        ), idem(), true);
        assertThat(staffStockIn.statusCode()).isEqualTo(201);
        assertThat(readJson(staffStockIn).get("data").has("unitCost")).isFalse();
        assertThat(readJson(staffStockIn).get("data").has("totalCost")).isFalse();

        // Mark 1 damaged and 1 quarantined via Stock Adjustment (leaving 12 available)
        assertThat(wh1Client.post(ApiPaths.INVENTORY_BASE + "/adjustments", Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", variantId,
                "adjustmentType", "MARK_DAMAGED",
                "quantity", new BigDecimal("1"),
                "batchNumber", "LOT-E2E-" + s,
                "reasonCode", "DAMAGED_IN_HANDLING"
        ), idem(), true).statusCode()).isEqualTo(201);
        assertThat(wh1Client.post(ApiPaths.INVENTORY_BASE + "/adjustments", Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", variantId,
                "adjustmentType", "MARK_QUARANTINED",
                "quantity", new BigDecimal("1"),
                "batchNumber", "LOT-E2E-" + s,
                "reasonCode", "QUALITY_HOLD"
        ), idem(), true).statusCode()).isEqualTo(201);

        // Verify WH1 inventory balance: 12 available (damaged + quarantined excluded from available!)
        HttpResponse<String> availAfterStockIn = ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + varStr(variantId), true);
        assertThat(readJson(availAfterStockIn).get("data").get("availableQuantity").decimalValue()).isEqualByComparingTo("12");
        assertThat(readJson(availAfterStockIn).get("data").get("damagedQuantity").decimalValue()).isEqualByComparingTo("1");
        assertThat(readJson(availAfterStockIn).get("data").get("quarantinedQuantity").decimalValue()).isEqualByComparingTo("1");

        // Verify FIFO layer (owner sees unitCost=200 and sourceType=STOCK_IN; WH1 staff cannot query costing)
        HttpResponse<String> layersRes = ownerA.get(
                ApiPaths.COSTING_BASE + "/layers?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId, true);
        assertThat(layersRes.statusCode()).isEqualTo(200);
        assertThat(readJson(layersRes).get("data").get("items").get(0).get("unitCost").decimalValue()).isEqualByComparingTo("200");
        assertThat(readJson(layersRes).get("data").get("items").get(0).get("sourceType").asString()).isEqualTo("STOCK_IN");
        assertThat(wh1Client.get(
                ApiPaths.COSTING_BASE + "/layers?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId, true).statusCode())
                .isEqualTo(403);

        // Warehouse Transfer: 2 units WH1 -> WH2
        HttpResponse<String> trfCreate = wh1Client.post(ApiPaths.STOCK_TRANSFERS_BASE, Map.of(
                "transferNumber", "TRF-E2E-" + s,
                "sourceWarehouseId", warehouseA1Id,
                "destinationWarehouseId", warehouseA2Id,
                "items", List.of(Map.of(
                        "productVariantId", variantId,
                        "quantity", new BigDecimal("2"),
                        "batchNumber", "LOT-E2E-" + s
                ))
        ), idem(), true);
        assertThat(trfCreate.statusCode()).isEqualTo(201);
        UUID trfId = UUID.fromString(readJson(trfCreate).get("data").get("id").asString());
        UUID trfItemId = UUID.fromString(readJson(trfCreate).get("data").get("items").get(0).get("id").asString());

        assertThat(wh1Client.post(ApiPaths.STOCK_TRANSFERS_BASE + "/" + trfId + "/dispatch", Map.of(), idem(), true).statusCode()).isEqualTo(200);
        // Owner receives transfer at WH2 (WH1-only staff cannot receive at WH2)
        assertThat(ownerA.post(ApiPaths.STOCK_TRANSFERS_BASE + "/" + trfId + "/receive", Map.of(
                "items", List.of(Map.of("transferItemId", trfItemId, "receivedQuantity", new BigDecimal("2")))
        ), idem(), true).statusCode()).isEqualTo(200);

        // WH1 now has 10 available; WH2 now has 2 available
        assertThat(readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId, true))
                .get("data").get("availableQuantity").decimalValue()).isEqualByComparingTo("10");
        assertThat(readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA2Id + "&productVariantId=" + variantId, true))
                .get("data").get("availableQuantity").decimalValue()).isEqualByComparingTo("2");

        // -------- Workflow C: Customer Address (DELIVERY), Sales Order (INTERNAL_STAFF), Confirm (Reserve), Payment & Allocation --------
        assertThat(ownerA.post(ApiPaths.CUSTOMERS_BASE + "/" + customerAId + "/addresses", Map.of(
                "addressType", "DELIVERY",
                "country", "Ethiopia",
                "city", "Addis Ababa",
                "street", "Kazanchis 99",
                "isDefault", false
        ), null, true).statusCode()).isEqualTo(201);

        HttpResponse<String> ordRes = cashierA.post(ApiPaths.ORDERS_BASE, Map.of(
                "orderNumber", "SO-E2E-" + s,
                "orderSource", "INTERNAL_STAFF",
                "customerId", customerAId,
                "taxExempt", true,
                "items", List.of(Map.of(
                        "productVariantId", variantId,
                        "warehouseId", warehouseA1Id,
                        "quantity", new BigDecimal("4")
                ))
        ), idem(), true);
        assertThat(ordRes.statusCode()).isEqualTo(201);
        UUID orderId = UUID.fromString(readJson(ordRes).get("data").get("id").asString());
        UUID orderItemId = UUID.fromString(readJson(ordRes).get("data").get("items").get(0).get("id").asString());

        assertThat(cashierA.post(ApiPaths.ORDERS_BASE + "/" + orderId + "/submit", Map.of(), idem(), true).statusCode()).isEqualTo(200);
        HttpResponse<String> confRes = cashierA.post(ApiPaths.ORDERS_BASE + "/" + orderId + "/confirm", Map.of(), idem(), true);
        assertThat(confRes.statusCode()).isEqualTo(200);
        assertThat(readJson(confRes).get("data").get("status").asString()).isEqualTo("CONFIRMED");

        // Payment & allocation: 2000 ETB covers 4 * 500 = 2000 ETB
        HttpResponse<String> payRes = cashierA.post(ApiPaths.PAYMENTS_BASE, Map.of(
                "paymentNumber", "PAY-E2E-" + s,
                "customerId", customerAId,
                "paymentMethod", "BANK_TRANSFER",
                "paymentReference", "CBE-E2E-" + s,
                "amount", new BigDecimal("2000.00")
        ), idem(), true);
        assertThat(payRes.statusCode()).isEqualTo(201);
        UUID paymentId = UUID.fromString(readJson(payRes).get("data").get("id").asString());

        HttpResponse<String> allocRes = cashierA.post(ApiPaths.PAYMENTS_BASE + "/" + paymentId + "/allocations", Map.of(
                "allocations", List.of(Map.of("salesOrderId", orderId, "allocatedAmount", new BigDecimal("2000.00")))
        ), idem(), true);
        assertThat(allocRes.statusCode()).isEqualTo(200);

        // -------- Workflow D: Fulfillment (Start -> Pick -> Pack -> Prepare -> Dispatch) + Delivery Attempt (CUSTOMER_UNAVAILABLE) + POD --------
        HttpResponse<String> fulCreate = wh1Client.post(ApiPaths.FULFILLMENTS_BASE, Map.of(
                "salesOrderId", orderId,
                "warehouseId", warehouseA1Id,
                "fulfillmentNumber", "FUL-E2E-" + s
        ), idem(), true);
        assertThat(fulCreate.statusCode()).isEqualTo(201);
        UUID fulId = UUID.fromString(readJson(fulCreate).get("data").get("fulfillment").get("id").asString());
        UUID pickItemId = UUID.fromString(readJson(fulCreate).get("data").get("pickingTask").get("items").get(0).get("id").asString());

        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/start-picking", Map.of(), idem(), true).statusCode()).isEqualTo(200);
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/complete-picking", Map.of(
                "items", List.of(Map.of("pickingTaskItemId", pickItemId, "pickedQuantity", new BigDecimal("4"), "batchNumber", "LOT-E2E-" + s))
        ), idem(), true).statusCode()).isEqualTo(200);
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/pack", Map.of(
                "packageReference", "BOX-E2E-1"
        ), idem(), true).statusCode()).isEqualTo(200);
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/prepare-dispatch", Map.of(), idem(), true).statusCode()).isEqualTo(200);

        // Available is 6 (10 eligible - 4 reserved), eligibleOnHand still 12 (2 damaged/quarantined untouched, 10 good untouched) BEFORE dispatch!
        assertThat(readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId, true))
                .get("data").get("availableQuantity").decimalValue()).isEqualByComparingTo("6");
        assertThat(readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId, true))
                .get("data").get("reservedQuantity").decimalValue()).isEqualByComparingTo("4");

        // Dispatch deducts reserved stock & consumes FIFO layer
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/dispatch", Map.of(
                "dispatchNumber", "DSP-E2E-" + s,
                "carrierReference", "TRUCK-01"
        ), idem(), true).statusCode()).isEqualTo(200);
        assertThat(readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId, true))
                .get("data").get("reservedQuantity").decimalValue()).isEqualByComparingTo("0");

        // Delivery create -> assign -> start -> log attempt (CUSTOMER_UNAVAILABLE -> order stays DISPATCHED) -> POD complete -> DELIVERED
        HttpResponse<String> dlvCreate = ownerA.post(ApiPaths.DELIVERIES_BASE, Map.of(
                "fulfillmentId", fulId,
                "deliveryNumber", "DLV-E2E-" + s,
                "trackingNumber", "TRK-E2E-" + s,
                "deliveryPersonnelMembershipId", driverAMembershipId
        ), idem(), true);
        assertThat(dlvCreate.statusCode()).isEqualTo(201);
        UUID dlvId = UUID.fromString(readJson(dlvCreate).get("data").get("delivery").get("id").asString());

        assertThat(driverA.post(ApiPaths.DELIVERIES_BASE + "/" + dlvId + "/start", Map.of(
                "targetStatus", "OUT_FOR_DELIVERY"
        ), idem(), true).statusCode()).isEqualTo(200);

        HttpResponse<String> attemptRes = driverA.post(ApiPaths.DELIVERIES_BASE + "/" + dlvId + "/attempts", Map.of(
                "attemptStatus", "CUSTOMER_UNAVAILABLE",
                "failureReason", "Recipient out at lunch",
                "markAsFailed", false
        ), idem(), true);
        assertThat(attemptRes.statusCode()).isEqualTo(200);
        assertThat(readJson(cashierA.get(ApiPaths.ORDERS_BASE + "/" + orderId, true)).get("data").get("status").asString())
                .isEqualTo("DISPATCHED");

        HttpResponse<String> podRes = driverA.post(ApiPaths.DELIVERIES_BASE + "/" + dlvId + "/complete", Map.of(
                "receivedByName", "Abebe Buyer",
                "signatureReference", "SIG-E2E-" + s
        ), idem(), true);
        assertThat(podRes.statusCode()).isEqualTo(200);
        assertThat(readJson(cashierA.get(ApiPaths.ORDERS_BASE + "/" + orderId, true)).get("data").get("status").asString())
                .isEqualTo("DELIVERED");

        // -------- Workflow E: Return (OTHER) -> Approve -> Inspect 4 Buckets (MIXED) -> FIFO Restock -> Refund (RECORDED) --------
        // Standard quantity-tracked variant completes full return+refund workflow cleanly here;
        // batch-, expiry-, serial-, and combined-tracked return inspections are verified in Phase156TrackedReturnsIT.
        UUID retVarId = createProductAndVariant(ownerA, categoryAId, uomAId, "RETSTD-" + s, new BigDecimal("500.00"), false, false);
        assertThat(ownerA.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseA1Id, "productVariantId", retVarId,
                "quantity", new BigDecimal("5"), "unitCost", new BigDecimal("200.00")
        ), idem(), true).statusCode()).isEqualTo(201);

        HttpResponse<String> retOrdRes = cashierA.post(ApiPaths.ORDERS_BASE, Map.of(
                "orderNumber", "SO-RET-" + s, "orderSource", "INTERNAL_STAFF", "customerId", customerAId, "taxExempt", true,
                "items", List.of(Map.of("productVariantId", retVarId, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("4")))
        ), idem(), true);
        assertThat(retOrdRes.statusCode()).isEqualTo(201);
        UUID retOrderId = UUID.fromString(readJson(retOrdRes).get("data").get("id").asString());
        UUID retOrderItemId = UUID.fromString(readJson(retOrdRes).get("data").get("items").get(0).get("id").asString());
        assertThat(cashierA.post(ApiPaths.ORDERS_BASE + "/" + retOrderId + "/confirm", Map.of(), idem(), true).statusCode()).isEqualTo(200);

        HttpResponse<String> retPay = cashierA.post(ApiPaths.PAYMENTS_BASE, Map.of(
                "paymentNumber", "PAY-RET-" + s, "customerId", customerAId, "paymentMethod", "CASH",
                "amount", new BigDecimal("2000.00")
        ), idem(), true);
        UUID retPayId = UUID.fromString(readJson(retPay).get("data").get("id").asString());
        assertThat(cashierA.post(ApiPaths.PAYMENTS_BASE + "/" + retPayId + "/allocations", Map.of(
                "allocations", List.of(Map.of("salesOrderId", retOrderId, "allocatedAmount", new BigDecimal("2000.00")))
        ), idem(), true).statusCode()).isEqualTo(200);

        HttpResponse<String> retFul = wh1Client.post(ApiPaths.FULFILLMENTS_BASE, Map.of(
                "salesOrderId", retOrderId, "warehouseId", warehouseA1Id, "fulfillmentNumber", "FUL-RET-" + s
        ), idem(), true);
        UUID retFulId = UUID.fromString(readJson(retFul).get("data").get("fulfillment").get("id").asString());
        UUID retPickItemId = UUID.fromString(readJson(retFul).get("data").get("pickingTask").get("items").get(0).get("id").asString());
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + retFulId + "/start-picking", Map.of(), idem(), true).statusCode()).isEqualTo(200);
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + retFulId + "/complete-picking", Map.of(
                "items", List.of(Map.of("pickingTaskItemId", retPickItemId, "pickedQuantity", new BigDecimal("4")))
        ), idem(), true).statusCode()).isEqualTo(200);
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + retFulId + "/pack", Map.of("packageReference", "BOX-RET"), idem(), true).statusCode()).isEqualTo(200);
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + retFulId + "/prepare-dispatch", Map.of(), idem(), true).statusCode()).isEqualTo(200);
        assertThat(wh1Client.post(ApiPaths.FULFILLMENTS_BASE + "/" + retFulId + "/dispatch", Map.of("dispatchNumber", "DSP-RET-" + s), idem(), true).statusCode()).isEqualTo(200);

        HttpResponse<String> retCreate = ownerA.post(ApiPaths.RETURNS_BASE, Map.of(
                "returnNumber", "RET-E2E-" + s,
                "salesOrderId", retOrderId,
                "returnReason", "Mixed customer return",
                "items", List.of(Map.of(
                        "salesOrderItemId", retOrderItemId,
                        "quantity", new BigDecimal("3"),
                        "returnCondition", "OTHER"
                ))
        ), idem(), true);
        assertThat(retCreate.statusCode()).isEqualTo(201);
        UUID returnId = UUID.fromString(readJson(retCreate).get("data").get("returnRequest").get("id").asString());
        UUID retItemId = UUID.fromString(readJson(retCreate).get("data").get("items").get(0).get("id").asString());

        assertThat(ownerA.post(ApiPaths.RETURNS_BASE + "/" + returnId + "/approve", Map.of(), idem(), true).statusCode()).isEqualTo(200);

        // WH1 staff inspects WITHOUT INVENTORY_COST_VIEW -> 2 restocked, 1 quarantined (disposition=MIXED)
        HttpResponse<String> inspRes = wh1Client.post(ApiPaths.RETURNS_BASE + "/" + returnId + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", retItemId,
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("2"),
                        "damagedQuantity", BigDecimal.ZERO,
                        "quarantinedQuantity", new BigDecimal("1"),
                        "rejectedQuantity", BigDecimal.ZERO,
                        "disposition", "MIXED",
                        "inspectionNotes", "2 pristine, 1 damp carton quarantined"
                ))
        ), idem(), true);
        assertThat(inspRes.statusCode()).isEqualTo(200);
        // Verify originalUnitCost redacted for WH1 staff!
        JsonNode inspItem = readJson(inspRes).get("data").get("items").get(0);
        assertThat(!inspItem.has("originalUnitCost") || inspItem.get("originalUnitCost").isNull()).isTrue();

        // Available at WH1 increased ONLY by restocked 2 (1 -> 3); quarantined is 1!
        HttpResponse<String> availAfterReturn = ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + retVarId, true);
        assertThat(readJson(availAfterReturn).get("data").get("availableQuantity").decimalValue()).isEqualByComparingTo("3");
        assertThat(readJson(availAfterReturn).get("data").get("quarantinedQuantity").decimalValue()).isEqualByComparingTo("1");

        // Create Refund for 1000 ETB (2 restocked * 500) -> Record
        HttpResponse<String> refundCreate = ownerA.post(ApiPaths.REFUNDS_BASE, Map.of(
                "returnRequestId", returnId,
                "refundReference", "RFD-E2E-" + s,
                "paymentReference", "CBE-RFD-" + s,
                "items", List.of(Map.of(
                        "returnItemId", retItemId,
                        "quantity", new BigDecimal("2"),
                        "productAmount", new BigDecimal("1000.00")
                ))
        ), idem(), true);
        assertThat(refundCreate.statusCode()).isEqualTo(201);
        UUID refundId = UUID.fromString(readJson(refundCreate).get("data").get("refund").get("id").asString());

        HttpResponse<String> refundRec = ownerA.post(ApiPaths.REFUNDS_BASE + "/" + refundId + "/record", Map.of(
                "paymentReference", "CBE-RFD-" + s,
                "notes", "Settled via bank transfer"
        ), idem(), true);
        assertThat(refundRec.statusCode()).isEqualTo(200);
        assertThat(readJson(refundRec).get("data").get("refund").get("refundStatus").asString()).isEqualTo("RECORDED");
        assertThat(readJson(ownerA.get(ApiPaths.RETURNS_BASE + "/" + returnId, true))
                .get("data").get("returnRequest").get("returnStatus").asString()).isEqualTo("COMPLETED");
    }

    @Test
    void liveHttpWorkflowFCustomerPortalAndMultiCompanyLimitationVerification() throws Exception {
        String s = shortRand();
        BrowserHttpSession ownerA = newSession();
        BrowserHttpSession ownerB = newSession();
        loginEmployee(ownerA, ownerAEmail, STRONG_PASS, companyAId);
        loginEmployee(ownerB, ownerBEmail, STRONG_PASS, companyBId);

        UUID varA = createProductAndVariant(ownerA, categoryAId, uomAId, "PORTA-" + s, new BigDecimal("300.00"), false, false);
        assertThat(ownerA.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseA1Id, "productVariantId", varA,
                "quantity", new BigDecimal("10"), "unitCost", new BigDecimal("120.00")
        ), idem(), true).statusCode()).isEqualTo(201);

        UUID varB = createProductAndVariant(ownerB, categoryBId, uomBId, "PORTB-" + s, new BigDecimal("450.00"), false, false);
        assertThat(ownerB.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseB1Id, "productVariantId", varB,
                "quantity", new BigDecimal("10"), "unitCost", new BigDecimal("200.00")
        ), idem(), true).statusCode()).isEqualTo(201);

        BrowserHttpSession portalClient = newSession();
        loginPortal(portalClient, portalEmail, STRONG_PASS);

        // Customer linked to BOTH Company A and Company B sees 2 linked companies
        HttpResponse<String> meRes = portalClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/companies", true);
        assertThat(meRes.statusCode()).isEqualTo(200);
        assertThat(readJson(meRes).get("data").size()).isGreaterThanOrEqualTo(2);

        // Primary Seller (Company A): Create -> Confirm -> Track -> Notifications -> Cancel pre-dispatch order
        HttpResponse<String> ordA = portalClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders", Map.of(
                "orderNumber", "PO-PORTA-" + s,
                "customerId", customerAId,
                "deliveryAddressId", customerAAddressId,
                "confirmImmediately", false,
                "items", List.of(Map.of("productVariantId", varA, "preferredWarehouseId", warehouseA1Id, "quantity", new BigDecimal("2")))
        ), idem(), true);
        assertThat(ordA.statusCode()).isEqualTo(201);
        UUID ordAId = UUID.fromString(readJson(ordA).get("data").get("id").asString());

        assertThat(portalClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordAId + "/confirm", Map.of(), idem(), true).statusCode()).isEqualTo(200);
        assertThat(portalClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordAId, true).statusCode()).isEqualTo(200);
        assertThat(portalClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordAId + "/tracking", true).statusCode()).isEqualTo(200);
        assertThat(portalClient.get(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE, true).statusCode()).isEqualTo(200);

        // Cancel pre-dispatch order succeeds
        assertThat(portalClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordAId + "/cancel",
                Map.of("reason", "Changed mind"), idem(), true).statusCode()).isEqualTo(200);

        // D-09 Remediated: Secondary Seller (Company B): create, listOrders, detail, confirm, and tracking
        // all succeed across linked companies under per-company PostgreSQL RLS switching (see Phase156MultiCompanyPortalIT).
        HttpResponse<String> ordB = portalClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders", Map.of(
                "orderNumber", "PO-PORTB-" + s,
                "customerId", customerBId,
                "deliveryAddressId", customerBAddressId,
                "confirmImmediately", true,
                "items", List.of(Map.of("productVariantId", varB, "preferredWarehouseId", warehouseB1Id, "quantity", new BigDecimal("1")))
        ), idem(), true);
        assertThat(ordB.statusCode()).isEqualTo(201);
        UUID ordBId = UUID.fromString(readJson(ordB).get("data").get("id").asString());

        HttpResponse<String> listOrders = portalClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders?size=50", true);
        assertThat(listOrders.statusCode()).isEqualTo(200);
        List<String> listedIds = new ArrayList<>();
        readJson(listOrders).get("data").get("items").forEach(item -> listedIds.add(item.get("id").asString()));
        assertThat(listedIds).contains(ordAId.toString(), ordBId.toString());

        HttpResponse<String> ordBTracking = portalClient.get(
                ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordBId + "/tracking", true);
        assertThat(ordBTracking.statusCode()).isEqualTo(200);
        assertThat(readJson(ordBTracking).get("data").get("orderNumber").asString()).isEqualTo("PO-PORTB-" + s);

        // Other customer ownership isolation
        BrowserHttpSession otherClient = newSession();
        loginPortal(otherClient, portalOtherEmail, STRONG_PASS);
        assertThat(otherClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordAId, true).statusCode()).isEqualTo(403);
    }

    @Test
    void liveHttpIdempotencyReplayConflictAndConcurrentReservationRaceCondition() throws Exception {
        String s = shortRand();
        BrowserHttpSession ownerA = newSession();
        loginEmployee(ownerA, ownerAEmail, STRONG_PASS, companyAId);

        UUID varId = createProductAndVariant(ownerA, categoryAId, uomAId, "CONC-" + s, new BigDecimal("100.00"), false, false);

        // 1. Idempotency replay + payload mismatch conflict
        String sameKey = "idem-live-" + s;
        Map<String, Object> receiptBody = Map.of(
                "warehouseId", warehouseA1Id, "productVariantId", varId,
                "quantity", new BigDecimal("5"), "unitCost", new BigDecimal("40.00"));
        HttpResponse<String> first = ownerA.post(ApiPaths.INVENTORY_BASE + "/stock-in", receiptBody, sameKey, true);
        HttpResponse<String> replay = ownerA.post(ApiPaths.INVENTORY_BASE + "/stock-in", receiptBody, sameKey, true);
        assertThat(first.statusCode()).isEqualTo(201);
        assertThat(replay.statusCode()).isEqualTo(201);
        assertThat(replay.headers().firstValue(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER)).contains("true");
        assertThat(readJson(replay).get("data").get("id").asString())
                .isEqualTo(readJson(first).get("data").get("id").asString());

        HttpResponse<String> conflict = ownerA.post(ApiPaths.INVENTORY_BASE + "/stock-in", Map.of(
                "warehouseId", warehouseA1Id, "productVariantId", varId,
                "quantity", new BigDecimal("99"), "unitCost", new BigDecimal("40.00")), sameKey, true);
        assertThat(conflict.statusCode()).isEqualTo(409);

        // 2. Concurrent order confirmation race: 5 available, 2 threads each confirm an order requesting 4 -> strictly 1 succeeds!
        HttpResponse<String> o1 = ownerA.post(ApiPaths.ORDERS_BASE, Map.of(
                "orderNumber", "SO-RACE1-" + s, "orderSource", "INTERNAL_STAFF", "customerId", customerAId,
                "items", List.of(Map.of("productVariantId", varId, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("4")))
        ), idem(), true);
        HttpResponse<String> o2 = ownerA.post(ApiPaths.ORDERS_BASE, Map.of(
                "orderNumber", "SO-RACE2-" + s, "orderSource", "INTERNAL_STAFF", "customerId", customerAId,
                "items", List.of(Map.of("productVariantId", varId, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("4")))
        ), idem(), true);
        UUID id1 = UUID.fromString(readJson(o1).get("data").get("id").asString());
        UUID id2 = UUID.fromString(readJson(o2).get("data").get("id").asString());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        Callable<Integer> c1 = () -> {
            gate.await(5, TimeUnit.SECONDS);
            return ownerA.post(ApiPaths.ORDERS_BASE + "/" + id1 + "/confirm", Map.of(), idem(), true).statusCode();
        };
        Callable<Integer> c2 = () -> {
            gate.await(5, TimeUnit.SECONDS);
            return ownerA.post(ApiPaths.ORDERS_BASE + "/" + id2 + "/confirm", Map.of(), idem(), true).statusCode();
        };
        Future<Integer> f1 = pool.submit(c1);
        Future<Integer> f2 = pool.submit(c2);
        gate.countDown();
        int s1 = f1.get(15, TimeUnit.SECONDS);
        int s2 = f2.get(15, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(200, 422);
        HttpResponse<String> availAfterRace = ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + varId, true);
        assertThat(readJson(availAfterRace).get("data").get("reservedQuantity").decimalValue()).isEqualByComparingTo("4");
        assertThat(readJson(availAfterRace).get("data").get("availableQuantity").decimalValue()).isEqualByComparingTo("1");
    }

    // ---------------- Helper methods ----------------

    private BrowserHttpSession newSession() {
        return new BrowserHttpSession("http://localhost:" + port, objectMapper);
    }

    private void loginEmployee(BrowserHttpSession session, String email, String password, UUID companyId) throws Exception {
        session.get(ApiPaths.AUTH_BASE + "/csrf", false);
        Map<String, Object> body = companyId != null
                ? Map.of("email", email, "password", password, "companyId", companyId)
                : Map.of("email", email, "password", password);
        HttpResponse<String> res = session.post(ApiPaths.AUTH_BASE + "/login", body, null, false);
        assertThat(res.statusCode()).isEqualTo(200);
        session.setAccessToken(readJson(res).get("data").get("accessToken").asString());
    }

    private void loginPortal(BrowserHttpSession session, String email, String password) throws Exception {
        session.get(ApiPaths.AUTH_BASE + "/csrf", false);
        HttpResponse<String> res = session.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login",
                Map.of("email", email, "password", password), null, false);
        assertThat(res.statusCode()).isEqualTo(200);
        session.setAccessToken(readJson(res).get("data").get("accessToken").asString());
    }

    private UUID createCompany(BrowserHttpSession superClient, String code, String name) throws Exception {
        HttpResponse<String> res = superClient.post(ApiPaths.PLATFORM_BASE + "/companies",
                Map.of("companyCode", code, "companyName", name), null, false);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createBranch(BrowserHttpSession client, String code, String name) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.BRANCHES_BASE,
                Map.of("branchCode", code, "branchName", name), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createWarehouse(BrowserHttpSession client, UUID branchId, String code, String name) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.WAREHOUSES_BASE,
                Map.of("branchId", branchId, "warehouseCode", code, "warehouseName", name), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private void assignWarehouse(BrowserHttpSession client, UUID membershipId, UUID warehouseId) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.LOCATIONS_BASE + "/assignments",
                Map.of("membershipId", membershipId, "assignmentType", "WAREHOUSE", "warehouseId", warehouseId),
                null, true);
        assertThat(res.statusCode()).isEqualTo(201);
    }

    private UUID createCategory(BrowserHttpSession client, String name) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.CATEGORIES_BASE, Map.of("categoryName", name), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createUom(BrowserHttpSession client, String name, String symbol) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.UNITS_OF_MEASURE_BASE,
                Map.of("unitName", name, "unitSymbol", symbol), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createProductAndVariant(
            BrowserHttpSession client,
            UUID categoryId,
            UUID uomId,
            String sku,
            BigDecimal sellingPrice,
            boolean batchTracking,
            boolean expiryTracking
    ) throws Exception {
        HttpResponse<String> prod = client.post(ApiPaths.PRODUCTS_BASE,
                Map.of("categoryId", categoryId, "productName", "Product " + sku), null, true);
        assertThat(prod.statusCode()).isEqualTo(201);
        UUID productId = UUID.fromString(readJson(prod).get("data").get("id").asString());

        HttpResponse<String> variant = client.post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants", Map.of(
                "sku", sku,
                "variantName", sku + " Variant",
                "sellingPrice", sellingPrice,
                "unitOfMeasureId", uomId,
                "trackingConfiguration", Map.of(
                        "quantityTrackingEnabled", true,
                        "serialTrackingEnabled", false,
                        "batchTrackingEnabled", batchTracking,
                        "expiryTrackingEnabled", expiryTracking
                )
        ), null, true);
        assertThat(variant.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(variant).get("data").get("id").asString());
    }

    private UUID registerPortalAccount(BrowserHttpSession client, String fullName, String email) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register",
                Map.of("fullName", fullName, "email", email, "password", STRONG_PASS), null, false);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createCustomer(BrowserHttpSession client, String name) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.CUSTOMERS_BASE,
                Map.of("customerType", "BUSINESS", "customerName", name), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID addCustomerDeliveryAddress(BrowserHttpSession client, UUID customerId, String city, String street) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/addresses",
                Map.of("addressType", "DELIVERY", "country", "Ethiopia", "city", city, "street", street, "isDefault", true),
                null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private void linkPortalCustomer(BrowserHttpSession client, UUID customerId, UUID portalAccountId) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/portal-links",
                Map.of("customerAccountId", portalAccountId), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
    }

    private UUID roleId(String roleCode) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM roles WHERE role_code = ? AND company_id IS NULL", UUID.class, roleCode);
    }

    private UUID provisionUserWithMembership(UUID companyId, String fullName, String email, UUID roleId) {
        String hash = new BCryptPasswordEncoder(10).encode(STRONG_PASS);
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update(
                "INSERT INTO users (id, full_name, email, password_hash, account_status, is_email_verified, is_phone_verified, failed_login_attempts) "
                        + "VALUES (?, ?, ?, ?, 'ACTIVE', true, false, 0)",
                userId, fullName, email.toLowerCase(), hash
        );
        return provisionAdditionalMembership(companyId, userId, roleId);
    }

    private UUID provisionAdditionalMembership(UUID companyId, UUID userId, UUID roleId) {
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

    private JsonNode readJson(HttpResponse<String> response) throws Exception {
        return objectMapper.readTree(response.body());
    }

    private String idem() {
        return "p156-" + UUID.randomUUID();
    }

    private String varStr(UUID id) {
        return id.toString();
    }

    private String shortRand() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    private static final class BrowserHttpSession {
        private final String baseUrl;
        private final ObjectMapper objectMapper;
        private final CookieManager cookieManager;
        private final HttpClient httpClient;
        private String accessToken;

        private BrowserHttpSession(String baseUrl, ObjectMapper objectMapper) {
            this.baseUrl = baseUrl;
            this.objectMapper = objectMapper;
            this.cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
            this.httpClient = HttpClient.newBuilder()
                    .cookieHandler(cookieManager)
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();
        }

        void setAccessToken(String accessToken) {
            this.accessToken = accessToken;
        }

        String jarXsrf() {
            return cookieJar.get("XSRF-TOKEN");
        }

        Optional<HttpCookie> findCookie(String name) {
            return cookieManager.getCookieStore().getCookies().stream()
                    .filter(c -> c.getName().equals(name))
                    .reduce((first, second) -> second);
        }

        String cookieSummary() {
            return cookieManager.getCookieStore().getCookies().stream()
                    .map(c -> c.getName() + "=" + c.getValue() + "(domain=" + c.getDomain() + ",path=" + c.getPath() + ",sec=" + c.getSecure() + ")")
                    .toList()
                    .toString();
        }

        String cookiesFor(String path) throws Exception {
            return cookieManager.get(URI.create(baseUrl + path), Map.of()).toString();
        }

        HttpResponse<String> send(HttpRequest req) throws Exception {
            HttpResponse<String> res = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            for (String setCookie : res.headers().allValues("Set-Cookie")) {
                for (HttpCookie parsed : HttpCookie.parse(setCookie)) {
                    if (parsed.getMaxAge() == 0) {
                        cookieJar.remove(parsed.getName());
                    } else {
                        cookieJar.put(parsed.getName(), parsed.getValue());
                    }
                }
            }
            return res;
        }

        private final java.util.Map<String, String> cookieJar = new java.util.concurrent.ConcurrentHashMap<>();

        HttpResponse<String> get(String path, boolean sendAuth) throws Exception {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .header("Origin", FRONTEND_ORIGIN)
                    .GET();
            if (sendAuth && accessToken != null) {
                builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
            }
            return send(builder.build());
        }

        HttpResponse<String> post(String path, Object body, String idempotencyKey, boolean includeXsrfHeader) throws Exception {
            String payload = objectMapper.writeValueAsString(body);
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .header("Origin", FRONTEND_ORIGIN)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload));
            if (accessToken != null) {
                builder.header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
            }
            if (idempotencyKey != null) {
                builder.header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idempotencyKey);
            }
            if (includeXsrfHeader) {
                String xsrf = cookieJar.get("XSRF-TOKEN");
                if (xsrf != null) {
                    builder.header(HttpHeaderConstants.CSRF_HEADER, xsrf);
                }
            }
            return send(builder.build());
        }
    }
}

