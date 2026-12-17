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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * PostgreSQL + Live HTTP Integration Tests for Batch, Expiry, Serial, and Combined-Tracked Return Inspections.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(TestAuthNotificationConfig.class)
@TestPropertySource(properties = {
        "app.security.cookie.secure=false",
        "app.security.rate-limit.enabled=false"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase156TrackedReturnsIT {

    private static final String STRONG_PASS = "TrackedRetPass!2026";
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

    private String s;
    private UUID companyAId;
    private UUID companyBId;
    private UUID warehouseA1Id;
    private UUID warehouseA2Id;
    private UUID categoryAId;
    private UUID uomAId;
    private UUID customerAId;

    private String ownerAEmail;
    private String wh1StaffEmail;
    private String wh2StaffEmail;
    private String ownerBEmail;

    private record OrderAndReturnContext(
            UUID orderId,
            UUID orderItemId,
            UUID returnId,
            UUID returnItemId
    ) {
    }

    @BeforeAll
    void setUp() throws Exception {
        s = UUID.randomUUID().toString().substring(0, 8);
        UUID roleOwnerId = roleId("COMPANY_OWNER");
        UUID roleWarehouseStaffId = roleId("WAREHOUSE_STAFF");

        String superEmail = "tr-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Tracked Returns Super", superEmail, STRONG_PASS);
        BrowserHttpSession superClient = newSession();
        loginEmployee(superClient, superEmail, null);

        companyAId = createCompany(superClient, "TRA-" + s, "Tracked Returns Co A");
        companyBId = createCompany(superClient, "TRB-" + s, "Tracked Returns Co B");

        ownerAEmail = "tr-owner-a-" + s + "@acme.et";
        wh1StaffEmail = "tr-wh1-" + s + "@acme.et";
        wh2StaffEmail = "tr-wh2-" + s + "@acme.et";
        ownerBEmail = "tr-owner-b-" + s + "@blue.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, roleOwnerId);
        UUID wh1Membership = provisionUserWithMembership(companyAId, "WH1 Staff", wh1StaffEmail, roleWarehouseStaffId);
        UUID wh2Membership = provisionUserWithMembership(companyAId, "WH2 Staff", wh2StaffEmail, roleWarehouseStaffId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, roleOwnerId);

        BrowserHttpSession ownerA = newSession();
        loginEmployee(ownerA, ownerAEmail, companyAId);

        UUID branchA1Id = createBranch(ownerA, "TRBA1-" + s, "Addis Branch");
        warehouseA1Id = createWarehouse(ownerA, branchA1Id, "TRW1-" + s, "Main Warehouse");
        warehouseA2Id = createWarehouse(ownerA, branchA1Id, "TRW2-" + s, "Secondary Warehouse");
        assignWarehouse(ownerA, wh1Membership, warehouseA1Id);
        assignWarehouse(ownerA, wh2Membership, warehouseA2Id);

        categoryAId = createCategory(ownerA, "Cat-" + s);
        uomAId = createUom(ownerA, "Each-" + s, "EA-" + s);
        customerAId = createCustomer(ownerA, "Tracked Return Buyer " + s);
    }

    @Test
    void quantityTrackedReturn_enforcesScopeCrossCompanyRestockBucketsAndFifoCost() throws Exception {
        BrowserHttpSession ownerA = loggedInSession(ownerAEmail, companyAId);
        BrowserHttpSession wh1Staff = loggedInSession(wh1StaffEmail, companyAId);
        BrowserHttpSession wh2Staff = loggedInSession(wh2StaffEmail, companyAId);
        BrowserHttpSession ownerB = loggedInSession(ownerBEmail, companyBId);

        UUID variantId = createVariant(ownerA, "STD-" + s, new BigDecimal("500.00"), false, false, false);

        // Two FIFO layers: 2 @ 100.00 + 2 @ 160.00 -> dispatching 3 yields avg unit cost 120.00
        receiveStock(ownerA, variantId, warehouseA1Id, new BigDecimal("2"), new BigDecimal("100.00"), null, null, null, null);
        receiveStock(ownerA, variantId, warehouseA1Id, new BigDecimal("2"), new BigDecimal("160.00"), null, null, null, null);

        OrderAndReturnContext ctx = sellDispatchAndCreateApprovedReturn(
                ownerA, variantId, warehouseA1Id, new BigDecimal("3"), new BigDecimal("500.00"),
                new BigDecimal("3"), null, null, "STD-" + s
        );

        // Unauthorized warehouse scope rejected (WH2 staff cannot inspect WH1 return)
        HttpResponse<String> wrongWh = wh2Staff.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK"
                ))
        ), idem(), true);
        assertThat(wrongWh.statusCode()).isEqualTo(403);
        assertThat(errorCode(wrongWh)).isEqualTo("LOCATION_ACCESS_DENIED");

        // Cross-company rejection (Company B owner cannot inspect Company A return)
        HttpResponse<String> crossCompany = ownerB.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK"
                ))
        ), idem(), true);
        assertThat(crossCompany.statusCode()).isIn(403, 404);

        // WH1 staff inspects with all buckets: 1 restocked, 1 damaged, 1 quarantined
        HttpResponse<String> inspectOk = wh1Staff.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("1"),
                        "damagedQuantity", new BigDecimal("1"),
                        "quarantinedQuantity", new BigDecimal("1"),
                        "rejectedQuantity", BigDecimal.ZERO,
                        "disposition", "MIXED",
                        "inspectionNotes", "1 resaleable, 1 damaged, 1 quarantined"
                ))
        ), idem(), true);
        assertThat(inspectOk.statusCode()).isEqualTo(200);
        // Redacted costing for WH1 staff (lacks INVENTORY_COST_VIEW)
        JsonNode returnedItem = readJson(inspectOk).get("data").get("items").get(0);
        assertThat(!returnedItem.has("originalUnitCost") || returnedItem.get("originalUnitCost").isNull()).isTrue();

        // Only resaleable quantity increases available stock (1 leftover + 1 restocked = 2)
        JsonNode avail = readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId, true))
                .get("data");
        assertThat(avail.get("availableQuantity").decimalValue()).isEqualByComparingTo("2");
        assertThat(avail.get("damagedQuantity").decimalValue()).isEqualByComparingTo("1");
        assertThat(avail.get("quarantinedQuantity").decimalValue()).isEqualByComparingTo("1");

        // Verify single RETURN_RECEIPT movement & FIFO layer preserves 120.00 original unit cost
        JsonNode movements = readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/movements?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId
                        + "&movementType=RETURN_RECEIPT", true)).get("data").get("items");
        assertThat(movements).hasSize(1);
        assertThat(movements.get(0).get("unitCost").decimalValue()).isEqualByComparingTo("120.00");

        assertFifoReturnLayer(variantId, new BigDecimal("3"), new BigDecimal("120.00"));
    }

    @Test
    void batchAndExpiryTrackedReturn_validatesBatchDatesMismatchReusesBatchAndCreatesOnlyResaleableFifo() throws Exception {
        BrowserHttpSession ownerA = loggedInSession(ownerAEmail, companyAId);
        UUID batchExpiryVariantId = createVariant(ownerA, "BEXP-" + s, new BigDecimal("400.00"), false, true, true);
        LocalDate mfg = LocalDate.now().minusMonths(2);
        LocalDate exp = LocalDate.now().plusYears(1);
        String lot = "LOT-BE-" + s;

        receiveStock(ownerA, batchExpiryVariantId, warehouseA1Id, new BigDecimal("5"), new BigDecimal("240.00"),
                lot, mfg, exp, null);

        OrderAndReturnContext ctx = sellDispatchAndCreateApprovedReturn(
                ownerA, batchExpiryVariantId, warehouseA1Id, new BigDecimal("3"), new BigDecimal("400.00"),
                new BigDecimal("3"), lot, null, "BE-" + s
        );

        // Missing batch -> 422 BATCH_NUMBER_REQUIRED
        HttpResponse<String> missingBatch = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK",
                        "expiryDate", exp.toString()
                ))
        ), idem(), true);
        assertThat(missingBatch.statusCode()).isEqualTo(422);
        assertThat(errorCode(missingBatch)).isEqualTo("BATCH_NUMBER_REQUIRED");

        // Missing expiry -> 422 EXPIRY_DATE_REQUIRED
        HttpResponse<String> missingExpiry = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK",
                        "batchNumber", lot
                ))
        ), idem(), true);
        assertThat(missingExpiry.statusCode()).isEqualTo(422);
        assertThat(errorCode(missingExpiry)).isEqualTo("EXPIRY_DATE_REQUIRED");

        // Invalid manufacture/expiry dates -> 422 INVALID_BATCH_DATES
        HttpResponse<String> invalidDates = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK",
                        "batchNumber", lot,
                        "manufactureDate", exp.toString(),
                        "expiryDate", mfg.toString()
                ))
        ), idem(), true);
        assertThat(invalidDates.statusCode()).isEqualTo(422);
        assertThat(errorCode(invalidDates)).isEqualTo("INVALID_BATCH_DATES");

        // Expired stock receipt -> 422 EXPIRED_STOCK_RECEIPT
        HttpResponse<String> expired = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK",
                        "batchNumber", lot,
                        "expiryDate", LocalDate.now().minusDays(2).toString()
                ))
        ), idem(), true);
        assertThat(expired.statusCode()).isEqualTo(422);
        assertThat(errorCode(expired)).isEqualTo("EXPIRED_STOCK_RECEIPT");

        // Different expiry for existing batch -> 422 BATCH_EXPIRY_MISMATCH
        HttpResponse<String> expiryMismatch = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK",
                        "batchNumber", lot,
                        "manufactureDate", mfg.toString(),
                        "expiryDate", exp.plusDays(15).toString()
                ))
        ), idem(), true);
        assertThat(expiryMismatch.statusCode()).isEqualTo(422);
        assertThat(errorCode(expiryMismatch)).isEqualTo("BATCH_EXPIRY_MISMATCH");

        // Unexpected serials on non-serial variant -> 422 SERIAL_TRACKING_NOT_ENABLED
        HttpResponse<String> unexpectedSerials = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK",
                        "batchNumber", lot,
                        "manufactureDate", mfg.toString(),
                        "expiryDate", exp.toString(),
                        "restockedSerialNumbers", List.of("X1", "X2", "X3")
                ))
        ), idem(), true);
        assertThat(unexpectedSerials.statusCode()).isEqualTo(422);
        assertThat(errorCode(unexpectedSerials)).isEqualTo("SERIAL_TRACKING_NOT_ENABLED");

        // Valid mixed inspection: 1 restocked, 1 damaged, 1 quarantined
        HttpResponse<String> validInspect = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("1"),
                        "damagedQuantity", new BigDecimal("1"),
                        "quarantinedQuantity", new BigDecimal("1"),
                        "disposition", "MIXED",
                        "batchNumber", lot,
                        "manufactureDate", mfg.toString(),
                        "expiryDate", exp.toString()
                ))
        ), idem(), true);
        assertThat(validInspect.statusCode()).isEqualTo(200);

        JsonNode avail = readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + batchExpiryVariantId, true))
                .get("data");
        assertThat(avail.get("availableQuantity").decimalValue()).isEqualByComparingTo("3");
        assertThat(avail.get("damagedQuantity").decimalValue()).isEqualByComparingTo("1");
        assertThat(avail.get("quarantinedQuantity").decimalValue()).isEqualByComparingTo("1");

        JsonNode batches = readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/batches?warehouseId=" + warehouseA1Id + "&productVariantId=" + batchExpiryVariantId, true))
                .get("data").get("items");
        assertThat(batches).hasSize(1);
        assertThat(batches.get(0).get("batchNumber").asString()).isEqualTo(lot);
        assertThat(batches.get(0).get("manufactureDate").asString()).isEqualTo(mfg.toString());
        assertThat(batches.get(0).get("expiryDate").asString()).isEqualTo(exp.toString());

        assertFifoReturnLayer(batchExpiryVariantId, new BigDecimal("3"), new BigDecimal("240.00"));

        // Batch-only tracking (expiryTrackingEnabled=false) creates new return batch cleanly
        UUID batchOnlyVariantId = createVariant(ownerA, "BONLY-" + s, new BigDecimal("300.00"), false, true, false);
        receiveStock(ownerA, batchOnlyVariantId, warehouseA1Id, new BigDecimal("2"), new BigDecimal("150.00"),
                "LOT-BO-ORIG-" + s, null, null, null);
        OrderAndReturnContext batchOnlyCtx = sellDispatchAndCreateApprovedReturn(
                ownerA, batchOnlyVariantId, warehouseA1Id, new BigDecimal("2"), new BigDecimal("300.00"),
                new BigDecimal("1"), "LOT-BO-ORIG-" + s, null, "BONLY-" + s
        );
        HttpResponse<String> batchOnlyOk = ownerA.post(ApiPaths.RETURNS_BASE + "/" + batchOnlyCtx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", batchOnlyCtx.returnItemId(),
                        "receivedQuantity", new BigDecimal("1"),
                        "restockedQuantity", new BigDecimal("1"),
                        "disposition", "RESTOCK",
                        "batchNumber", "RET-BO-" + s
                ))
        ), idem(), true);
        assertThat(batchOnlyOk.statusCode()).isEqualTo(200);
        assertFifoReturnLayer(batchOnlyVariantId, new BigDecimal("1"), new BigDecimal("150.00"));
    }

    @Test
    void serialTrackedReturn_enforcesSerialValidationReadmitsDispatchedAndAllowsRedispach() throws Exception {
        BrowserHttpSession ownerA = loggedInSession(ownerAEmail, companyAId);
        UUID serialVariantId = createVariant(ownerA, "SER-" + s, new BigDecimal("600.00"), true, false, false);

        String sn1 = "SN-" + s + "-01";
        String sn2 = "SN-" + s + "-02";
        String sn3 = "SN-" + s + "-03";
        String sn4InStock = "SN-" + s + "-04";

        receiveStock(ownerA, serialVariantId, warehouseA1Id, new BigDecimal("4"), new BigDecimal("450.00"),
                null, null, null, List.of(sn1, sn2, sn3, sn4InStock));

        // Dispatch sn1, sn2, sn3 (sn4InStock stays AVAILABLE)
        OrderAndReturnContext ctx = sellDispatchAndCreateApprovedReturn(
                ownerA, serialVariantId, warehouseA1Id, new BigDecimal("3"), new BigDecimal("600.00"),
                new BigDecimal("3"), null, List.of(sn1, sn2, sn3), "SER-" + s
        );

        // Missing serials -> 422 SERIAL_NUMBERS_REQUIRED
        HttpResponse<String> missingSerials = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("3"),
                        "disposition", "RESTOCK"
                ))
        ), idem(), true);
        assertThat(missingSerials.statusCode()).isEqualTo(422);
        assertThat(errorCode(missingSerials)).isEqualTo("SERIAL_NUMBERS_REQUIRED");

        // Serial quantity mismatch -> 422 SERIAL_COUNT_MISMATCH
        HttpResponse<String> countMismatch = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("2"),
                        "damagedQuantity", new BigDecimal("1"),
                        "disposition", "MIXED",
                        "restockedSerialNumbers", List.of(sn1),
                        "damagedSerialNumbers", List.of(sn2)
                ))
        ), idem(), true);
        assertThat(countMismatch.statusCode()).isEqualTo(422);
        assertThat(errorCode(countMismatch)).isEqualTo("SERIAL_COUNT_MISMATCH");

        // Duplicate serial inside request -> 422
        HttpResponse<String> dupInReq = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("2"),
                        "damagedQuantity", new BigDecimal("1"),
                        "disposition", "MIXED",
                        "restockedSerialNumbers", List.of(sn1, sn2),
                        "damagedSerialNumbers", List.of(sn1)
                ))
        ), idem(), true);
        assertThat(dupInReq.statusCode()).isEqualTo(422);

        // In-stock AVAILABLE serial cannot be re-admitted as a return -> 409 DUPLICATE_SERIAL_NUMBER
        HttpResponse<String> dupInStock = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("1"),
                        "damagedQuantity", new BigDecimal("1"),
                        "quarantinedQuantity", new BigDecimal("1"),
                        "disposition", "MIXED",
                        "restockedSerialNumbers", List.of(sn4InStock),
                        "damagedSerialNumbers", List.of(sn2),
                        "quarantinedSerialNumbers", List.of(sn3)
                ))
        ), idem(), true);
        assertThat(dupInStock.statusCode()).isEqualTo(409);
        assertThat(errorCode(dupInStock)).isEqualTo("DUPLICATE_SERIAL_NUMBER");

        // Valid mixed return: sn1 -> AVAILABLE, sn2 -> DAMAGED, sn3 -> QUARANTINED
        HttpResponse<String> validSerialReturn = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ctx.returnItemId(),
                        "receivedQuantity", new BigDecimal("3"),
                        "restockedQuantity", new BigDecimal("1"),
                        "damagedQuantity", new BigDecimal("1"),
                        "quarantinedQuantity", new BigDecimal("1"),
                        "disposition", "MIXED",
                        "restockedSerialNumbers", List.of(sn1),
                        "damagedSerialNumbers", List.of(sn2),
                        "quarantinedSerialNumbers", List.of(sn3)
                ))
        ), idem(), true);
        assertThat(validSerialReturn.statusCode()).isEqualTo(200);

        Map<String, String> statusBySerial = fetchSerialStatuses(ownerA, serialVariantId);
        assertThat(statusBySerial).containsEntry(sn1, "AVAILABLE");
        assertThat(statusBySerial).containsEntry(sn2, "DAMAGED");
        assertThat(statusBySerial).containsEntry(sn3, "QUARANTINED");
        assertThat(statusBySerial).containsEntry(sn4InStock, "AVAILABLE");

        JsonNode avail = readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + serialVariantId, true))
                .get("data");
        assertThat(avail.get("availableQuantity").decimalValue()).isEqualByComparingTo("2");
        assertThat(avail.get("damagedQuantity").decimalValue()).isEqualByComparingTo("1");
        assertThat(avail.get("quarantinedQuantity").decimalValue()).isEqualByComparingTo("1");

        assertFifoReturnLayer(serialVariantId, new BigDecimal("3"), new BigDecimal("450.00"));

        // Returned AVAILABLE serial (sn1) + original AVAILABLE serial (sn4InStock) can be reserved, picked, and dispatched again cleanly
        sellAndDispatch(ownerA, serialVariantId, warehouseA1Id, new BigDecimal("2"), new BigDecimal("600.00"),
                null, List.of(sn4InStock, sn1), "SER-RE-" + s);
        Map<String, String> afterRedispatch = fetchSerialStatuses(ownerA, serialVariantId);
        assertThat(afterRedispatch).containsEntry(sn1, "DISPATCHED");
        assertThat(afterRedispatch).containsEntry(sn4InStock, "DISPATCHED");
    }

    @Test
    void combinedBatchExpirySerialReturn_andDamagedOrQuarantinedOnlyReturn_preserveAllTrackingAndCosts() throws Exception {
        BrowserHttpSession ownerA = loggedInSession(ownerAEmail, companyAId);
        UUID combinedVariantId = createVariant(ownerA, "COMB-" + s, new BigDecimal("700.00"), true, true, true);
        LocalDate mfg = LocalDate.now().minusMonths(1);
        LocalDate exp = LocalDate.now().plusYears(2);
        String lot = "LOT-COMB-" + s;
        String csn1 = "CSN-" + s + "-1";
        String csn2 = "CSN-" + s + "-2";
        String csn3 = "CSN-" + s + "-3";

        receiveStock(ownerA, combinedVariantId, warehouseA1Id, new BigDecimal("3"), new BigDecimal("320.00"),
                lot, mfg, exp, List.of(csn1, csn2, csn3));

        OrderAndReturnContext ctx = sellDispatchAndCreateApprovedReturn(
                ownerA, combinedVariantId, warehouseA1Id, new BigDecimal("3"), new BigDecimal("700.00"),
                new BigDecimal("2"), lot, List.of(csn1, csn2, csn3), "COMB-" + s
        );

        HttpResponse<String> combinedInspect = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ctx.returnId() + "/inspect", Map.of(
                "items", List.of(Map.ofEntries(
                        Map.entry("returnItemId", ctx.returnItemId()),
                        Map.entry("receivedQuantity", new BigDecimal("2")),
                        Map.entry("restockedQuantity", new BigDecimal("1")),
                        Map.entry("damagedQuantity", BigDecimal.ZERO),
                        Map.entry("quarantinedQuantity", new BigDecimal("1")),
                        Map.entry("disposition", "MIXED"),
                        Map.entry("batchNumber", lot),
                        Map.entry("manufactureDate", mfg.toString()),
                        Map.entry("expiryDate", exp.toString()),
                        Map.entry("restockedSerialNumbers", List.of(csn1)),
                        Map.entry("quarantinedSerialNumbers", List.of(csn2))
                ))
        ), idem(), true);
        assertThat(combinedInspect.statusCode()).isEqualTo(200);

        Map<String, String> serialStatuses = fetchSerialStatuses(ownerA, combinedVariantId);
        assertThat(serialStatuses).containsEntry(csn1, "AVAILABLE");
        assertThat(serialStatuses).containsEntry(csn2, "QUARANTINED");
        assertThat(serialStatuses).containsEntry(csn3, "DISPATCHED");

        JsonNode batches = readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/batches?warehouseId=" + warehouseA1Id + "&productVariantId=" + combinedVariantId, true))
                .get("data").get("items");
        assertThat(batches).hasSize(1);
        assertThat(batches.get(0).get("availableQuantity").decimalValue()).isEqualByComparingTo("1");
        assertThat(batches.get(0).get("quarantinedQuantity").decimalValue()).isEqualByComparingTo("1");
        assertThat(batches.get(0).get("expiryDate").asString()).isEqualTo(exp.toString());

        assertFifoReturnLayer(combinedVariantId, new BigDecimal("2"), new BigDecimal("320.00"));

        // Second return on remaining dispatched serial (csn3) as DAMAGED ONLY -> no available increase, no RETURN_RESTOCK layer added
        HttpResponse<String> ret2Create = ownerA.post(ApiPaths.RETURNS_BASE, Map.of(
                "returnNumber", "RET-DMG-" + s,
                "salesOrderId", ctx.orderId(),
                "returnReason", "Arrived damaged",
                "items", List.of(Map.of(
                        "salesOrderItemId", ctx.orderItemId(),
                        "quantity", new BigDecimal("1"),
                        "returnCondition", "DAMAGED"
                ))
        ), idem(), true);
        assertThat(ret2Create.statusCode()).isEqualTo(201);
        UUID ret2Id = UUID.fromString(readJson(ret2Create).get("data").get("returnRequest").get("id").asString());
        UUID ret2ItemId = UUID.fromString(readJson(ret2Create).get("data").get("items").get(0).get("id").asString());
        assertThat(ownerA.post(ApiPaths.RETURNS_BASE + "/" + ret2Id + "/approve", Map.of(), idem(), true).statusCode()).isEqualTo(200);

        HttpResponse<String> damagedOnlyInspect = ownerA.post(ApiPaths.RETURNS_BASE + "/" + ret2Id + "/inspect", Map.of(
                "items", List.of(Map.of(
                        "returnItemId", ret2ItemId,
                        "receivedQuantity", new BigDecimal("1"),
                        "restockedQuantity", BigDecimal.ZERO,
                        "damagedQuantity", new BigDecimal("1"),
                        "disposition", "DAMAGED",
                        "batchNumber", lot,
                        "manufactureDate", mfg.toString(),
                        "expiryDate", exp.toString(),
                        "damagedSerialNumbers", List.of(csn3)
                ))
        ), idem(), true);
        assertThat(damagedOnlyInspect.statusCode()).isEqualTo(200);
        assertThat(fetchSerialStatuses(ownerA, combinedVariantId)).containsEntry(csn3, "DAMAGED");

        JsonNode finalAvail = readJson(ownerA.get(
                ApiPaths.INVENTORY_BASE + "/availability?warehouseId=" + warehouseA1Id + "&productVariantId=" + combinedVariantId, true))
                .get("data");
        assertThat(finalAvail.get("availableQuantity").decimalValue()).isEqualByComparingTo("1");
        assertThat(finalAvail.get("damagedQuantity").decimalValue()).isEqualByComparingTo("1");
        assertThat(finalAvail.get("quarantinedQuantity").decimalValue()).isEqualByComparingTo("1");
    }

    private void assertFifoReturnLayer(UUID variantId, BigDecimal expectedRemaining, BigDecimal expectedUnitCost) {
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT remaining_quantity, unit_cost FROM fifo_cost_layers " +
                            "WHERE company_id = ? AND product_variant_id = ? AND source_type = 'RETURN_RESTOCK'",
                    companyAId, variantId
            );
            assertThat(rows).hasSize(1);
            assertThat((BigDecimal) rows.getFirst().get("remaining_quantity")).isEqualByComparingTo(expectedRemaining);
            assertThat((BigDecimal) rows.getFirst().get("unit_cost")).isEqualByComparingTo(expectedUnitCost);
        });
    }

    private Map<String, String> fetchSerialStatuses(BrowserHttpSession client, UUID variantId) throws Exception {
        JsonNode items = readJson(client.get(
                ApiPaths.INVENTORY_BASE + "/serials?warehouseId=" + warehouseA1Id + "&productVariantId=" + variantId + "&size=50",
                true)).get("data").get("items");
        Map<String, String> map = new HashMap<>();
        for (JsonNode node : items) {
            map.put(node.get("serialNumber").asString(), node.get("status").asString());
        }
        return map;
    }

    private OrderAndReturnContext sellDispatchAndCreateApprovedReturn(
            BrowserHttpSession ownerA,
            UUID variantId,
            UUID warehouseId,
            BigDecimal sellQty,
            BigDecimal sellingPrice,
            BigDecimal returnQty,
            String batchNumber,
            List<String> serialNumbers,
            String suffix
    ) throws Exception {
        Map<String, UUID> orderIds = sellAndDispatch(ownerA, variantId, warehouseId, sellQty, sellingPrice, batchNumber, serialNumbers, suffix);
        UUID orderId = orderIds.get("orderId");
        UUID orderItemId = orderIds.get("orderItemId");

        HttpResponse<String> retCreate = ownerA.post(ApiPaths.RETURNS_BASE, Map.of(
                "returnNumber", "RET-" + suffix,
                "salesOrderId", orderId,
                "returnReason", "Tracked return inspection test",
                "items", List.of(Map.of(
                        "salesOrderItemId", orderItemId,
                        "quantity", returnQty,
                        "returnCondition", "OTHER"
                ))
        ), idem(), true);
        assertThat(retCreate.statusCode()).isEqualTo(201);
        UUID returnId = UUID.fromString(readJson(retCreate).get("data").get("returnRequest").get("id").asString());
        UUID returnItemId = UUID.fromString(readJson(retCreate).get("data").get("items").get(0).get("id").asString());
        assertThat(ownerA.post(ApiPaths.RETURNS_BASE + "/" + returnId + "/approve", Map.of(), idem(), true).statusCode()).isEqualTo(200);
        return new OrderAndReturnContext(orderId, orderItemId, returnId, returnItemId);
    }

    private Map<String, UUID> sellAndDispatch(
            BrowserHttpSession ownerA,
            UUID variantId,
            UUID warehouseId,
            BigDecimal qty,
            BigDecimal sellingPrice,
            String batchNumber,
            List<String> serialNumbers,
            String suffix
    ) throws Exception {
        HttpResponse<String> ordRes = ownerA.post(ApiPaths.ORDERS_BASE, Map.of(
                "orderNumber", "SO-" + suffix,
                "orderSource", "INTERNAL_STAFF",
                "customerId", customerAId,
                "taxExempt", true,
                "items", List.of(Map.of(
                        "productVariantId", variantId,
                        "warehouseId", warehouseId,
                        "quantity", qty
                ))
        ), idem(), true);
        assertThat(ordRes.statusCode()).isEqualTo(201);
        UUID orderId = UUID.fromString(readJson(ordRes).get("data").get("id").asString());
        UUID orderItemId = UUID.fromString(readJson(ordRes).get("data").get("items").get(0).get("id").asString());
        assertThat(ownerA.post(ApiPaths.ORDERS_BASE + "/" + orderId + "/confirm", Map.of(), idem(), true).statusCode()).isEqualTo(200);

        BigDecimal total = sellingPrice.multiply(qty);
        HttpResponse<String> payRes = ownerA.post(ApiPaths.PAYMENTS_BASE, Map.of(
                "paymentNumber", "PAY-" + suffix,
                "customerId", customerAId,
                "paymentMethod", "CASH",
                "amount", total
        ), idem(), true);
        assertThat(payRes.statusCode()).isEqualTo(201);
        UUID paymentId = UUID.fromString(readJson(payRes).get("data").get("id").asString());
        assertThat(ownerA.post(ApiPaths.PAYMENTS_BASE + "/" + paymentId + "/allocations", Map.of(
                "allocations", List.of(Map.of("salesOrderId", orderId, "allocatedAmount", total))
        ), idem(), true).statusCode()).isEqualTo(200);

        HttpResponse<String> fulRes = ownerA.post(ApiPaths.FULFILLMENTS_BASE, Map.of(
                "salesOrderId", orderId,
                "warehouseId", warehouseId,
                "fulfillmentNumber", "FUL-" + suffix
        ), idem(), true);
        assertThat(fulRes.statusCode()).isEqualTo(201);
        UUID fulId = UUID.fromString(readJson(fulRes).get("data").get("fulfillment").get("id").asString());
        UUID pickItemId = UUID.fromString(readJson(fulRes).get("data").get("pickingTask").get("items").get(0).get("id").asString());
        assertThat(ownerA.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/start-picking", Map.of(), idem(), true).statusCode()).isEqualTo(200);

        Map<String, Object> pickItem = new HashMap<>();
        pickItem.put("pickingTaskItemId", pickItemId);
        pickItem.put("pickedQuantity", qty);
        if (batchNumber != null) {
            pickItem.put("pickedBatchNumber", batchNumber);
        }
        if (serialNumbers != null) {
            pickItem.put("pickedSerials", serialNumbers);
        }
        assertThat(ownerA.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/complete-picking", Map.of(
                "items", List.of(pickItem)
        ), idem(), true).statusCode()).isEqualTo(200);
        assertThat(ownerA.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/pack", Map.of("packageReference", "PKG-" + suffix), idem(), true).statusCode()).isEqualTo(200);
        assertThat(ownerA.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/prepare-dispatch", Map.of(), idem(), true).statusCode()).isEqualTo(200);
        assertThat(ownerA.post(ApiPaths.FULFILLMENTS_BASE + "/" + fulId + "/dispatch", Map.of("dispatchNumber", "DSP-" + suffix), idem(), true).statusCode()).isEqualTo(200);

        return Map.of("orderId", orderId, "orderItemId", orderItemId);
    }

    private void receiveStock(
            BrowserHttpSession client,
            UUID variantId,
            UUID warehouseId,
            BigDecimal quantity,
            BigDecimal unitCost,
            String batchNumber,
            LocalDate manufactureDate,
            LocalDate expiryDate,
            List<String> serialNumbers
    ) throws Exception {
        Map<String, Object> payload = new HashMap<>();
        payload.put("warehouseId", warehouseId);
        payload.put("productVariantId", variantId);
        payload.put("quantity", quantity);
        payload.put("unitCost", unitCost);
        if (batchNumber != null) {
            payload.put("batchNumber", batchNumber);
        }
        if (manufactureDate != null) {
            payload.put("manufactureDate", manufactureDate.toString());
        }
        if (expiryDate != null) {
            payload.put("expiryDate", expiryDate.toString());
        }
        if (serialNumbers != null) {
            payload.put("serialNumbers", serialNumbers);
        }
        HttpResponse<String> res = client.post(ApiPaths.INVENTORY_BASE + "/receipts", payload, idem(), true);
        assertThat(res.statusCode()).isEqualTo(201);
    }

    private UUID createVariant(
            BrowserHttpSession client,
            String sku,
            BigDecimal sellingPrice,
            boolean serialTracking,
            boolean batchTracking,
            boolean expiryTracking
    ) throws Exception {
        HttpResponse<String> prod = client.post(ApiPaths.PRODUCTS_BASE,
                Map.of("categoryId", categoryAId, "productName", "Product " + sku), null, true);
        assertThat(prod.statusCode()).isEqualTo(201);
        UUID productId = UUID.fromString(readJson(prod).get("data").get("id").asString());

        HttpResponse<String> variant = client.post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants", Map.of(
                "sku", sku,
                "variantName", sku + " Variant",
                "sellingPrice", sellingPrice,
                "unitOfMeasureId", uomAId,
                "trackingConfiguration", Map.of(
                        "quantityTrackingEnabled", true,
                        "serialTrackingEnabled", serialTracking,
                        "batchTrackingEnabled", batchTracking,
                        "expiryTrackingEnabled", expiryTracking
                )
        ), null, true);
        assertThat(variant.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(variant).get("data").get("id").asString());
    }

    private BrowserHttpSession loggedInSession(String email, UUID companyId) throws Exception {
        BrowserHttpSession session = newSession();
        loginEmployee(session, email, companyId);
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
        HttpResponse<String> res = superClient.post(ApiPaths.PLATFORM_BASE + "/companies",
                Map.of("companyCode", code, "companyName", name), null, false);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createBranch(BrowserHttpSession client, String code, String name) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.BRANCHES_BASE, Map.of("branchCode", code, "branchName", name), null, true);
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
                Map.of("membershipId", membershipId, "assignmentType", "WAREHOUSE", "warehouseId", warehouseId), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
    }

    private UUID createCategory(BrowserHttpSession client, String name) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.CATEGORIES_BASE, Map.of("categoryName", name), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createUom(BrowserHttpSession client, String name, String symbol) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.UNITS_OF_MEASURE_BASE, Map.of("unitName", name, "unitSymbol", symbol), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createCustomer(BrowserHttpSession client, String name) throws Exception {
        HttpResponse<String> res = client.post(ApiPaths.CUSTOMERS_BASE,
                Map.of("customerType", "BUSINESS", "customerName", name), null, true);
        assertThat(res.statusCode()).isEqualTo(201);
        return UUID.fromString(readJson(res).get("data").get("id").asString());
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

    private JsonNode readJson(HttpResponse<String> response) throws Exception {
        return objectMapper.readTree(response.body());
    }

    private String errorCode(HttpResponse<String> response) throws Exception {
        JsonNode root = readJson(response);
        JsonNode errors = root.get("errors");
        if (errors != null && errors.isArray() && !errors.isEmpty()) {
            return errors.get(0).get("code").asString();
        }
        return root.has("errorCode") ? root.get("errorCode").asString() : "";
    }

    private String idem() {
        return "tr-" + UUID.randomUUID();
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
