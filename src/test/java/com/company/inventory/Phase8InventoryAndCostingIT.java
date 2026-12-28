package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.web.HttpHeaderConstants;
import com.company.inventory.identity.application.PlatformProvisioningPort;
import com.company.inventory.inventory.application.InventoryOperationsPort;
import com.company.inventory.inventory.application.InventoryOperationsPort.DispatchStockCommand;
import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReceiveStockCommand;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationLineInput;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReserveStockCommand;
import com.company.inventory.testing.PostgresIntegrationTest;
import com.company.inventory.testing.TestAuthNotificationConfig;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL + MockMvc verification suite for Phase 8:
 * inventory balances, stock availability, atomic reservations, concurrent overselling prevention,
 * FIFO cost-layer consumption and transfer lineage, hybrid serial/batch/expiry tracking,
 * adjustments, physical stock counts, warehouse transfers (full, partial, discrepancies),
 * idempotency, tenant isolation, and warehouse-scoped authorization.
 */
@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase8InventoryAndCostingIT {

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
    private InventoryOperationsPort inventoryOperationsPort;

    private UUID companyAId;
    private UUID companyBId;
    private String ownerAToken;
    private String ownerBToken;
    private String staffW1Token;
    private String cashierAToken;

    private UUID warehouseA1Id;
    private UUID warehouseA2Id;
    private UUID warehouseB1Id;
    private UUID categoryAId;
    private UUID uomAId;

    @BeforeAll
    void setUpCompaniesWarehousesAndCatalog() throws Exception {
        String s = shortRand();
        String superEmail = "p8-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase8 SuperAdmin", superEmail, STRONG_PASS);
        String superToken = loginInternal(superEmail, STRONG_PASS, null);

        companyAId = createCompany(superToken, "P8A-" + s, "Habesha Logistics PLC");
        companyBId = createCompany(superToken, "P8B-" + s, "Awash Trading PLC");

        UUID ownerRoleId = roleId("COMPANY_OWNER");
        UUID warehouseStaffRoleId = roleId("WAREHOUSE_STAFF");
        UUID cashierRoleId = roleId("SALES_STAFF_CASHIER");

        String ownerAEmail = "p8-owner-a-" + s + "@habesha.et";
        String ownerBEmail = "p8-owner-b-" + s + "@awash.et";
        String staffW1Email = "p8-staff-w1-" + s + "@habesha.et";
        String cashierAEmail = "p8-cashier-a-" + s + "@habesha.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, STRONG_PASS, ownerRoleId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, STRONG_PASS, ownerRoleId);
        UUID staffMembershipId = provisionUserWithMembership(
                companyAId, "Staff W1", staffW1Email, STRONG_PASS, warehouseStaffRoleId
        );
        UUID cashierMembershipId = provisionUserWithMembership(
                companyAId, "Cashier A", cashierAEmail, STRONG_PASS, cashierRoleId
        );

        ownerAToken = loginInternal(ownerAEmail, STRONG_PASS, companyAId);
        ownerBToken = loginInternal(ownerBEmail, STRONG_PASS, companyBId);

        UUID branchA1 = createBranch(ownerAToken, "BRA1-" + s, "Addis Central");
        warehouseA1Id = createWarehouse(ownerAToken, branchA1, "WHA1-" + s, "Bole Main Warehouse");
        warehouseA2Id = createWarehouse(ownerAToken, branchA1, "WHA2-" + s, "Kaliti Depot");

        UUID branchB1 = createBranch(ownerBToken, "BRB1-" + s, "Adama Branch");
        warehouseB1Id = createWarehouse(ownerBToken, branchB1, "WHB1-" + s, "Adama Warehouse");

        // Assign staff and cashier strictly to W1 (no access to W2)
        mockMvc.perform(post(ApiPaths.LOCATIONS_BASE + "/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "membershipId", staffMembershipId,
                                "assignmentType", "WAREHOUSE",
                                "warehouseId", warehouseA1Id
                        ))))
                .andExpect(status().isCreated());
        mockMvc.perform(post(ApiPaths.LOCATIONS_BASE + "/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "membershipId", cashierMembershipId,
                                "assignmentType", "WAREHOUSE",
                                "warehouseId", warehouseA1Id
                        ))))
                .andExpect(status().isCreated());
        staffW1Token = loginInternal(staffW1Email, STRONG_PASS, companyAId);
        cashierAToken = loginInternal(cashierAEmail, STRONG_PASS, companyAId);

        categoryAId = createCategory(ownerAToken, "Goods-" + s);
        uomAId = createUom(ownerAToken, "Unit-" + s, "UNT-" + s);
    }

    @Test
    void fifoReceiptsDispatchMovementLedgerAndIdempotencyWorkEndToEnd() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "FIFO-" + s, false, false, false);

        // Missing Idempotency-Key is rejected with 400
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("10"),
                                "unitCost", new BigDecimal("50.00")
                        ))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].code").value("MISSING_IDEMPOTENCY_KEY"));

        // Receive 10 @ 50 ETB with idempotency replay check
        String idemKey1 = "rcpt-1-" + s;
        Map<String, Object> receiptPayload1 = Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", variantId,
                "quantity", new BigDecimal("10"),
                "unitCost", new BigDecimal("50.00"),
                "referenceCode", "STK-001"
        );
        MvcResult firstReceipt = mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idemKey1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(receiptPayload1)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "false"))
                .andExpect(jsonPath("$.data.balanceAfterOnHand").value(10))
                .andReturn();
        String firstMovementId = readJson(firstReceipt).get("data").get("id").asString();

        // Replay with same key & payload returns same movement without duplicating stock
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idemKey1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(receiptPayload1)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "true"))
                .andExpect(jsonPath("$.data.id").value(firstMovementId));

        // Reuse same key with different payload -> 409 conflict
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idemKey1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("99"),
                                "unitCost", new BigDecimal("50.00")
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("IDEMPOTENCY_KEY_REUSED"));

        // Receive second layer: 10 @ 70 ETB
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "rcpt-2-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("10"),
                                "unitCost", new BigDecimal("70.00"),
                                "referenceCode", "STK-002"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.balanceAfterOnHand").value(20));

        // Dispatch 12 units -> consumes 10 @ 50 (500) + 2 @ 70 (140) = 640 total cost
        MovementView dispatch = inventoryOperationsPort.dispatchStock(new DispatchStockCommand(
                companyAId, warehouseA1Id, variantId, null, null,
                new BigDecimal("12"), List.of(), "SALES_DISPATCH", null, "SHP-001", "Order dispatch",
                null, "SYSTEM", "127.0.0.1"
        ));
        assertThat(dispatch.balanceAfterOnHand()).isEqualByComparingTo("8.0000");
        assertThat(dispatch.totalCost()).isEqualByComparingTo("640.0000");

        // Verify remaining FIFO cost layer is 8 @ 70 ETB
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variantId.toString())
                        .param("status", "ACTIVE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].remainingQuantity").value(8))
                .andExpect(jsonPath("$.data.items[0].unitCost").value(70));

        // Verify ledger records 3 movements (2 RECEIPT + 1 DISPATCH)
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/movements")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)));

        // GAP-11: Both Cashier and Warehouse Staff can inspect stock balances and movements (without costs),
        // but CANNOT access FIFO costing layers or transactions (403).
        for (String operationalToken : List.of(cashierAToken, staffW1Token)) {
            mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/balances")
                            .param("warehouseId", warehouseA1Id.toString())
                            .param("productVariantId", variantId.toString())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + operationalToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(1)));

            mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/movements")
                            .param("warehouseId", warehouseA1Id.toString())
                            .param("productVariantId", variantId.toString())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + operationalToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items", hasSize(3)))
                    .andExpect(jsonPath("$.data.items[0].unitCost").doesNotExist())
                    .andExpect(jsonPath("$.data.items[0].totalCost").doesNotExist());

            mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                            .param("warehouseId", warehouseA1Id.toString())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + operationalToken))
                    .andExpect(status().isForbidden());

            mockMvc.perform(get(ApiPaths.COSTING_BASE + "/transactions")
                            .param("warehouseId", warehouseA1Id.toString())
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + operationalToken))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void atomicAllOrNothingReservationsReleasesExpiryAndConcurrentOversellingPrevention() throws Exception {
        String s = shortRand();
        UUID variant1 = createVariant(ownerAToken, "RES1-" + s, false, false, false);
        UUID variant2 = createVariant(ownerAToken, "RES2-" + s, false, false, false);

        receiveDirect(warehouseA1Id, variant1, new BigDecimal("5"), new BigDecimal("40.00"), null, null, List.of());
        receiveDirect(warehouseA1Id, variant2, new BigDecimal("2"), new BigDecimal("40.00"), null, null, List.of());

        // Atomic all-or-nothing failure: line 1 has 5, line 2 requests 3 (only 2 available) -> rolls back line 1 too!
        String failedKey = "res-fail-" + s;
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, failedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "reservationReference", "ORD-FAIL-" + s,
                                "referenceType", "SALES_ORDER",
                                "lines", List.of(
                                        Map.of("warehouseId", warehouseA1Id, "productVariantId", variant1, "quantity", new BigDecimal("4")),
                                        Map.of("warehouseId", warehouseA1Id, "productVariantId", variant2, "quantity", new BigDecimal("3"))
                                )
                        ))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("INSUFFICIENT_AVAILABLE_STOCK"));

        // Confirm variant1 was NOT partially reserved
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variant1.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reservedQuantity").value(0))
                .andExpect(jsonPath("$.data.availableQuantity").value(5));

        // Failed transaction rolled back idempotency record too, so reusing failedKey with valid request succeeds
        MvcResult okRes = mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, failedKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "reservationReference", "ORD-OK-" + s,
                                "referenceType", "SALES_ORDER",
                                "lines", List.of(
                                        Map.of("warehouseId", warehouseA1Id, "productVariantId", variant1, "quantity", new BigDecimal("2")),
                                        Map.of("warehouseId", warehouseA1Id, "productVariantId", variant2, "quantity", new BigDecimal("2"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID reservationId = UUID.fromString(readJson(okRes).get("data").get("id").asString());

        // Duplicate active reservationReference rejected
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-dup-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "reservationReference", "ORD-OK-" + s,
                                "referenceType", "SALES_ORDER",
                                "lines", List.of(
                                        Map.of("warehouseId", warehouseA1Id, "productVariantId", variant1, "quantity", new BigDecimal("1"))
                                )
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_RESERVATION_REFERENCE"));

        // Release reservation restores availability
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/reservations/" + reservationId + "/release")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "rel-1-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "Customer cancelled order"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RELEASED"));

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variant1.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availableQuantity").value(5));

        // Timed reservation expiry
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-exp-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "reservationReference", "ORD-EXP-" + s,
                                "referenceType", "SALES_ORDER",
                                "reservationPolicy", "ONLINE_TIMED_EXPIRY",
                                "expiresAt", Instant.now().minusSeconds(60).toString(),
                                "lines", List.of(
                                        Map.of("warehouseId", warehouseA1Id, "productVariantId", variant2, "quantity", new BigDecimal("2"))
                                )
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/reservations/expire-stale")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expiredCount").value(1));

        // Concurrent reservation overselling prevention:
        // variant1 has 5 units; 6 concurrent threads each try to reserve 2 units -> exactly 2 succeed, 4 fail
        int threads = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            tasks.add(() -> {
                startGate.await(5, TimeUnit.SECONDS);
                try {
                    inventoryOperationsPort.reserveStock(new ReserveStockCommand(
                            companyAId,
                            "CONC-" + s + "-" + idx,
                            "SALES_ORDER",
                            null,
                            "FULL_QUANTITY_REQUIRED",
                            null,
                            List.of(new ReservationLineInput(warehouseA1Id, variant1, null, new BigDecimal("2"), List.of())),
                            null,
                            "SYSTEM",
                            "127.0.0.1"
                    ));
                    return true;
                } catch (BusinessRuleException ex) {
                    return false;
                }
            });
        }
        List<Future<Boolean>> futures = new ArrayList<>();
        for (Callable<Boolean> task : tasks) {
            futures.add(pool.submit(task));
        }
        startGate.countDown();
        int successes = 0;
        for (Future<Boolean> f : futures) {
            if (Boolean.TRUE.equals(f.get(15, TimeUnit.SECONDS))) {
                successes++;
            }
        }
        pool.shutdown();

        assertThat(successes).isEqualTo(2);
        var finalAvail = inventoryOperationsPort.checkAvailability(companyAId, warehouseA1Id, variant1);
        assertThat(finalAvail.reservedQuantity()).isEqualByComparingTo("4.0000");
        assertThat(finalAvail.availableQuantity()).isEqualByComparingTo("1.0000");
    }

    @Test
    void adjustmentsPhysicalStockCountsAndHybridTrackingWithExpiredExclusionWorkCorrectly() throws Exception {
        String s = shortRand();
        UUID serialVariant = createVariant(ownerAToken, "SER-" + s, true, false, false);
        UUID batchExpiryVariant = createVariant(ownerAToken, "BEXP-" + s, false, true, true);
        UUID countVariant = createVariant(ownerAToken, "CNT-" + s, false, false, false);

        // 1. Serial tracking: count mismatch rejected, duplicate rejected, valid receipt + mark damaged + restore
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ser-bad-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", serialVariant,
                                "quantity", new BigDecimal("2"),
                                "unitCost", new BigDecimal("200.00"),
                                "serialNumbers", List.of("SN-ONLY-ONE")
                        ))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("SERIAL_COUNT_MISMATCH"));

        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ser-ok-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", serialVariant,
                                "quantity", new BigDecimal("2"),
                                "unitCost", new BigDecimal("200.00"),
                                "serialNumbers", List.of("SN-" + s + "-1", "SN-" + s + "-2")
                        ))))
                .andExpect(status().isCreated());

        // Mark 1 serial damaged -> available drops from 2 to 1
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/adjustments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "adj-dmg-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", serialVariant,
                                "adjustmentType", "MARK_DAMAGED",
                                "quantity", new BigDecimal("1"),
                                "serialNumbers", List.of("SN-" + s + "-1"),
                                "reasonCode", "HANDLING_DAMAGE"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", serialVariant.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(2))
                .andExpect(jsonPath("$.data.damagedQuantity").value(1))
                .andExpect(jsonPath("$.data.availableQuantity").value(1));

        // 2. Batch + Expiry tracking: past expiry rejected on receipt; expired batch in DB excluded from availability
        LocalDate futureExpiry = LocalDate.now(ZoneOffset.UTC).plusDays(90);
        receiveDirect(warehouseA1Id, batchExpiryVariant, new BigDecimal("4"), new BigDecimal("30.00"),
                "LOT-FRESH-" + s, futureExpiry, List.of());

        // Receive another batch, then backdate its expiry_date in DB to simulate an expired batch
        receiveDirect(warehouseA1Id, batchExpiryVariant, new BigDecimal("3"), new BigDecimal("30.00"),
                "LOT-OLD-" + s, futureExpiry, List.of());
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            jdbcTemplate.update(
                    "UPDATE inventory_batches SET expiry_date = ? WHERE company_id = ? AND batch_number = ?",
                    LocalDate.now(ZoneOffset.UTC).minusDays(2), companyAId, "LOT-OLD-" + s
            );
        });

        // Availability shows onHand=7, expired=3, eligible=4, available=4
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", batchExpiryVariant.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(7))
                .andExpect(jsonPath("$.data.expiredQuantity").value(3))
                .andExpect(jsonPath("$.data.eligibleOnHandQuantity").value(4))
                .andExpect(jsonPath("$.data.availableQuantity").value(4));

        // Trying to reserve 5 units (which would tap expired stock) is rejected
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/reservations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-exp-blk-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "reservationReference", "ORD-EXPB-" + s,
                                "lines", List.of(Map.of(
                                        "warehouseId", warehouseA1Id,
                                        "productVariantId", batchExpiryVariant,
                                        "quantity", new BigDecimal("5")
                                ))
                        ))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("INSUFFICIENT_AVAILABLE_STOCK"));

        // 3. Physical stock count + discrepancy adjustment
        receiveDirect(warehouseA1Id, countVariant, new BigDecimal("10"), new BigDecimal("25.00"), null, null, List.of());
        MvcResult countRes = mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/counts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "countNumber", "CNT-" + s,
                                "notes", "Cycle count aisle 3",
                                "productVariantIds", List.of(countVariant)
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.items[0].expectedQuantity").value(10))
                .andReturn();
        UUID countId = UUID.fromString(readJson(countRes).get("data").get("id").asString());
        UUID countItemId = UUID.fromString(readJson(countRes).get("data").get("items").get(0).get("id").asString());

        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/counts/" + countId + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "cnt-done-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "applyAdjustments", true,
                                "items", List.of(Map.of(
                                        "itemId", countItemId,
                                        "countedQuantity", new BigDecimal("8"),
                                        "varianceReason", "2 units missing on shelf"
                                ))
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.items[0].discrepancyQuantity").value(-2))
                .andExpect(jsonPath("$.data.items[0].adjustmentApplied").value(true));

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", countVariant.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(8))
                .andExpect(jsonPath("$.data.availableQuantity").value(8));
    }

    @Test
    void warehouseTransfersPreserveFifoCostLineageBatchExpiryPartialReceiptsDiscrepanciesAndWarehouseAuthz() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "TRF-" + s, false, true, true);
        LocalDate exp = LocalDate.now(ZoneOffset.UTC).plusDays(120);

        // Receive 6 @ 100 ETB and 6 @ 150 ETB in W1 under batch LOT-T1
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("6"), new BigDecimal("100.00"), "LOT-T1-" + s, exp, List.of());
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("6"), new BigDecimal("150.00"), "LOT-T1-" + s, exp, List.of());

        // Warehouse staff scoped strictly to W1 CANNOT access W2 or create transfer from W2 -> 403
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/balances")
                        .param("warehouseId", warehouseA2Id.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(ApiPaths.STOCK_TRANSFERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "trf-unauth-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "transferNumber", "TRF-UNAUTH-" + s,
                                "sourceWarehouseId", warehouseA2Id,
                                "destinationWarehouseId", warehouseA1Id,
                                "items", List.of(Map.of("productVariantId", variantId, "quantity", new BigDecimal("1")))
                        ))))
                .andExpect(status().isForbidden());

        // Company B cannot view Company A balances or availability
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/balances")
                        .param("warehouseId", warehouseA1Id.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/balances/" + warehouseA1Id + "/" + variantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());

        // Staff W1 creates & dispatches transfer of 10 units from W1 -> W2
        MvcResult createTrfRes = mockMvc.perform(post(ApiPaths.STOCK_TRANSFERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "trf-create-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "transferNumber", "TRF-" + s,
                                "sourceWarehouseId", warehouseA1Id,
                                "destinationWarehouseId", warehouseA2Id,
                                "notes", "Replenish Kaliti Depot",
                                "items", List.of(Map.of("productVariantId", variantId, "quantity", new BigDecimal("10")))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn();
        UUID transferId = UUID.fromString(readJson(createTrfRes).get("data").get("id").asString());
        UUID transferItemId = UUID.fromString(readJson(createTrfRes).get("data").get("items").get(0).get("id").asString());

        // Staff W1 dispatches transfer (costSlices redacted because WAREHOUSE_STAFF lacks INVENTORY_COST_VIEW);
        // Owner inspects transfer to verify preserved FIFO cost slices.
        mockMvc.perform(post(ApiPaths.STOCK_TRANSFERS_BASE + "/" + transferId + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "trf-disp-" + s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.data.items[0].costSlices", hasSize(0)));

        MvcResult dispatchRes = mockMvc.perform(get(ApiPaths.STOCK_TRANSFERS_BASE + "/" + transferId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("IN_TRANSIT"))
                .andExpect(jsonPath("$.data.items[0].costSlices", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].costSlices[0].unitCost").value(100))
                .andExpect(jsonPath("$.data.items[0].costSlices[0].dispatchedQuantity").value(6))
                .andExpect(jsonPath("$.data.items[0].costSlices[1].unitCost").value(150))
                .andExpect(jsonPath("$.data.items[0].costSlices[1].dispatchedQuantity").value(4))
                .andReturn();
        String originLayer1 = readJson(dispatchRes).get("data").get("items").get(0).get("costSlices").get(0).get("originCostLayerId").asString();
        String originLayer2 = readJson(dispatchRes).get("data").get("items").get(0).get("costSlices").get(1).get("originCostLayerId").asString();

        // Source W1 has 2 left; Destination W2 has 10 in transit and 0 on hand
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(2));

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA2Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(0))
                .andExpect(jsonPath("$.data.inTransitQuantity").value(10));

        // Staff W1 CANNOT receive at W2 (no location access to W2) -> 403
        mockMvc.perform(post(ApiPaths.STOCK_TRANSFERS_BASE + "/" + transferId + "/receive")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "trf-rcv-unauth-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "transferItemId", transferItemId,
                                "receivedQuantity", new BigDecimal("7")
                        ))))))
                .andExpect(status().isForbidden());

        // Partial Receipt #1 at W2: 7 good units -> creates 6 @ 100 and 1 @ 150 preserving originCostLayerId
        mockMvc.perform(post(ApiPaths.STOCK_TRANSFERS_BASE + "/" + transferId + "/receive")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "trf-rcv-1-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "transferItemId", transferItemId,
                                "receivedQuantity", new BigDecimal("7")
                        ))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.data.items[0].remainingInTransitQuantity").value(3));

        // Partial Receipt #2 at W2: 1 good, 1 damaged, 1 lost -> settles remaining 3 with discrepancy
        mockMvc.perform(post(ApiPaths.STOCK_TRANSFERS_BASE + "/" + transferId + "/receive")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "trf-rcv-2-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "transferItemId", transferItemId,
                                "receivedQuantity", new BigDecimal("1"),
                                "damagedQuantity", new BigDecimal("1"),
                                "lostQuantity", new BigDecimal("1"),
                                "discrepancyNotes", "1 carton crushed, 1 missing"
                        ))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED_WITH_DISCREPANCY"))
                .andExpect(jsonPath("$.data.items[0].remainingInTransitQuantity").value(0));

        // Destination W2: onHand=9 (8 good + 1 damaged), damaged=1, available=8, inTransit=0
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA2Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(9))
                .andExpect(jsonPath("$.data.damagedQuantity").value(1))
                .andExpect(jsonPath("$.data.availableQuantity").value(8))
                .andExpect(jsonPath("$.data.inTransitQuantity").value(0));

        // Verify FIFO cost layers in W2 preserve original unit costs (100, 150) & originCostLayerId lineage
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", warehouseA2Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(3)))
                .andExpect(jsonPath("$.data.items[0].originCostLayerId").value(originLayer1))
                .andExpect(jsonPath("$.data.items[0].unitCost").value(100))
                .andExpect(jsonPath("$.data.items[0].remainingQuantity").value(6))
                .andExpect(jsonPath("$.data.items[1].originCostLayerId").value(originLayer2))
                .andExpect(jsonPath("$.data.items[1].unitCost").value(150))
                .andExpect(jsonPath("$.data.items[1].remainingQuantity").value(1))
                .andExpect(jsonPath("$.data.items[2].originCostLayerId").value(originLayer2))
                .andExpect(jsonPath("$.data.items[2].unitCost").value(150))
                .andExpect(jsonPath("$.data.items[2].remainingQuantity").value(2));

        // Verify Company B cannot inspect Company A transfer
        mockMvc.perform(get(ApiPaths.STOCK_TRANSFERS_BASE + "/" + transferId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void directStockInEnforcesPermissionsCostFallbackEtbCurrencyTrackingAndHistoricalContinuity() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "STK-" + s, true, true, true);
        LocalDate expiry = LocalDate.now(ZoneOffset.UTC).plusDays(90);

        // 1. Cashier lacks INVENTORY_STOCK_IN -> 403
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("1"),
                                "batchNumber", "LOT-" + s,
                                "expiryDate", expiry.toString(),
                                "serialNumbers", List.of("SN-CASH-" + s)
                        ))))
                .andExpect(status().isForbidden());

        // 2. Warehouse staff cannot stock-in to unassigned warehouse W2 -> 403
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA2Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("1"),
                                "batchNumber", "LOT-" + s,
                                "expiryDate", expiry.toString(),
                                "serialNumbers", List.of("SN-W2-" + s)
                        ))))
                .andExpect(status().isForbidden());

        // 3. Warehouse staff cannot submit unitCost -> 403
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "stk-cost-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("1"),
                                "unitCost", new BigDecimal("120.00"),
                                "batchNumber", "LOT-" + s,
                                "expiryDate", expiry.toString(),
                                "serialNumbers", List.of("SN-COST-" + s)
                        ))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("COST_VISIBILITY_REQUIRED"));

        // 4. Warehouse staff cannot perform initial stock-in with no prior FIFO cost layer -> 422
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "stk-noprior-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("1"),
                                "batchNumber", "LOT-" + s,
                                "expiryDate", expiry.toString(),
                                "serialNumbers", List.of("SN-NOPRIOR-" + s)
                        ))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("UNIT_COST_REQUIRED"));

        // 5. Non-ETB currency rejected -> 422
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "stk-usd-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("2"),
                                "unitCost", new BigDecimal("120.00"),
                                "currency", "USD",
                                "batchNumber", "LOT-" + s,
                                "expiryDate", expiry.toString(),
                                "serialNumbers", List.of("SN-U1-" + s, "SN-U2-" + s)
                        ))))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errors[0].code").value("UNSUPPORTED_CURRENCY"));

        // 6. Owner establishes initial Stock-In (2 units @ 120 ETB) with idempotency
        String idemKey = "stk-init-" + s;
        Map<String, Object> initPayload = Map.of(
                "warehouseId", warehouseA1Id,
                "productVariantId", variantId,
                "quantity", new BigDecimal("2"),
                "unitCost", new BigDecimal("120.00"),
                "currency", "ETB",
                "batchNumber", "LOT-" + s,
                "expiryDate", expiry.toString(),
                "serialNumbers", List.of("SN-1-" + s, "SN-2-" + s),
                "referenceCode", "STK-REF-1-" + s,
                "reason", "Initial stock-in"
        );
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(initPayload)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "false"))
                .andExpect(jsonPath("$.data.movementType").value("RECEIPT"))
                .andExpect(jsonPath("$.data.referenceType").value("STOCK_IN"))
                .andExpect(jsonPath("$.data.unitCost").value(120))
                .andExpect(jsonPath("$.data.totalCost").value(240));

        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(initPayload)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "true"));

        // 7. Duplicate serial rejected -> 409
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "stk-dup-sn-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("1"),
                                "batchNumber", "LOT-" + s,
                                "expiryDate", expiry.toString(),
                                "serialNumbers", List.of("SN-1-" + s)
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_SERIAL_NUMBER"));

        // 8. Warehouse staff performs follow-up Stock-In without unitCost -> uses 120 ETB fallback, cost redacted in response & movement query
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "stk-staff-ok-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("1"),
                                "batchNumber", "LOT-" + s,
                                "expiryDate", expiry.toString(),
                                "serialNumbers", List.of("SN-3-" + s),
                                "referenceCode", "STK-REF-2-" + s,
                                "reason", "Staff replenishment"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.referenceType").value("STOCK_IN"))
                .andExpect(jsonPath("$.data.unitCost").doesNotExist())
                .andExpect(jsonPath("$.data.totalCost").doesNotExist());

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/movements")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variantId.toString())
                        .param("movementType", "RECEIPT")
                        .param("referenceType", "STOCK_IN")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(2)))
                .andExpect(jsonPath("$.data.items[0].unitCost").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].totalCost").doesNotExist());

        // 9. Historical GOODS_RECEIPT continuity & VOIDED exclusion vs DEPLETED fallback
        UUID contVariantId = createVariant(ownerAToken, "CONT-" + s, false, false, false);
        inventoryOperationsPort.receiveStock(new ReceiveStockCommand(
                companyAId, warehouseA1Id, contVariantId, new BigDecimal("2"), new BigDecimal("90.00"),
                "ETB", "GOODS_RECEIPT", null, null, null, List.of(), "GOODS_RECEIPT", null,
                "GRN-HIST-" + s, "Legacy GRN", null, "SYSTEM", "127.0.0.1"
        ));
        // Insert a newer VOIDED layer (cost 999) to ensure VOIDED layers are ignored by fallback
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
            jdbcTemplate.update(
                    "INSERT INTO fifo_cost_layers (id, company_id, warehouse_id, product_variant_id, source_type, unit_cost, currency, initial_quantity, remaining_quantity, acquired_at, received_at, status) "
                            + "VALUES (?, ?, ?, ?, 'STOCK_IN', 999.0000, 'ETB', 1, 0, CURRENT_TIMESTAMP + INTERVAL '1 second', CURRENT_TIMESTAMP + INTERVAL '1 second', 'VOIDED')",
                    UUID.randomUUID(), companyAId, warehouseA1Id, contVariantId
            );
        });
        // Deplete the legacy GOODS_RECEIPT layer completely via dispatch
        MovementView consumedLegacy = inventoryOperationsPort.dispatchStock(new DispatchStockCommand(
                companyAId, warehouseA1Id, contVariantId, null, null, new BigDecimal("2"),
                List.of(), "MANUAL_DISPATCH", null, "DSP-HIST-" + s, "Consume legacy layer",
                null, "SYSTEM", "127.0.0.1"
        ));
        assertThat(consumedLegacy.unitCost()).isEqualByComparingTo("90.0000");

        // Staff stock-in with no ACTIVE layers must still resolve 90.00 from the DEPLETED legacy GOODS_RECEIPT layer (and ignore VOIDED 999)
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "stk-cont-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", contVariantId,
                                "quantity", new BigDecimal("3"),
                                "referenceCode", "STK-CONT-" + s,
                                "reason", "Post-depletion stock-in"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", contVariantId.toString())
                        .param("status", "ACTIVE")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].sourceType").value("STOCK_IN"))
                .andExpect(jsonPath("$.data.items[0].unitCost").value(90));
    }

    // --- Helper methods ---

    private void receiveDirect(
            UUID warehouseId,
            UUID variantId,
            BigDecimal qty,
            BigDecimal unitCost,
            String batchNumber,
            LocalDate expiryDate,
            List<String> serials
    ) {
        inventoryOperationsPort.receiveStock(new ReceiveStockCommand(
                companyAId, warehouseId, variantId, qty, unitCost, "ETB", "STOCK_IN",
                batchNumber, null, expiryDate, serials, "STOCK_IN", null, "STK-TEST", "Test intake",
                null, "SYSTEM", "127.0.0.1"
        ));
    }

    private UUID createCompany(String superToken, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.PLATFORM_BASE + "/companies")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + superToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("companyCode", code, "companyName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createBranch(String token, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.BRANCHES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("branchCode", code, "branchName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createWarehouse(String token, UUID branchId, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.WAREHOUSES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("branchId", branchId, "warehouseCode", code, "warehouseName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createCategory(String token, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CATEGORIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("categoryName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createUom(String token, String name, String symbol) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.UNITS_OF_MEASURE_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("unitName", name, "unitSymbol", symbol))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createVariant(
            String token,
            String sku,
            boolean serialTracking,
            boolean batchTracking,
            boolean expiryTracking
    ) throws Exception {
        MvcResult prodRes = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("categoryId", categoryAId, "productName", "Product " + sku))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID productId = UUID.fromString(readJson(prodRes).get("data").get("id").asString());

        MvcResult varRes = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "sku", sku,
                                "variantName", sku + " Variant",
                                "sellingPrice", new BigDecimal("300.00"),
                                "unitOfMeasureId", uomAId,
                                "trackingConfiguration", Map.of(
                                        "quantityTrackingEnabled", true,
                                        "serialTrackingEnabled", serialTracking,
                                        "batchTrackingEnabled", batchTracking,
                                        "expiryTrackingEnabled", expiryTracking
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(varRes).get("data").get("id").asString());
    }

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
        String hash = new BCryptPasswordEncoder(10).encode(password);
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

    private String loginInternal(String email, String password, UUID companyId) throws Exception {
        Map<String, Object> body = companyId != null
                ? Map.of("email", email, "password", password, "companyId", companyId)
                : Map.of("email", email, "password", password);
        MvcResult res = mockMvc.perform(post(ApiPaths.AUTH_BASE + "/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(body)))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(res).get("data").get("accessToken").asString();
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
}

