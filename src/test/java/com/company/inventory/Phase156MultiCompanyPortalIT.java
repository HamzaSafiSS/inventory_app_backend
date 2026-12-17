package com.company.inventory;

import com.company.inventory.background.infrastructure.OutboxEventProcessor;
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
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D-09 Multi-Company Customer Portal Remediation Integration Suite.
 *
 * Verifies single-seller and multi-seller customer portal order listing (pagination, sorting,
 * deduplication), order detail/confirm/cancel, shipment tracking, notification inbox/unread
 * counts/mark-read/preferences, revoked links, cross-customer/cross-company rejection, and
 * PostgreSQL FORCE ROW LEVEL SECURITY enforcement against real HTTP and PostgreSQL 18.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestAuthNotificationConfig.class)
@TestPropertySource(properties = {
        "app.security.cookie.secure=false",
        "app.security.rate-limit.enabled=false"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase156MultiCompanyPortalIT {

    private static final String STRONG_PASS = "PortalD09Pass!2026";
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

    @Autowired
    private OutboxEventProcessor outboxEventProcessor;

    private String s;
    private UUID companyAId;
    private UUID companyBId;
    private UUID companyCId;
    private UUID warehouseAId;
    private UUID warehouseBId;
    private UUID warehouseCId;
    private UUID variantAId;
    private UUID variantBId;
    private UUID variantCId;

    private String ownerAEmail;
    private String ownerBEmail;
    private String ownerCEmail;
    private String singlePortalEmail;
    private String multiPortalEmail;
    private String thirdPortalEmail;

    private UUID singlePortalAccountId;
    private UUID multiPortalAccountId;
    private UUID thirdPortalAccountId;

    private UUID singleCustomerAId;
    private UUID singleAddressAId;
    private UUID multiCustomerAId;
    private UUID multiAddressAId;
    private UUID multiCustomerBId;
    private UUID multiAddressBId;
    private UUID customerCId;
    private UUID addressCId;

    @BeforeAll
    void setUp() throws Exception {
        s = UUID.randomUUID().toString().substring(0, 8);
        UUID roleOwnerId = roleId("COMPANY_OWNER");

        String superEmail = "d09-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("D09 SuperAdmin", superEmail, STRONG_PASS);
        BrowserHttpSession superClient = newSession();
        loginEmployee(superClient, superEmail, null);

        companyAId = createCompany(superClient, "D09A-" + s, "Addis Alpha Supply PLC");
        companyBId = createCompany(superClient, "D09B-" + s, "Nile Beta Logistics PLC");
        companyCId = createCompany(superClient, "D09C-" + s, "Awash Gamma PLC");

        ownerAEmail = "d09-own-a-" + s + "@alpha.et";
        ownerBEmail = "d09-own-b-" + s + "@beta.et";
        ownerCEmail = "d09-own-c-" + s + "@gamma.et";
        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, roleOwnerId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, roleOwnerId);
        provisionUserWithMembership(companyCId, "Owner C", ownerCEmail, roleOwnerId);

        BrowserHttpSession ownerA = loggedInEmployee(ownerAEmail, companyAId);
        BrowserHttpSession ownerB = loggedInEmployee(ownerBEmail, companyBId);
        BrowserHttpSession ownerC = loggedInEmployee(ownerCEmail, companyCId);

        UUID branchA = createBranch(ownerA, "BA-" + s, "Alpha Branch");
        warehouseAId = createWarehouse(ownerA, branchA, "WA-" + s, "Alpha Warehouse");
        UUID catA = createCategory(ownerA, "CatA-" + s);
        UUID uomA = createUom(ownerA, "UnitA-" + s, "UA-" + s);
        variantAId = createVariantAndReceive(ownerA, catA, uomA, warehouseAId, "VARA-" + s, new BigDecimal("250.00"));

        UUID branchB = createBranch(ownerB, "BB-" + s, "Beta Branch");
        warehouseBId = createWarehouse(ownerB, branchB, "WB-" + s, "Beta Warehouse");
        UUID catB = createCategory(ownerB, "CatB-" + s);
        UUID uomB = createUom(ownerB, "UnitB-" + s, "UB-" + s);
        variantBId = createVariantAndReceive(ownerB, catB, uomB, warehouseBId, "VARB-" + s, new BigDecimal("350.00"));

        UUID branchC = createBranch(ownerC, "BC-" + s, "Gamma Branch");
        warehouseCId = createWarehouse(ownerC, branchC, "WC-" + s, "Gamma Warehouse");
        UUID catC = createCategory(ownerC, "CatC-" + s);
        UUID uomC = createUom(ownerC, "UnitC-" + s, "UC-" + s);
        variantCId = createVariantAndReceive(ownerC, catC, uomC, warehouseCId, "VARC-" + s, new BigDecimal("500.00"));

        singlePortalEmail = "d09-single-" + s + "@buyer.et";
        multiPortalEmail = "d09-multi-" + s + "@buyer.et";
        thirdPortalEmail = "d09-third-" + s + "@buyer.et";

        singlePortalAccountId = registerPortalAccount("Single Seller Buyer", singlePortalEmail);
        multiPortalAccountId = registerPortalAccount("Multi Seller Buyer", multiPortalEmail);
        thirdPortalAccountId = registerPortalAccount("Gamma Buyer", thirdPortalEmail);

        singleCustomerAId = createCustomer(ownerA, "Single Buyer A " + s);
        singleAddressAId = addAddress(ownerA, singleCustomerAId, "Addis Ababa", "Single St 1");
        linkPortalCustomer(ownerA, singleCustomerAId, singlePortalAccountId);

        multiCustomerAId = createCustomer(ownerA, "Multi Buyer Alpha " + s);
        multiAddressAId = addAddress(ownerA, multiCustomerAId, "Addis Ababa", "Bole 10");
        linkPortalCustomer(ownerA, multiCustomerAId, multiPortalAccountId);

        multiCustomerBId = createCustomer(ownerB, "Multi Buyer Beta " + s);
        multiAddressBId = addAddress(ownerB, multiCustomerBId, "Hawassa", "Lake Rd 22");
        linkPortalCustomer(ownerB, multiCustomerBId, multiPortalAccountId);

        customerCId = createCustomer(ownerC, "Gamma Isolated Buyer " + s);
        addressCId = addAddress(ownerC, customerCId, "Adama", "Central 3");
        linkPortalCustomer(ownerC, customerCId, thirdPortalAccountId);
    }

    @Test
    void singleSellerBehavior_remainsUnchangedAndIsolated() throws Exception {
        BrowserHttpSession singleClient = loggedInPortal(singlePortalEmail);

        HttpResponse<String> ord1 = createPortalOrder(
                singleClient, singleCustomerAId, singleAddressAId, warehouseAId, variantAId,
                "D09-S1-" + s, true);
        assertThat(ord1.statusCode()).isEqualTo(201);
        UUID ord1Id = UUID.fromString(readJson(ord1).get("data").get("id").asString());

        HttpResponse<String> listed = singleClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders?size=20", true);
        assertThat(listed.statusCode()).isEqualTo(200);
        List<String> ids = extractFieldList(readJson(listed).get("data").get("items"), "id");
        assertThat(ids).containsExactly(ord1Id.toString());

        assertThat(singleClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ord1Id, true).statusCode())
                .isEqualTo(200);
        assertThat(singleClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ord1Id + "/tracking", true).statusCode())
                .isEqualTo(200);
    }

    @Test
    void multiCompanyCustomerPortal_supportsOrdersTrackingNotificationsPaginationSortingAndIsolation() throws Exception {
        BrowserHttpSession ownerA = loggedInEmployee(ownerAEmail, companyAId);
        BrowserHttpSession ownerB = loggedInEmployee(ownerBEmail, companyBId);
        BrowserHttpSession multiClient = loggedInPortal(multiPortalEmail);
        BrowserHttpSession thirdClient = loggedInPortal(thirdPortalEmail);

        // 1. Place draft & confirmed orders on Primary Seller (Company A) and Secondary Seller (Company B)
        HttpResponse<String> ordAResp = createPortalOrder(
                multiClient, multiCustomerAId, multiAddressAId, warehouseAId, variantAId,
                "D09-M-02-A-" + s, true);
        assertThat(ordAResp.statusCode()).isEqualTo(201);
        UUID ordAId = UUID.fromString(readJson(ordAResp).get("data").get("id").asString());

        HttpResponse<String> ordB1Resp = createPortalOrder(
                multiClient, multiCustomerBId, multiAddressBId, warehouseBId, variantBId,
                "D09-M-01-B-" + s, true);
        assertThat(ordB1Resp.statusCode()).isEqualTo(201);
        UUID ordB1Id = UUID.fromString(readJson(ordB1Resp).get("data").get("id").asString());

        HttpResponse<String> ordB2DraftResp = createPortalOrder(
                multiClient, multiCustomerBId, multiAddressBId, warehouseBId, variantBId,
                "D09-M-03-B-" + s, false);
        assertThat(ordB2DraftResp.statusCode()).isEqualTo(201);
        UUID ordB2Id = UUID.fromString(readJson(ordB2DraftResp).get("data").get("id").asString());

        // Create third-company isolated order (Gamma) that multiClient must NEVER see
        HttpResponse<String> ordCResp = createPortalOrder(
                thirdClient, customerCId, addressCId, warehouseCId, variantCId,
                "D09-C-ISO-" + s, true);
        assertThat(ordCResp.statusCode()).isEqualTo(201);
        UUID ordCId = UUID.fromString(readJson(ordCResp).get("data").get("id").asString());

        // 2. Customer linked to two sellers lists orders from BOTH companies with zero duplicates & intact companyId
        HttpResponse<String> allOrdersResp = multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_BASE + "/orders?page=0&size=20&sort=orderNumber,asc", true);
        assertThat(allOrdersResp.statusCode()).isEqualTo(200);
        JsonNode allOrdersPage = readJson(allOrdersResp).get("data");
        List<String> allIds = extractFieldList(allOrdersPage.get("items"), "id");
        assertThat(allIds).containsExactly(ordB1Id.toString(), ordAId.toString(), ordB2Id.toString());
        assertThat(new LinkedHashSet<>(allIds)).hasSize(3);
        assertThat(allIds).doesNotContain(ordCId.toString());

        // Verify each listed order retains its true seller companyId & customerId
        assertThat(allOrdersPage.get("items").get(0).get("companyId").asString()).isEqualTo(companyBId.toString());
        assertThat(allOrdersPage.get("items").get(1).get("companyId").asString()).isEqualTo(companyAId.toString());
        assertThat(allOrdersPage.get("items").get(2).get("companyId").asString()).isEqualTo(companyBId.toString());

        // 3. Verify pagination across aggregated multi-company results
        HttpResponse<String> page0 = multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_BASE + "/orders?page=0&size=2&sort=orderNumber,asc", true);
        HttpResponse<String> page1 = multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_BASE + "/orders?page=1&size=2&sort=orderNumber,asc", true);
        assertThat(readJson(page0).get("data").get("totalElements").asLong()).isEqualTo(3L);
        assertThat(readJson(page0).get("data").get("totalPages").asInt()).isEqualTo(2);
        assertThat(extractFieldList(readJson(page0).get("data").get("items"), "id"))
                .containsExactly(ordB1Id.toString(), ordAId.toString());
        assertThat(extractFieldList(readJson(page1).get("data").get("items"), "id"))
                .containsExactly(ordB2Id.toString());

        // 4. Secondary seller order details, confirmation, and pre-dispatch cancellation work under proper customer scope
        HttpResponse<String> detailB = multiClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordB2Id, true);
        assertThat(detailB.statusCode()).isEqualTo(200);
        assertThat(readJson(detailB).get("data").get("companyId").asString()).isEqualTo(companyBId.toString());
        assertThat(multiClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordB2Id + "/confirm",
                Map.of(), idem(), true).statusCode()).isEqualTo(200);
        assertThat(multiClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordB2Id + "/cancel",
                Map.of("reason", "Duplicate secondary draft"), idem(), true).statusCode()).isEqualTo(200);

        // 5. Create shipment + delivery on Secondary Seller (Company B) & dispatch -> verify customer-safe tracking!
        dispatchAndStartDelivery(ownerB, ordB1Id, warehouseBId, "B1-" + s);
        HttpResponse<String> trackB = multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordB1Id + "/tracking", true);
        assertThat(trackB.statusCode()).isEqualTo(200);
        JsonNode trackBData = readJson(trackB).get("data");
        assertThat(trackBData.get("orderId").asString()).isEqualTo(ordB1Id.toString());
        assertThat(trackBData.get("shipments")).hasSize(1);
        assertThat(trackBData.get("shipments").get(0).get("trackingNumber").asString()).isEqualTo("TRK-B1-" + s);
        // Confirm customer-safe tracking does not leak internal companyId/cost fields
        assertThat(trackBData.has("companyId")).isFalse();

        // Dispatch Primary Seller order too so BOTH companies produce customer notifications
        dispatchAndStartDelivery(ownerA, ordAId, warehouseAId, "A1-" + s);
        processOutboxUntilIdle();

        // 6. Verify aggregated notifications across Primary & Secondary sellers + unread counts + markRead ownership
        HttpResponse<String> notifAll = multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?size=50", true);
        assertThat(notifAll.statusCode()).isEqualTo(200);
        JsonNode notifAllData = readJson(notifAll).get("data");
        long initialTotal = notifAllData.get("totalElements").asLong();

        UUID notifAId = findSingleCustomerNotificationId(companyAId, multiCustomerAId, ordAId);
        UUID notifBId = findSingleCustomerNotificationId(companyBId, multiCustomerBId, ordB1Id);
        UUID notifCId = findSingleCustomerNotificationId(companyCId, customerCId, ordCId);
        assertThat(notifAId).isNotNull();
        assertThat(notifBId).isNotNull();
        assertThat(notifCId).isNotNull();

        List<String> visibleNotifIds = extractFieldList(notifAllData.get("items"), "id");
        assertThat(visibleNotifIds).contains(notifAId.toString(), notifBId.toString());
        assertThat(visibleNotifIds).doesNotContain(notifCId.toString());

        HttpResponse<String> unreadBeforeResp = multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?unreadOnly=true&size=50", true);
        long unreadBefore = readJson(unreadBeforeResp).get("data").get("totalElements").asLong();
        assertThat(unreadBefore).isEqualTo(initialTotal);

        // Secondary seller notification detail & markRead affect ONLY that notification
        assertThat(multiClient.get(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + notifBId, true).statusCode())
                .isEqualTo(200);
        HttpResponse<String> markBRead = multiClient.post(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + notifBId + "/read", Map.of(), null, true);
        assertThat(markBRead.statusCode()).isEqualTo(200);
        assertThat(readJson(markBRead).get("data").get("status").asString()).isEqualTo("READ");

        long unreadAfterOne = readJson(multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?unreadOnly=true&size=50", true))
                .get("data").get("totalElements").asLong();
        assertThat(unreadAfterOne).isEqualTo(unreadBefore - 1);

        // Primary seller notification remains UNREAD until explicitly marked or mark-all-read
        List<String> remainingUnreadIds = extractFieldList(readJson(multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?unreadOnly=true&size=50", true))
                .get("data").get("items"), "id");
        assertThat(remainingUnreadIds).contains(notifAId.toString()).doesNotContain(notifBId.toString());

        // Cross-customer / cross-company rejection on notifications & orders
        assertThat(multiClient.get(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + notifCId, true).statusCode())
                .isEqualTo(404);
        assertThat(multiClient.post(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + notifCId + "/read",
                Map.of(), null, true).statusCode()).isEqualTo(404);
        assertThat(thirdClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordB1Id, true).statusCode())
                .isEqualTo(403);
        assertThat(thirdClient.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordB1Id + "/tracking", true).statusCode())
                .isEqualTo(404);

        // Also ensure ownerA cannot read Company B's order via internal API
        assertThat(ownerA.get(ApiPaths.ORDERS_BASE + "/" + ordB1Id, true).statusCode()).isEqualTo(404);

        // Mark all remaining notifications read across both companies
        HttpResponse<String> markAllResp = multiClient.post(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/read-all", Map.of(), null, true);
        assertThat(markAllResp.statusCode()).isEqualTo(200);
        assertThat(readJson(markAllResp).get("data").get("updated").asLong()).isGreaterThanOrEqualTo(unreadAfterOne);

        long unreadAfterAll = readJson(multiClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?unreadOnly=true&size=50", true))
                .get("data").get("totalElements").asLong();
        assertThat(unreadAfterAll).isZero();

        // Direct PostgreSQL FORCE RLS check: binding app.current_company_id=companyAId hides Company B rows
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', '', true)", String.class);
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)",
                    String.class, companyAId.toString());
            Integer visibleOrdBUnderA = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM sales_orders WHERE id = ?", Integer.class, ordB1Id);
            Integer visibleNotifBUnderA = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM notifications WHERE id = ?", Integer.class, notifBId);
            assertThat(visibleOrdBUnderA).isZero();
            assertThat(visibleNotifBUnderA).isZero();
        });
    }

    @Test
    void revokedCustomerLink_isRejectedAcrossOrdersTrackingAndNotificationsWhileRemainingActiveLinksStayAccessible() throws Exception {
        BrowserHttpSession ownerA = loggedInEmployee(ownerAEmail, companyAId);
        BrowserHttpSession ownerB = loggedInEmployee(ownerBEmail, companyBId);

        UUID tempCustomerA = createCustomer(ownerA, "Temp Revoke Alpha " + s);
        UUID tempAddressA = addAddress(ownerA, tempCustomerA, "Addis", "Temp A");
        UUID tempCustomerB = createCustomer(ownerB, "Temp Keep Beta " + s);
        UUID tempAddressB = addAddress(ownerB, tempCustomerB, "Hawassa", "Temp B");

        String portalRevokeEmail = "d09-revoke-" + s + "@buyer.et";
        UUID tempPortalAccId = registerPortalAccount("Revoke Test Buyer", portalRevokeEmail);
        linkPortalCustomer(ownerA, tempCustomerA, tempPortalAccId);
        linkPortalCustomer(ownerB, tempCustomerB, tempPortalAccId);

        BrowserHttpSession client = loggedInPortal(portalRevokeEmail);
        UUID ordA = UUID.fromString(readJson(createPortalOrder(
                client, tempCustomerA, tempAddressA, warehouseAId, variantAId, "D09-REV-A-" + s, true
        )).get("data").get("id").asString());
        UUID ordB = UUID.fromString(readJson(createPortalOrder(
                client, tempCustomerB, tempAddressB, warehouseBId, variantBId, "D09-REV-B-" + s, true
        )).get("data").get("id").asString());
        processOutboxUntilIdle();

        UUID notifA = findSingleCustomerNotificationId(companyAId, tempCustomerA, ordA);
        UUID notifB = findSingleCustomerNotificationId(companyBId, tempCustomerB, ordB);

        // Revoke link to Company A while leaving link to Company B ACTIVE
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(
                    "UPDATE customer_account_links SET link_status = 'REVOKED' " +
                            "WHERE company_id = ? AND customer_account_id = ? AND customer_id = ?",
                    companyAId, tempPortalAccId, tempCustomerA
            );
        });

        // Order creation on revoked relationship rejected with 403 CUSTOMER_ACCESS_DENIED
        HttpResponse<String> createOnRevoked = createPortalOrder(
                client, tempCustomerA, tempAddressA, warehouseAId, variantAId, "D09-REV-FAIL-" + s, false);
        assertThat(createOnRevoked.statusCode()).isEqualTo(403);

        // Revoked company orders & notifications disappear; active secondary Company B stays intact!
        List<String> listedOrderIds = extractFieldList(readJson(client.get(
                ApiPaths.CUSTOMER_PORTAL_BASE + "/orders?size=20", true)).get("data").get("items"), "id");
        assertThat(listedOrderIds).contains(ordB.toString()).doesNotContain(ordA.toString());

        assertThat(client.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordA, true).statusCode()).isEqualTo(403);
        assertThat(client.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordA + "/tracking", true).statusCode())
                .isEqualTo(404);
        assertThat(client.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordB, true).statusCode()).isEqualTo(200);
        assertThat(client.get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + ordB + "/tracking", true).statusCode())
                .isEqualTo(200);

        List<String> listedNotifs = extractFieldList(readJson(client.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?size=20", true)).get("data").get("items"), "id");
        assertThat(listedNotifs).contains(notifB.toString()).doesNotContain(notifA.toString());
        assertThat(client.get(ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "/" + notifA, true).statusCode())
                .isEqualTo(404);
    }

    @Test
    void multiCompanyNotificationPreferences_mergeConservativelyUpdateAcrossSellersEnforceMandatoryRejectUnknownAndExcludeRevoked()
            throws Exception {
        BrowserHttpSession ownerA = loggedInEmployee(ownerAEmail, companyAId);
        BrowserHttpSession ownerB = loggedInEmployee(ownerBEmail, companyBId);

        UUID prefCustA = createCustomer(ownerA, "Pref Alpha " + s);
        UUID prefCustB = createCustomer(ownerB, "Pref Beta " + s);
        String prefEmail = "d09-pref-" + s + "@buyer.et";
        UUID prefPortalAccId = registerPortalAccount("Pref Multi Buyer", prefEmail);
        linkPortalCustomer(ownerA, prefCustA, prefPortalAccId);
        linkPortalCustomer(ownerB, prefCustB, prefPortalAccId);

        String customBetaType = "D09_BETA_PROMO_" + s.toUpperCase();
        try {
            // Make ORDER_CONFIRMED|IN_APP mandatory ONLY in Company B, and add a Company B-only optional type.
            insertCompanyTemplateOverride(companyBId, "ORDER_CONFIRMED", "ORDER_CONFIRMED", "IN_APP", true);
            insertCompanyTemplateOverride(companyBId, customBetaType, customBetaType, "IN_APP", false);

            BrowserHttpSession prefClient = loggedInPortal(prefEmail);

            // 1. Retrieve merged preferences across both active linked companies.
            JsonNode initialPrefs = readJson(prefClient.get(
                    ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences", true)).get("data");
            JsonNode initCancelledInApp = findPreferenceNode(initialPrefs, "ORDER_CANCELLED", "IN_APP");
            JsonNode initConfirmedInApp = findPreferenceNode(initialPrefs, "ORDER_CONFIRMED", "IN_APP");
            JsonNode initMandatoryGlobal = findPreferenceNode(initialPrefs, "SYSTEM_JOB_FAILURE", "IN_APP");
            JsonNode initBetaOnly = findPreferenceNode(initialPrefs, customBetaType, "IN_APP");

            assertThat(initCancelledInApp).isNotNull();
            assertThat(initCancelledInApp.get("enabled").asBoolean()).isTrue();
            assertThat(initCancelledInApp.get("mandatory").asBoolean()).isFalse();
            assertThat(initConfirmedInApp).isNotNull();
            assertThat(initConfirmedInApp.get("enabled").asBoolean()).isTrue();
            assertThat(initConfirmedInApp.get("mandatory").asBoolean()).isTrue();
            assertThat(initMandatoryGlobal).isNotNull();
            assertThat(initMandatoryGlobal.get("mandatory").asBoolean()).isTrue();
            assertThat(initBetaOnly).isNotNull();
            assertThat(initBetaOnly.get("enabled").asBoolean()).isTrue();
            assertThat(initBetaOnly.get("mandatory").asBoolean()).isFalse();

            // 2. Conservative merge: explicit disable in ONE company disables optional channel across merge,
            //    while mandatory in another company forces enabled=true and mandatory=true.
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO notification_preferences "
                                + "(id, company_id, recipient_type, recipient_id, notification_type, channel, is_enabled) "
                                + "VALUES (?, ?, 'CUSTOMER', ?, 'ORDER_CANCELLED', 'EMAIL', false)",
                        UUID.randomUUID(), companyAId, prefCustA
                );
                jdbcTemplate.update(
                        "INSERT INTO notification_preferences "
                                + "(id, company_id, recipient_type, recipient_id, notification_type, channel, is_enabled) "
                                + "VALUES (?, ?, 'CUSTOMER', ?, 'ORDER_CONFIRMED', 'IN_APP', false)",
                        UUID.randomUUID(), companyAId, prefCustA
                );
            });

            JsonNode mergedPrefs = readJson(prefClient.get(
                    ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences", true)).get("data");
            JsonNode mergedCancelledEmail = findPreferenceNode(mergedPrefs, "ORDER_CANCELLED", "EMAIL");
            JsonNode mergedConfirmedInApp = findPreferenceNode(mergedPrefs, "ORDER_CONFIRMED", "IN_APP");
            assertThat(mergedCancelledEmail.get("enabled").asBoolean()).isFalse();
            assertThat(mergedCancelledEmail.get("mandatory").asBoolean()).isFalse();
            assertThat(mergedConfirmedInApp.get("enabled").asBoolean()).isTrue();
            assertThat(mergedConfirmedInApp.get("mandatory").asBoolean()).isTrue();

            // 3. Updating preferences propagates across all applicable linked seller companies.
            HttpResponse<String> updateResp = prefClient.put(
                    ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences",
                    Map.of("preferences", List.of(
                            Map.of("notificationType", "ORDER_CANCELLED", "channel", "IN_APP", "enabled", false),
                            Map.of("notificationType", "ORDER_CANCELLED", "channel", "EMAIL", "enabled", true),
                            Map.of("notificationType", customBetaType, "channel", "IN_APP", "enabled", false)
                    )),
                    null,
                    true
            );
            assertThat(updateResp.statusCode()).isEqualTo(200);
            JsonNode updatedData = readJson(updateResp).get("data");
            assertThat(findPreferenceNode(updatedData, "ORDER_CANCELLED", "IN_APP").get("enabled").asBoolean())
                    .isFalse();
            assertThat(findPreferenceNode(updatedData, "ORDER_CANCELLED", "EMAIL").get("enabled").asBoolean())
                    .isTrue();
            assertThat(findPreferenceNode(updatedData, customBetaType, "IN_APP").get("enabled").asBoolean())
                    .isFalse();

            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                Boolean enabledCancelledInAppA = jdbcTemplate.queryForObject(
                        "SELECT is_enabled FROM notification_preferences WHERE company_id = ? "
                                + "AND recipient_type = 'CUSTOMER' AND recipient_id = ? "
                                + "AND notification_type = 'ORDER_CANCELLED' AND channel = 'IN_APP'",
                        Boolean.class, companyAId, prefCustA
                );
                Boolean enabledCancelledInAppB = jdbcTemplate.queryForObject(
                        "SELECT is_enabled FROM notification_preferences WHERE company_id = ? "
                                + "AND recipient_type = 'CUSTOMER' AND recipient_id = ? "
                                + "AND notification_type = 'ORDER_CANCELLED' AND channel = 'IN_APP'",
                        Boolean.class, companyBId, prefCustB
                );
                Boolean enabledCancelledEmailA = jdbcTemplate.queryForObject(
                        "SELECT is_enabled FROM notification_preferences WHERE company_id = ? "
                                + "AND recipient_type = 'CUSTOMER' AND recipient_id = ? "
                                + "AND notification_type = 'ORDER_CANCELLED' AND channel = 'EMAIL'",
                        Boolean.class, companyAId, prefCustA
                );
                Boolean enabledCancelledEmailB = jdbcTemplate.queryForObject(
                        "SELECT is_enabled FROM notification_preferences WHERE company_id = ? "
                                + "AND recipient_type = 'CUSTOMER' AND recipient_id = ? "
                                + "AND notification_type = 'ORDER_CANCELLED' AND channel = 'EMAIL'",
                        Boolean.class, companyBId, prefCustB
                );
                Boolean enabledBetaOnlyB = jdbcTemplate.queryForObject(
                        "SELECT is_enabled FROM notification_preferences WHERE company_id = ? "
                                + "AND recipient_type = 'CUSTOMER' AND recipient_id = ? "
                                + "AND notification_type = ? AND channel = 'IN_APP'",
                        Boolean.class, companyBId, prefCustB, customBetaType
                );
                Integer customBetaRowsInA = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM notification_preferences WHERE company_id = ? "
                                + "AND recipient_type = 'CUSTOMER' AND recipient_id = ? AND notification_type = ?",
                        Integer.class, companyAId, prefCustA, customBetaType
                );
                assertThat(enabledCancelledInAppA).isFalse();
                assertThat(enabledCancelledInAppB).isFalse();
                assertThat(enabledCancelledEmailA).isTrue();
                assertThat(enabledCancelledEmailB).isTrue();
                assertThat(enabledBetaOnlyB).isFalse();
                assertThat(customBetaRowsInA).isZero();
            });

            // 4. Prevent disabling mandatory channels (both globally mandatory and seller-override mandatory).
            HttpResponse<String> disableGlobalMandatory = prefClient.put(
                    ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences",
                    Map.of("preferences", List.of(Map.of(
                            "notificationType", "SYSTEM_JOB_FAILURE", "channel", "IN_APP", "enabled", false
                    ))),
                    null,
                    true
            );
            assertThat(disableGlobalMandatory.statusCode()).isEqualTo(422);
            assertThat(readJson(disableGlobalMandatory).get("errors").get(0).get("code").asString())
                    .isEqualTo("MANDATORY_NOTIFICATION_REQUIRED");

            HttpResponse<String> disableCompanyBMandatory = prefClient.put(
                    ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences",
                    Map.of("preferences", List.of(Map.of(
                            "notificationType", "ORDER_CONFIRMED", "channel", "IN_APP", "enabled", false
                    ))),
                    null,
                    true
            );
            assertThat(disableCompanyBMandatory.statusCode()).isEqualTo(422);
            assertThat(readJson(disableCompanyBMandatory).get("errors").get(0).get("code").asString())
                    .isEqualTo("MANDATORY_NOTIFICATION_REQUIRED");

            // 5. Reject unknown notification types with 400 UNKNOWN_NOTIFICATION_TYPE.
            HttpResponse<String> unknownTypeResp = prefClient.put(
                    ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences",
                    Map.of("preferences", List.of(Map.of(
                            "notificationType", "D09_UNKNOWN_TYPE_" + s, "channel", "IN_APP", "enabled", false
                    ))),
                    null,
                    true
            );
            assertThat(unknownTypeResp.statusCode()).isEqualTo(400);
            assertThat(readJson(unknownTypeResp).get("errors").get(0).get("code").asString())
                    .isEqualTo("UNKNOWN_NOTIFICATION_TYPE");

            // 6. Revoking Company B removes its templates and mandatory overrides from the customer's preferences.
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "UPDATE customer_account_links SET link_status = 'REVOKED' "
                                + "WHERE company_id = ? AND customer_account_id = ? AND customer_id = ?",
                        companyBId, prefPortalAccId, prefCustB
                );
            });

            JsonNode afterRevokePrefs = readJson(prefClient.get(
                    ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences", true)).get("data");
            assertThat(findPreferenceNode(afterRevokePrefs, customBetaType, "IN_APP")).isNull();
            JsonNode confirmedAfterRevoke = findPreferenceNode(afterRevokePrefs, "ORDER_CONFIRMED", "IN_APP");
            assertThat(confirmedAfterRevoke).isNotNull();
            assertThat(confirmedAfterRevoke.get("mandatory").asBoolean()).isFalse();
            assertThat(confirmedAfterRevoke.get("enabled").asBoolean()).isFalse();

            HttpResponse<String> updateRevokedOnlyType = prefClient.put(
                    ApiPaths.CUSTOMER_PORTAL_BASE + "/notification-preferences",
                    Map.of("preferences", List.of(Map.of(
                            "notificationType", customBetaType, "channel", "IN_APP", "enabled", true
                    ))),
                    null,
                    true
            );
            assertThat(updateRevokedOnlyType.statusCode()).isEqualTo(400);
            assertThat(readJson(updateRevokedOnlyType).get("errors").get(0).get("code").asString())
                    .isEqualTo("UNKNOWN_NOTIFICATION_TYPE");
        } finally {
            deleteCompanyTemplateOverrides(companyBId, List.of("ORDER_CONFIRMED", customBetaType));
        }
    }

    @Test
    void multiCompanyNotifications_supportGlobalSortingPaginationExactTotalsStableTieBreakingAndNoDuplicates()
            throws Exception {
        BrowserHttpSession ownerA = loggedInEmployee(ownerAEmail, companyAId);
        BrowserHttpSession ownerB = loggedInEmployee(ownerBEmail, companyBId);

        UUID pagCustA = createCustomer(ownerA, "Pag Notif Alpha " + s);
        UUID pagAddrA = addAddress(ownerA, pagCustA, "Addis", "Page A St");
        UUID pagCustB = createCustomer(ownerB, "Pag Notif Beta " + s);
        UUID pagAddrB = addAddress(ownerB, pagCustB, "Hawassa", "Page B St");

        String pagEmail = "d09-notif-page-" + s + "@buyer.et";
        UUID pagPortalAccId = registerPortalAccount("Paginated Notif Buyer", pagEmail);
        linkPortalCustomer(ownerA, pagCustA, pagPortalAccId);
        linkPortalCustomer(ownerB, pagCustB, pagPortalAccId);

        BrowserHttpSession pagClient = loggedInPortal(pagEmail);

        // Produce one real notification per company through confirmed portal orders + outbox.
        UUID ordA = UUID.fromString(readJson(createPortalOrder(
                pagClient, pagCustA, pagAddrA, warehouseAId, variantAId, "D09-NP-A-" + s, true
        )).get("data").get("id").asString());
        UUID ordB = UUID.fromString(readJson(createPortalOrder(
                pagClient, pagCustB, pagAddrB, warehouseBId, variantBId, "D09-NP-B-" + s, true
        )).get("data").get("id").asString());
        processOutboxUntilIdle();

        UUID nATie = findSingleCustomerInAppNotificationId(companyAId, pagCustA, ordA);
        UUID nBTop = findSingleCustomerInAppNotificationId(companyBId, pagCustB, ordB);
        assertThat(nATie).isNotNull();
        assertThat(nBTop).isNotNull();

        Instant tTop = Instant.parse("2026-06-01T12:00:00Z");
        Instant tTie = Instant.parse("2026-06-01T11:00:00Z");
        Instant tMid = Instant.parse("2026-06-01T10:00:00Z");
        Instant tOld = Instant.parse("2026-06-01T09:00:00Z");

        UUID nBTie = UUID.randomUUID();
        UUID nAMid = UUID.randomUUID();
        UUID nAOld = UUID.randomUUID();

        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            // Keep ONLY the two IN_APP outbox notifications plus three deterministic IN_APP records.
            jdbcTemplate.update(
                    "DELETE FROM notifications WHERE ((company_id = ? AND recipient_id = ?) "
                            + "OR (company_id = ? AND recipient_id = ?)) AND id NOT IN (?, ?)",
                    companyAId, pagCustA, companyBId, pagCustB, nATie, nBTop
            );
            jdbcTemplate.update("UPDATE notifications SET created_at = ? WHERE id = ?",
                    Timestamp.from(tTop), nBTop);
            jdbcTemplate.update("UPDATE notifications SET created_at = ? WHERE id = ?",
                    Timestamp.from(tTie), nATie);
        });

        insertNotificationRow(nBTie, companyBId, "CUSTOMER", pagCustB, "ORDER_CONFIRMED", tTie, "tie-b-" + s);
        insertNotificationRow(nAMid, companyAId, "CUSTOMER", pagCustA, "ORDER_CANCELLED", tMid, "mid-a-" + s);
        insertNotificationRow(nAOld, companyAId, "CUSTOMER", pagCustA, "ORDER_REJECTED", tOld, "old-a-" + s);

        List<UUID> tieOrdered = Stream.of(nATie, nBTie).sorted(Comparator.naturalOrder()).toList();
        UUID tieFirst = tieOrdered.get(0);
        UUID tieSecond = tieOrdered.get(1);

        // 1. CreatedAt DESC across both companies (size=2 puts the identical-timestamp tie across page 0 -> page 1).
        JsonNode createdP0 = readJson(pagClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?page=0&size=2&sort=createdAt,desc", true)).get("data");
        JsonNode createdP1 = readJson(pagClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?page=1&size=2&sort=createdAt,desc", true)).get("data");
        JsonNode createdP2 = readJson(pagClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?page=2&size=2&sort=createdAt,desc", true)).get("data");

        assertThat(createdP0.get("totalElements").asLong()).isEqualTo(5L);
        assertThat(createdP0.get("totalPages").asInt()).isEqualTo(3);
        assertThat(createdP1.get("totalElements").asLong()).isEqualTo(5L);
        assertThat(createdP2.get("totalElements").asLong()).isEqualTo(5L);

        List<String> createdPage0Ids = extractFieldList(createdP0.get("items"), "id");
        List<String> createdPage1Ids = extractFieldList(createdP1.get("items"), "id");
        List<String> createdPage2Ids = extractFieldList(createdP2.get("items"), "id");

        assertThat(createdPage0Ids).containsExactly(nBTop.toString(), tieFirst.toString());
        assertThat(createdPage1Ids).containsExactly(tieSecond.toString(), nAMid.toString());
        assertThat(createdPage2Ids).containsExactly(nAOld.toString());

        List<String> createdUnion = new ArrayList<>();
        createdUnion.addAll(createdPage0Ids);
        createdUnion.addAll(createdPage1Ids);
        createdUnion.addAll(createdPage2Ids);
        assertThat(createdUnion).hasSize(5);
        assertThat(new LinkedHashSet<>(createdUnion)).hasSize(5);

        // Repeat page 0 & page 1 reads to verify tie-breaker stability across requests.
        assertThat(extractFieldList(readJson(pagClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?page=0&size=2&sort=createdAt,desc", true))
                .get("data").get("items"), "id")).containsExactlyElementsOf(createdPage0Ids);
        assertThat(extractFieldList(readJson(pagClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?page=1&size=2&sort=createdAt,desc", true))
                .get("data").get("items"), "id")).containsExactlyElementsOf(createdPage1Ids);

        // 2. NotificationType ASC across both companies with createdAt DESC + id ASC tie-breaking.
        JsonNode typeP0 = readJson(pagClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?page=0&size=2&sort=notificationType,asc", true))
                .get("data");
        JsonNode typeP1 = readJson(pagClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?page=1&size=2&sort=notificationType,asc", true))
                .get("data");
        JsonNode typeP2 = readJson(pagClient.get(
                ApiPaths.CUSTOMER_PORTAL_NOTIFICATIONS_BASE + "?page=2&size=2&sort=notificationType,asc", true))
                .get("data");

        assertThat(typeP0.get("totalElements").asLong()).isEqualTo(5L);
        assertThat(typeP0.get("totalPages").asInt()).isEqualTo(3);

        List<String> typePage0Ids = extractFieldList(typeP0.get("items"), "id");
        List<String> typePage1Ids = extractFieldList(typeP1.get("items"), "id");
        List<String> typePage2Ids = extractFieldList(typeP2.get("items"), "id");

        assertThat(typePage0Ids).containsExactly(nAMid.toString(), nBTop.toString());
        assertThat(typePage1Ids).containsExactly(tieFirst.toString(), tieSecond.toString());
        assertThat(typePage2Ids).containsExactly(nAOld.toString());

        List<String> typeUnion = new ArrayList<>();
        typeUnion.addAll(typePage0Ids);
        typeUnion.addAll(typePage1Ids);
        typeUnion.addAll(typePage2Ids);
        assertThat(typeUnion).hasSize(5);
        assertThat(new LinkedHashSet<>(typeUnion)).hasSize(5);
    }

    @Test
    void internalEmployeeNotifications_remainUnchangedAndIsolatedToActiveCompany() throws Exception {
        UUID roleOwnerId = roleId("COMPANY_OWNER");
        String empEmail = "d09-emp-reg-" + s + "@multi.et";
        provisionUserWithMembership(companyAId, "Multi Company Employee", empEmail, roleOwnerId);
        UUID empUserId = findUserIdByEmail(empEmail);
        addCompanyMembership(companyBId, empUserId, roleOwnerId);

        UUID empA1 = UUID.randomUUID();
        UUID empA2 = UUID.randomUUID();
        UUID empA3 = UUID.randomUUID();
        UUID empB1 = UUID.randomUUID();
        UUID empB2 = UUID.randomUUID();
        UUID customerAOnly = UUID.randomUUID();

        Instant t1 = Instant.parse("2026-06-02T09:00:00Z");
        Instant t2 = Instant.parse("2026-06-02T10:00:00Z");
        Instant t3 = Instant.parse("2026-06-02T11:00:00Z");

        insertNotificationRow(empA1, companyAId, "INTERNAL_USER", empUserId, "ORDER_CREATED", t1, "emp-a1-" + s);
        insertNotificationRow(empA2, companyAId, "INTERNAL_USER", empUserId, "ORDER_CONFIRMED", t2, "emp-a2-" + s);
        insertNotificationRow(empA3, companyAId, "INTERNAL_USER", empUserId, "ORDER_CANCELLED", t3, "emp-a3-" + s);
        insertNotificationRow(empB1, companyBId, "INTERNAL_USER", empUserId, "ORDER_CREATED", t2, "emp-b1-" + s);
        insertNotificationRow(empB2, companyBId, "INTERNAL_USER", empUserId, "ORDER_CONFIRMED", t3, "emp-b2-" + s);
        insertNotificationRow(
                customerAOnly, companyAId, "CUSTOMER", singleCustomerAId, "ORDER_CREATED", t3, "cust-a1-" + s);

        String empBetaOnlyType = "D09_EMP_BETA_ONLY_" + s.toUpperCase();
        try {
            insertCompanyTemplateOverride(companyBId, "ORDER_CONFIRMED", "ORDER_CONFIRMED", "IN_APP", true);
            insertCompanyTemplateOverride(companyBId, empBetaOnlyType, empBetaOnlyType, "IN_APP", false);

            BrowserHttpSession empA = loggedInEmployee(empEmail, companyAId);

            // 1. Listing & pagination remain strictly scoped to active Company A INTERNAL_USER records.
            JsonNode empPage0 = readJson(empA.get(
                    ApiPaths.NOTIFICATIONS_BASE + "?page=0&size=2&sort=createdAt,desc", true)).get("data");
            JsonNode empPage1 = readJson(empA.get(
                    ApiPaths.NOTIFICATIONS_BASE + "?page=1&size=2&sort=createdAt,desc", true)).get("data");
            assertThat(empPage0.get("totalElements").asLong()).isEqualTo(3L);
            assertThat(empPage0.get("totalPages").asInt()).isEqualTo(2);
            assertThat(extractFieldList(empPage0.get("items"), "id"))
                    .containsExactly(empA3.toString(), empA2.toString());
            assertThat(extractFieldList(empPage1.get("items"), "id"))
                    .containsExactly(empA1.toString());

            // 2. Cross-company and customer notifications are inaccessible from Company A session.
            assertThat(empA.get(ApiPaths.NOTIFICATIONS_BASE + "/" + empB1, true).statusCode()).isEqualTo(404);
            assertThat(empA.get(ApiPaths.NOTIFICATIONS_BASE + "/" + customerAOnly, true).statusCode()).isEqualTo(404);
            assertThat(empA.post(ApiPaths.NOTIFICATIONS_BASE + "/" + empB1 + "/read", Map.of(), null, true).statusCode())
                    .isEqualTo(404);

            // 3. Single markRead and markAllRead affect ONLY active Company A INTERNAL_USER notifications.
            HttpResponse<String> readOne = empA.post(
                    ApiPaths.NOTIFICATIONS_BASE + "/" + empA3 + "/read", Map.of(), null, true);
            assertThat(readOne.statusCode()).isEqualTo(200);
            assertThat(readJson(readOne).get("data").get("status").asString()).isEqualTo("READ");

            assertThat(readJson(empA.get(ApiPaths.NOTIFICATIONS_BASE + "?unreadOnly=true&size=10", true))
                    .get("data").get("totalElements").asLong()).isEqualTo(2L);

            HttpResponse<String> readAllA = empA.post(
                    ApiPaths.NOTIFICATIONS_BASE + "/read-all", Map.of(), null, true);
            assertThat(readAllA.statusCode()).isEqualTo(200);
            assertThat(readJson(readAllA).get("data").get("updated").asInt()).isEqualTo(2);
            assertThat(readJson(empA.get(ApiPaths.NOTIFICATIONS_BASE + "?unreadOnly=true&size=10", true))
                    .get("data").get("totalElements").asLong()).isZero();

            // Switch session explicitly to Company B -> Company B notifications stayed unread.
            BrowserHttpSession empB = loggedInEmployee(empEmail, companyBId);
            JsonNode empBUnread = readJson(empB.get(
                    ApiPaths.NOTIFICATIONS_BASE + "?unreadOnly=true&size=10", true)).get("data");
            assertThat(empBUnread.get("totalElements").asLong()).isEqualTo(2L);
            assertThat(extractFieldList(empBUnread.get("items"), "id"))
                    .containsExactlyInAnyOrder(empB2.toString(), empB1.toString());

            // 4. Employee notification preferences remain single-company & isolated to active company.
            JsonNode empAPrefs = readJson(empA.get(ApiPaths.NOTIFICATION_PREFERENCES_BASE, true)).get("data");
            assertThat(findPreferenceNode(empAPrefs, empBetaOnlyType, "IN_APP")).isNull();
            assertThat(findPreferenceNode(empAPrefs, "ORDER_CONFIRMED", "IN_APP").get("mandatory").asBoolean())
                    .isFalse();

            HttpResponse<String> empAUpdate = empA.put(
                    ApiPaths.NOTIFICATION_PREFERENCES_BASE,
                    Map.of("preferences", List.of(Map.of(
                            "notificationType", "ORDER_CANCELLED", "channel", "IN_APP", "enabled", false
                    ))),
                    null,
                    true
            );
            assertThat(empAUpdate.statusCode()).isEqualTo(200);
            assertThat(findPreferenceNode(readJson(empAUpdate).get("data"), "ORDER_CANCELLED", "IN_APP")
                    .get("enabled").asBoolean()).isFalse();

            JsonNode empBPrefs = readJson(empB.get(ApiPaths.NOTIFICATION_PREFERENCES_BASE, true)).get("data");
            assertThat(findPreferenceNode(empBPrefs, "ORDER_CANCELLED", "IN_APP").get("enabled").asBoolean())
                    .isTrue();
            assertThat(findPreferenceNode(empBPrefs, "ORDER_CONFIRMED", "IN_APP").get("mandatory").asBoolean())
                    .isTrue();
            assertThat(findPreferenceNode(empBPrefs, empBetaOnlyType, "IN_APP")).isNotNull();

            HttpResponse<String> empADisableMandatory = empA.put(
                    ApiPaths.NOTIFICATION_PREFERENCES_BASE,
                    Map.of("preferences", List.of(Map.of(
                            "notificationType", "SYSTEM_JOB_FAILURE", "channel", "IN_APP", "enabled", false
                    ))),
                    null,
                    true
            );
            assertThat(empADisableMandatory.statusCode()).isEqualTo(422);
            assertThat(readJson(empADisableMandatory).get("errors").get(0).get("code").asString())
                    .isEqualTo("MANDATORY_NOTIFICATION_REQUIRED");
        } finally {
            deleteCompanyTemplateOverrides(companyBId, List.of("ORDER_CONFIRMED", empBetaOnlyType));
        }
    }

    private void dispatchAndStartDelivery(BrowserHttpSession owner, UUID orderId, UUID warehouseId, String tag) throws Exception {
        HttpResponse<String> fulRes = owner.post(ApiPaths.FULFILLMENTS_BASE, Map.of(
                "salesOrderId", orderId,
                "warehouseId", warehouseId,
                "fulfillmentNumber", "FUL-" + tag
        ), idem(), true);
        assertThat(fulRes.statusCode()).isEqualTo(201);
        UUID fulId = UUID.fromString(readJson(fulRes).get("data").get("fulfillment").get("id").asString());
        UUID pickItemId = UUID.fromString(readJson(fulRes).get("data").get("pickingTask").get("items").get(0).get("id").asString());
        assertThat(owner.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/start-picking", Map.of(), idem(), true).statusCode())
                .isEqualTo(200);
        assertThat(owner.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/complete-picking", Map.of(
                "items", List.of(Map.of("pickingTaskItemId", pickItemId, "pickedQuantity", new BigDecimal("1")))
        ), idem(), true).statusCode()).isEqualTo(200);
        assertThat(owner.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/pack", Map.of("packageReference", "BOX-" + tag), idem(), true).statusCode())
                .isEqualTo(200);
        assertThat(owner.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/prepare-dispatch", Map.of(), idem(), true).statusCode())
                .isEqualTo(200);
        assertThat(owner.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/dispatch", Map.of("dispatchNumber", "DSP-" + tag), idem(), true).statusCode())
                .isEqualTo(200);

        HttpResponse<String> dlvRes = owner.post(ApiPaths.DELIVERIES_BASE, Map.of(
                "fulfillmentId", fulId,
                "deliveryNumber", "DLV-" + tag,
                "trackingNumber", "TRK-" + tag
        ), idem(), true);
        assertThat(dlvRes.statusCode()).isEqualTo(201);
    }

    private void processOutboxUntilIdle() {
        for (int i = 0; i < 10; i++) {
            if (outboxEventProcessor.processPendingEvents() == 0) {
                break;
            }
        }
    }

    private UUID findSingleCustomerNotificationId(UUID companyId, UUID customerId, UUID orderId) {
        return transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            List<UUID> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM notifications WHERE company_id = ? AND recipient_type = 'CUSTOMER' " +
                            "AND recipient_id = ? AND related_entity_id = ? ORDER BY created_at ASC LIMIT 1",
                    UUID.class, companyId, customerId, orderId
            );
            return ids.isEmpty() ? null : ids.getFirst();
        });
    }

    private UUID findSingleCustomerInAppNotificationId(UUID companyId, UUID customerId, UUID orderId) {
        return transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            List<UUID> ids = jdbcTemplate.queryForList(
                    "SELECT id FROM notifications WHERE company_id = ? AND recipient_type = 'CUSTOMER' " +
                            "AND channel = 'IN_APP' AND recipient_id = ? AND related_entity_id = ? " +
                            "ORDER BY created_at ASC LIMIT 1",
                    UUID.class, companyId, customerId, orderId
            );
            return ids.isEmpty() ? null : ids.getFirst();
        });
    }

    private HttpResponse<String> createPortalOrder(
            BrowserHttpSession portalClient,
            UUID customerId,
            UUID deliveryAddressId,
            UUID preferredWarehouseId,
            UUID variantId,
            String orderNumber,
            boolean confirmImmediately
    ) throws Exception {
        return portalClient.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders", Map.of(
                "orderNumber", orderNumber,
                "customerId", customerId,
                "deliveryAddressId", deliveryAddressId,
                "confirmImmediately", confirmImmediately,
                "items", List.of(Map.of(
                        "productVariantId", variantId,
                        "preferredWarehouseId", preferredWarehouseId,
                        "quantity", new BigDecimal("1")
                ))
        ), idem(), true);
    }

    private UUID createVariantAndReceive(
            BrowserHttpSession owner,
            UUID categoryId,
            UUID uomId,
            UUID warehouseId,
            String sku,
            BigDecimal sellingPrice
    ) throws Exception {
        UUID productId = UUID.fromString(readJson(owner.post(ApiPaths.PRODUCTS_BASE,
                Map.of("categoryId", categoryId, "productName", "Prod " + sku), null, true)).get("data").get("id").asString());
        UUID variantId = UUID.fromString(readJson(owner.post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants", Map.of(
                "sku", sku,
                "variantName", sku + " Variant",
                "sellingPrice", sellingPrice,
                "unitOfMeasureId", uomId,
                "trackingConfiguration", Map.of(
                        "quantityTrackingEnabled", true,
                        "serialTrackingEnabled", false,
                        "batchTrackingEnabled", false,
                        "expiryTrackingEnabled", false
                )
        ), null, true)).get("data").get("id").asString());
        assertThat(owner.post(ApiPaths.INVENTORY_BASE + "/receipts", Map.of(
                "warehouseId", warehouseId,
                "productVariantId", variantId,
                "quantity", new BigDecimal("20"),
                "unitCost", new BigDecimal("100.00")
        ), idem(), true).statusCode()).isEqualTo(201);
        return variantId;
    }

    private BrowserHttpSession loggedInEmployee(String email, UUID companyId) throws Exception {
        BrowserHttpSession session = newSession();
        loginEmployee(session, email, companyId);
        return session;
    }

    private BrowserHttpSession loggedInPortal(String email) throws Exception {
        BrowserHttpSession session = newSession();
        session.get(ApiPaths.AUTH_BASE + "/csrf", false);
        HttpResponse<String> res = session.post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login",
                Map.of("email", email, "password", STRONG_PASS), null, false);
        assertThat(res.statusCode()).isEqualTo(200);
        session.setAccessToken(readJson(res).get("data").get("accessToken").asString());
        return session;
    }

    private BrowserHttpSession newSession() {
        return new BrowserHttpSession("http://localhost:" + port, objectMapper);
    }

    private void loginEmployee(BrowserHttpSession session, String email, UUID companyId) throws Exception {
        session.get(ApiPaths.AUTH_BASE + "/csrf", false);
        Map<String, Object> body = companyId != null
                ? Map.of("email", email, "password", STRONG_PASS, "companyId", companyId)
                : Map.of("email", email, "password", STRONG_PASS);
        HttpResponse<String> res = session.post(ApiPaths.AUTH_BASE + "/login", body, null, false);
        assertThat(res.statusCode()).isEqualTo(200);
        session.setAccessToken(readJson(res).get("data").get("accessToken").asString());
    }

    private UUID createCompany(BrowserHttpSession superClient, String code, String name) throws Exception {
        return UUID.fromString(readJson(superClient.post(ApiPaths.PLATFORM_BASE + "/companies",
                Map.of("companyCode", code, "companyName", name), null, false)).get("data").get("id").asString());
    }

    private UUID createBranch(BrowserHttpSession owner, String code, String name) throws Exception {
        return UUID.fromString(readJson(owner.post(ApiPaths.BRANCHES_BASE,
                Map.of("branchCode", code, "branchName", name), null, true)).get("data").get("id").asString());
    }

    private UUID createWarehouse(BrowserHttpSession owner, UUID branchId, String code, String name) throws Exception {
        return UUID.fromString(readJson(owner.post(ApiPaths.WAREHOUSES_BASE,
                Map.of("branchId", branchId, "warehouseCode", code, "warehouseName", name), null, true)).get("data").get("id").asString());
    }

    private UUID createCategory(BrowserHttpSession owner, String name) throws Exception {
        return UUID.fromString(readJson(owner.post(ApiPaths.CATEGORIES_BASE,
                Map.of("categoryName", name), null, true)).get("data").get("id").asString());
    }

    private UUID createUom(BrowserHttpSession owner, String name, String symbol) throws Exception {
        return UUID.fromString(readJson(owner.post(ApiPaths.UNITS_OF_MEASURE_BASE,
                Map.of("unitName", name, "unitSymbol", symbol), null, true)).get("data").get("id").asString());
    }

    private UUID registerPortalAccount(String fullName, String email) throws Exception {
        return UUID.fromString(readJson(newSession().post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register",
                Map.of("fullName", fullName, "email", email, "password", STRONG_PASS), null, false)).get("data").get("id").asString());
    }

    private UUID createCustomer(BrowserHttpSession owner, String name) throws Exception {
        return UUID.fromString(readJson(owner.post(ApiPaths.CUSTOMERS_BASE,
                Map.of("customerType", "BUSINESS", "customerName", name), null, true)).get("data").get("id").asString());
    }

    private UUID addAddress(BrowserHttpSession owner, UUID customerId, String city, String street) throws Exception {
        return UUID.fromString(readJson(owner.post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/addresses",
                Map.of("addressType", "DELIVERY", "country", "Ethiopia", "city", city, "street", street, "isDefault", true),
                null, true)).get("data").get("id").asString());
    }

    private void linkPortalCustomer(BrowserHttpSession owner, UUID customerId, UUID portalAccountId) throws Exception {
        assertThat(owner.post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/portal-links",
                Map.of("customerAccountId", portalAccountId), null, true).statusCode()).isEqualTo(201);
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

    private List<String> extractFieldList(JsonNode arrayNode, String fieldName) {
        List<String> values = new ArrayList<>();
        if (arrayNode != null && arrayNode.isArray()) {
            arrayNode.forEach(node -> values.add(node.get(fieldName).asString()));
        }
        return values;
    }

    private JsonNode findPreferenceNode(JsonNode prefsData, String notificationType, String channel) {
        JsonNode preferences = prefsData != null ? prefsData.get("preferences") : null;
        if (preferences == null || !preferences.isArray()) {
            return null;
        }
        for (JsonNode item : preferences) {
            if (notificationType.equals(item.get("notificationType").asString())
                    && channel.equals(item.get("channel").asString())) {
                return item;
            }
        }
        return null;
    }

    private void insertCompanyTemplateOverride(
            UUID companyId,
            String templateCode,
            String notificationType,
            String channel,
            boolean mandatory
    ) {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(
                    "INSERT INTO notification_templates "
                            + "(id, company_id, template_code, notification_type, channel, subject, body, variables, "
                            + "language, is_active, is_mandatory, template_version) "
                            + "VALUES (?, ?, ?, ?, ?, ?, ?, '', 'en', true, ?, 1)",
                    UUID.randomUUID(),
                    companyId,
                    templateCode,
                    notificationType,
                    channel,
                    "Test " + notificationType,
                    "Test body for " + notificationType,
                    mandatory
            );
        });
    }

    private void deleteCompanyTemplateOverrides(UUID companyId, List<String> notificationTypes) {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            for (String type : notificationTypes) {
                jdbcTemplate.update(
                        "DELETE FROM notification_templates WHERE company_id = ? AND notification_type = ?",
                        companyId, type
                );
            }
        });
    }

    private void insertNotificationRow(
            UUID id,
            UUID companyId,
            String recipientType,
            UUID recipientId,
            String notificationType,
            Instant createdAt,
            String deduplicationKey
    ) {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            Timestamp ts = Timestamp.from(createdAt);
            jdbcTemplate.update(
                    "INSERT INTO notifications "
                            + "(id, company_id, recipient_type, recipient_id, channel, notification_type, "
                            + "subject, body, status, deduplication_key, created_at, updated_at) "
                            + "VALUES (?, ?, ?, ?, 'IN_APP', ?, ?, ?, 'DELIVERED', ?, ?, ?)",
                    id,
                    companyId,
                    recipientType,
                    recipientId,
                    notificationType,
                    "Subject " + notificationType,
                    "Body " + notificationType,
                    deduplicationKey,
                    ts,
                    ts
            );
        });
    }

    private UUID findUserIdByEmail(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT id FROM users WHERE LOWER(email) = ?", UUID.class, email.toLowerCase());
    }

    private UUID addCompanyMembership(UUID companyId, UUID userId, UUID roleId) {
        UUID membershipId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(
                    "INSERT INTO memberships (id, company_id, user_id, status, joined_at) "
                            + "VALUES (?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP)",
                    membershipId, companyId, userId
            );
            jdbcTemplate.update(
                    "INSERT INTO membership_roles (id, company_id, membership_id, role_id, assigned_at) "
                            + "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP)",
                    UUID.randomUUID(), companyId, membershipId, roleId
            );
        });
        return membershipId;
    }

    private JsonNode readJson(HttpResponse<String> response) throws Exception {
        return objectMapper.readTree(response.body());
    }

    private String idem() {
        return "d09-" + UUID.randomUUID();
    }

    private static final class BrowserHttpSession {
        private final String baseUrl;
        private final ObjectMapper objectMapper;
        private final HttpClient httpClient;
        private final Map<String, String> cookieJar = new ConcurrentHashMap<>();
        private String accessToken;

        private BrowserHttpSession(String baseUrl, ObjectMapper objectMapper) {
            this.baseUrl = baseUrl;
            this.objectMapper = objectMapper;
            CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
            this.httpClient = HttpClient.newBuilder()
                    .cookieHandler(cookieManager)
                    .connectTimeout(Duration.ofSeconds(10))
                    .build();
        }

        void setAccessToken(String accessToken) {
            this.accessToken = accessToken;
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
            return sendJson("POST", path, body, idempotencyKey, includeXsrfHeader);
        }

        HttpResponse<String> put(String path, Object body, String idempotencyKey, boolean includeXsrfHeader) throws Exception {
            return sendJson("PUT", path, body, idempotencyKey, includeXsrfHeader);
        }

        private HttpResponse<String> sendJson(
                String method,
                String path,
                Object body,
                String idempotencyKey,
                boolean includeXsrfHeader
        ) throws Exception {
            String payload = objectMapper.writeValueAsString(body);
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + path))
                    .header("Origin", FRONTEND_ORIGIN)
                    .header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(payload));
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

