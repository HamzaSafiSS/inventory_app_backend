package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.web.HttpHeaderConstants;
import com.company.inventory.identity.application.PlatformProvisioningPort;
import com.company.inventory.inventory.application.InventoryOperationsPort;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReceiveStockCommand;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL + MockMvc verification suite for Phase 10 Order Management & Payments:
 * multi-source order intake (staff, cashier, customer portal, integration), tax/discount/shipping
 * calculation sequence, historical price snapshots, multi-warehouse allocation suggestions & splitting,
 * atomic all-or-nothing reservation confirmation & concurrency, online timed vs staff no-expiry reservations,
 * pre-dispatch cancellation vs post-dispatch block, payment methods & cross-order allocations,
 * cross-company prevention, portal isolation, and RBAC/warehouse authorization.
 */
@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase10OrderAndPaymentIT {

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
    private String cashierAToken;
    private String staffW1Token;
    private String ownerBToken;

    private UUID warehouseA1Id;
    private UUID warehouseA2Id;
    private UUID warehouseA3Id;
    private UUID warehouseB1Id;
    private UUID categoryAId;
    private UUID uomAId;
    private UUID customerAId;
    private UUID customerBId;

    @BeforeAll
    void setUpFixture() throws Exception {
        String s = shortRand();
        String superEmail = "p10-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase10 SuperAdmin", superEmail, STRONG_PASS);
        String superToken = loginInternal(superEmail, STRONG_PASS, null);

        companyAId = createCompany(superToken, "P10A-" + s, "Abyssinia Retail PLC");
        companyBId = createCompany(superToken, "P10B-" + s, "Baro Commerce PLC");

        UUID ownerRoleId = roleId("COMPANY_OWNER");
        UUID cashierRoleId = roleId("SALES_STAFF_CASHIER");
        UUID warehouseStaffRoleId = roleId("WAREHOUSE_STAFF");

        String ownerAEmail = "p10-owner-a-" + s + "@abyssinia.et";
        String cashierAEmail = "p10-cashier-a-" + s + "@abyssinia.et";
        String staffW1Email = "p10-staff-w1-" + s + "@abyssinia.et";
        String ownerBEmail = "p10-owner-b-" + s + "@baro.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, STRONG_PASS, ownerRoleId);
        UUID cashierMembershipId = provisionUserWithMembership(
                companyAId, "Cashier A", cashierAEmail, STRONG_PASS, cashierRoleId);
        UUID staffMembershipId = provisionUserWithMembership(
                companyAId, "Staff W1", staffW1Email, STRONG_PASS, warehouseStaffRoleId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, STRONG_PASS, ownerRoleId);

        ownerAToken = loginInternal(ownerAEmail, STRONG_PASS, companyAId);
        ownerBToken = loginInternal(ownerBEmail, STRONG_PASS, companyBId);

        UUID branchA1 = createBranch(ownerAToken, "BRA1-" + s, "Bole Main Branch");
        warehouseA1Id = createWarehouse(ownerAToken, branchA1, "WHA1-" + s, "Bole Warehouse");
        warehouseA2Id = createWarehouse(ownerAToken, branchA1, "WHA2-" + s, "Merkato Warehouse");

        UUID branchA2 = createBranch(ownerAToken, "BRA2-" + s, "Sidama Branch");
        warehouseA3Id = createWarehouse(ownerAToken, branchA2, "WHA3-" + s, "Hawassa Depot");

        UUID branchB1 = createBranch(ownerBToken, "BRB1-" + s, "Jimma Branch");
        warehouseB1Id = createWarehouse(ownerBToken, branchB1, "WHB1-" + s, "Jimma Warehouse");

        mockMvc.perform(post(ApiPaths.LOCATIONS_BASE + "/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "membershipId", cashierMembershipId,
                                "assignmentType", "BRANCH",
                                "branchId", branchA1
                        ))))
                .andExpect(status().isCreated());
        cashierAToken = loginInternal(cashierAEmail, STRONG_PASS, companyAId);

        mockMvc.perform(post(ApiPaths.LOCATIONS_BASE + "/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "membershipId", staffMembershipId,
                                "assignmentType", "WAREHOUSE",
                                "warehouseId", warehouseA1Id
                        ))))
                .andExpect(status().isCreated());
        staffW1Token = loginInternal(staffW1Email, STRONG_PASS, companyAId);

        categoryAId = createCategory(ownerAToken, "Retail-" + s);
        uomAId = createUom(ownerAToken, "Piece-" + s, "PC-" + s);

        customerAId = createCustomer(ownerAToken, "Abebe Kebede");
        customerBId = createCustomer(ownerBToken, "Dawit Tadesse");
    }

    @Test
    void orderSourcesTaxDiscountsShippingHistoricalSnapshotsAndMultiWarehouseSuggestionsWorkEndToEnd() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "ORD-" + s, new BigDecimal("200.00"));

        // Configure VAT 15%, shipping NOT taxable
        mockMvc.perform(put(ApiPaths.ORDERS_BASE + "/tax-policy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "taxLabel", "VAT",
                                "defaultTaxRatePercent", new BigDecimal("15.00"),
                                "shippingTaxable", false
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.defaultTaxRatePercent").value(15));

        // Seed stock across W1 (qty 4) and W2 (qty 6) -> total 10 available
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("4"), new BigDecimal("100.00"));
        receiveDirect(warehouseA2Id, variantId, new BigDecimal("6"), new BigDecimal("100.00"));

        // System-assisted allocation suggestion for 8 units (no preferred warehouse -> W2 has 6, W1 takes 2)
        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/allocation-suggestions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("lines", List.of(Map.of(
                                "productVariantId", variantId,
                                "quantity", new BigDecimal("8")
                        ))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allLinesFullySatisfiable").value(true))
                .andExpect(jsonPath("$.data.lines[0].allocations", hasSize(2)))
                .andExpect(jsonPath("$.data.lines[0].allocations[0].warehouseId").value(warehouseA2Id.toString()))
                .andExpect(jsonPath("$.data.lines[0].allocations[0].allocatedQuantity").value(6))
                .andExpect(jsonPath("$.data.lines[0].allocations[1].warehouseId").value(warehouseA1Id.toString()))
                .andExpect(jsonPath("$.data.lines[0].allocations[1].allocatedQuantity").value(2));

        // Create INTERNAL_STAFF order splitting across W2 (6) & W1 (2):
        // Subtotal = 8 * 200 = 1600
        // Item discount (10% on W2 6*200=1200 -> 120; 0 on W1) => itemDiscountTotal = 120
        // Net after item discounts = 1480
        // Order discount fixed = 80 => net after order discount = 1400
        // Shipping = 50
        // Tax (15% of 1400, shipping not taxable) = 210
        // Total payable = 1400 + 50 + 210 = 1660
        MvcResult staffOrderRes = mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ord-staff-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "SO-STAFF-" + s,
                                "orderSource", "INTERNAL_STAFF",
                                "customerId", customerAId,
                                "orderDiscountType", "FIXED",
                                "orderDiscountValue", new BigDecimal("80.00"),
                                "shippingCharge", new BigDecimal("50.00"),
                                "taxExempt", false,
                                "items", List.of(
                                        Map.of("productVariantId", variantId, "warehouseId", warehouseA2Id,
                                                "quantity", new BigDecimal("6"), "discountType", "PERCENTAGE", "discountValue", new BigDecimal("10")),
                                        Map.of("productVariantId", variantId, "warehouseId", warehouseA1Id,
                                                "quantity", new BigDecimal("2"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.subtotalAmount").value(1600))
                .andExpect(jsonPath("$.data.itemDiscountTotal").value(120))
                .andExpect(jsonPath("$.data.orderDiscountAmount").value(80))
                .andExpect(jsonPath("$.data.shippingCharge").value(50))
                .andExpect(jsonPath("$.data.taxableAmount").value(1400))
                .andExpect(jsonPath("$.data.taxAmount").value(210))
                .andExpect(jsonPath("$.data.totalPayableAmount").value(1660))
                .andExpect(jsonPath("$.data.outstandingBalance").value(1660))
                .andReturn();
        UUID staffOrderId = UUID.fromString(readJson(staffOrderRes).get("data").get("id").asString());

        // CASHIER order with taxExempt = true -> tax = 0
        mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ord-pos-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "SO-POS-" + s,
                                "orderSource", "CASHIER",
                                "customerId", customerAId,
                                "taxExempt", true,
                                "items", List.of(Map.of("productVariantId", variantId, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("1")))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.orderSource").value("CASHIER"))
                .andExpect(jsonPath("$.data.taxAmount").value(0))
                .andExpect(jsonPath("$.data.totalPayableAmount").value(200));

        // EXTERNAL_INTEGRATION order deduplicates (externalSourceName, externalOrderReference) -> 409 on duplicate
        Map<String, Object> extPayload = Map.of(
                "orderNumber", "SO-EXT1-" + s,
                "orderSource", "EXTERNAL_INTEGRATION",
                "externalSourceName", "SHOPIFY",
                "externalOrderReference", "SHP-900-" + s,
                "customerId", customerAId,
                "items", List.of(Map.of("productVariantId", variantId, "warehouseId", warehouseA2Id, "quantity", new BigDecimal("1")))
        );
        mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ord-ext1-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(extPayload)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.orderSource").value("EXTERNAL_INTEGRATION"));

        mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ord-ext2-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "SO-EXT2-" + s,
                                "orderSource", "EXTERNAL_INTEGRATION",
                                "externalSourceName", "SHOPIFY",
                                "externalOrderReference", "SHP-900-" + s,
                                "customerId", customerAId,
                                "items", List.of(Map.of("productVariantId", variantId, "warehouseId", warehouseA2Id, "quantity", new BigDecimal("1")))
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_EXTERNAL_ORDER"));

        // Catalog change AFTER order creation must NOT alter saved historical snapshots
        mockMvc.perform(patch(ApiPaths.VARIANTS_BASE + "/" + variantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("variantName", "Changed Later", "sellingPrice", new BigDecimal("999.00")))))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + staffOrderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].variantNameSnapshot").value("ORD-" + s + " Variant"))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(200))
                .andExpect(jsonPath("$.data.totalPayableAmount").value(1660));
    }

    @Test
    void atomicReservationRollbackConcurrencyDuplicateConfirmationAndCancellationRules() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "RES-" + s, new BigDecimal("100.00"));
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("4"), new BigDecimal("50.00"));
        receiveDirect(warehouseA2Id, variantId, new BigDecimal("6"), new BigDecimal("50.00"));

        // Reset tax policy to 0% for clean arithmetic
        mockMvc.perform(put(ApiPaths.ORDERS_BASE + "/tax-policy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("taxLabel", "VAT", "defaultTaxRatePercent", BigDecimal.ZERO, "shippingTaxable", false))))
                .andExpect(status().isOk());

        // 1. Atomic failure test: W2 has 6 (enough), W1 needs 5 (only 4 available) -> entire confirmation fails, W2 reserved stays 0!
        MvcResult failOrderRes = mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-fail-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "SO-FAIL-" + s,
                                "customerId", customerAId,
                                "items", List.of(
                                        Map.of("productVariantId", variantId, "warehouseId", warehouseA2Id, "quantity", new BigDecimal("5")),
                                        Map.of("productVariantId", variantId, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("5"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID failOrderId = UUID.fromString(readJson(failOrderRes).get("data").get("id").asString());

        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + failOrderId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-fail-conf-" + s))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("INSUFFICIENT_AVAILABLE_STOCK"));

        // Verify W2 reservedQuantity is 0 (atomic rollback!)
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA2Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reservedQuantity").value(0))
                .andExpect(jsonPath("$.data.availableQuantity").value(6));

        // 2. Successful multi-warehouse confirmation: reserves 4 in W1 and 4 in W2; does NOT deduct onHandQuantity; STAFF_NO_AUTO_EXPIRY
        MvcResult okOrderRes = mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-ok-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "SO-OK-" + s,
                                "customerId", customerAId,
                                "items", List.of(
                                        Map.of("productVariantId", variantId, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("4")),
                                        Map.of("productVariantId", variantId, "warehouseId", warehouseA2Id, "quantity", new BigDecimal("4"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID okOrderId = UUID.fromString(readJson(okOrderRes).get("data").get("id").asString());

        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + okOrderId + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-ok-sub-" + s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_CONFIRMATION"));

        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + okOrderId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-ok-conf1-" + s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.reservationPolicySnapshot").value("STAFF_NO_AUTO_EXPIRY"))
                .andExpect(jsonPath("$.data.reservationExpiresAt").doesNotExist());

        // On-hand MUST NOT change on confirmation; W1 available=0 (4 reserved), W2 available=2 (4 reserved)
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA2Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(6))
                .andExpect(jsonPath("$.data.reservedQuantity").value(4))
                .andExpect(jsonPath("$.data.availableQuantity").value(2));

        // Duplicate confirmation with DIFFERENT Idempotency-Key returns 409 ORDER_ALREADY_CONFIRMED
        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + okOrderId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "res-ok-conf2-" + s))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("ORDER_ALREADY_CONFIRMED"));

        // 3. Concurrent confirmation test: 2 threads race to confirm two orders each wanting the remaining 2 units in W2
        UUID c1Id = createDraftOrderSingleLine(cashierAToken, "SO-C1-" + s, customerAId, warehouseA2Id, variantId, new BigDecimal("2"), "c1-" + s);
        UUID c2Id = createDraftOrderSingleLine(cashierAToken, "SO-C2-" + s, customerAId, warehouseA2Id, variantId, new BigDecimal("2"), "c2-" + s);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Callable<Integer>> tasks = List.of(
                () -> {
                    ready.countDown();
                    go.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + c1Id + "/confirm")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                                    .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "conc-c1-" + s))
                            .andReturn().getResponse().getStatus();
                },
                () -> {
                    ready.countDown();
                    go.await(5, TimeUnit.SECONDS);
                    return mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + c2Id + "/confirm")
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                                    .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "conc-c2-" + s))
                            .andReturn().getResponse().getStatus();
                }
        );
        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();
        List<Integer> statuses = List.of(futures.get(0).get(15, TimeUnit.SECONDS), futures.get(1).get(15, TimeUnit.SECONDS));
        pool.shutdown();
        assertThat(statuses).containsExactlyInAnyOrder(200, 422);

        // 4. Cancel okOrderId -> releases 4 in W1 and 4 in W2; idempotent replay works
        Map<String, Object> cancelBody = Map.of("reason", "Customer changed mind");
        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + okOrderId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "can-ok-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(cancelBody)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "false"))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + okOrderId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "can-ok-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(cancelBody)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "true"));

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reservedQuantity").value(0))
                .andExpect(jsonPath("$.data.availableQuantity").value(4));

        // 5. Simulate DISPATCHED order -> ordinary cancel is rejected with 422 CANNOT_CANCEL_DISPATCHED_ORDER
        UUID dispOrderId = statuses.get(0) == 200 ? c1Id : c2Id;
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            jdbcTemplate.update("UPDATE sales_orders SET status = 'DISPATCHED' WHERE id = ?", dispOrderId);
        });
        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + dispOrderId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "can-disp-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(cancelBody)))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("CANNOT_CANCEL_DISPATCHED_ORDER"));
    }

    @Test
    void customerPortalOrdersTimedExpiryAndStaffNoAutoExpiryBehavior() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "PRT-" + s, new BigDecimal("350.00"));
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("10"), new BigDecimal("150.00"));

        // Register & link Portal User A to Customer A, plus unrelated Portal User Other
        String portalEmailA = "p10-portal-a-" + s + "@gmail.com";
        String portalEmailOther = "p10-portal-b-" + s + "@gmail.com";
        UUID portalAccAId = registerPortalAccount("Portal Buyer A", portalEmailA);
        registerPortalAccount("Portal Other", portalEmailOther);

        mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerAId + "/portal-links")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerAccountId", portalAccAId))))
                .andExpect(status().isCreated());

        String portalTokenA = loginPortal(portalEmailA);
        String portalTokenOther = loginPortal(portalEmailOther);

        // Staff order confirmed first -> STAFF_NO_AUTO_EXPIRY (stays CONFIRMED even after expire-stale)
        UUID staffOrderId = createDraftOrderSingleLine(cashierAToken, "SO-KEEP-" + s, customerAId, warehouseA1Id, variantId, new BigDecimal("2"), "keep-" + s);
        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + staffOrderId + "/confirm")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "keep-conf-" + s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reservationPolicySnapshot").value("STAFF_NO_AUTO_EXPIRY"));

        // Portal user places & immediately confirms order -> ONLINE_TIMED_EXPIRY
        MvcResult portalOrderRes = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "prt-ord-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "PO-ONLINE-" + s,
                                "customerId", customerAId,
                                "confirmImmediately", true,
                                "items", List.of(Map.of("productVariantId", variantId, "quantity", new BigDecimal("3")))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.orderSource").value("CUSTOMER_PORTAL"))
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.reservationPolicySnapshot").value("ONLINE_TIMED_EXPIRY"))
                .andExpect(jsonPath("$.data.reservationExpiresAt").isNotEmpty())
                .andReturn();
        UUID portalOrderId = UUID.fromString(readJson(portalOrderRes).get("data").get("id").asString());
        UUID portalResId = UUID.fromString(readJson(portalOrderRes).get("data").get("reservationId").asString());

        // Portal isolation: Portal user CANNOT access internal orders endpoint (403); Unlinked portal user CANNOT access portalOrderId (403)
        mockMvc.perform(get(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + portalOrderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenOther))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("CUSTOMER_ACCESS_DENIED"));

        // Backdate online reservation expiry by 10 minutes & trigger expire-stale
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            jdbcTemplate.update(
                    "UPDATE stock_reservations SET expires_at = CURRENT_TIMESTAMP - INTERVAL '10 minutes' WHERE id = ?",
                    portalResId
            );
        });

        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/expire-stale")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expiredCount").value(1));

        // Portal order is now EXPIRED (reservation 3 released), while staff order remains CONFIRMED (reservation 2 intact)
        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + portalOrderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("EXPIRED"));

        mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + staffOrderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"));

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reservedQuantity").value(2))
                .andExpect(jsonPath("$.data.availableQuantity").value(8));
    }

    @Test
    void paymentsMultiOrderAllocationsPartialPaymentsCrossCompanyPreventionAndRbac() throws Exception {
        String s = shortRand();
        UUID variantAId = createVariant(ownerAToken, "PAYA-" + s, new BigDecimal("500.00"));

        // Ensure 0% tax for clear expected payable totals
        mockMvc.perform(put(ApiPaths.ORDERS_BASE + "/tax-policy")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("taxLabel", "VAT", "defaultTaxRatePercent", BigDecimal.ZERO, "shippingTaxable", false))))
                .andExpect(status().isOk());

        // Order 1 = 1000 ETB, Order 2 = 600 ETB (same company)
        UUID order1Id = createDraftOrderSingleLine(cashierAToken, "SO-P1-" + s, customerAId, warehouseA1Id, variantAId, new BigDecimal("2"), "p1-" + s);
        UUID order2Id = createDraftOrderSingleLine(cashierAToken, "SO-P2-" + s, customerAId, warehouseA1Id, variantAId, new BigDecimal("1.2"), "p2-" + s);

        // Company B order for cross-company negative check
        UUID catB = createCategory(ownerBToken, "CatB-" + s);
        UUID uomB = createUom(ownerBToken, "UomB-" + s, "UB-" + s);
        UUID varB = createVariantWithCatUom(ownerBToken, catB, uomB, "PAYB-" + s, new BigDecimal("300.00"));
        UUID orderBId = createDraftOrderSingleLine(ownerBToken, "SO-PB-" + s, customerBId, warehouseB1Id, varB, new BigDecimal("1"), "pb-" + s);

        // 1. Record unallocated BANK_TRANSFER payment of 1000 ETB -> MUST NOT reduce Order 1 outstanding balance yet!
        MvcResult payRes = mockMvc.perform(post(ApiPaths.PAYMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pay-bank-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "paymentNumber", "PAY-BT-" + s,
                                "customerId", customerAId,
                                "paymentMethod", "BANK_TRANSFER",
                                "paymentReference", "CBE-TX-" + s,
                                "amount", new BigDecimal("1000.00")
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.allocatedAmount").value(0))
                .andExpect(jsonPath("$.data.unallocatedAmount").value(1000))
                .andReturn();
        UUID bankPayId = UUID.fromString(readJson(payRes).get("data").get("id").asString());

        mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + order1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paidAmount").value(0))
                .andExpect(jsonPath("$.data.outstandingBalance").value(1000));

        // 2. Allocate 400 to Order 1 and 350 to Order 2 from same BANK_TRANSFER payment -> unallocated = 250
        mockMvc.perform(post(ApiPaths.PAYMENTS_BASE + "/" + bankPayId + "/allocations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "alloc-multi-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("allocations", List.of(
                                Map.of("salesOrderId", order1Id, "allocatedAmount", new BigDecimal("400.00"), "notes", "Deposit 1"),
                                Map.of("salesOrderId", order2Id, "allocatedAmount", new BigDecimal("350.00"), "notes", "Deposit 2")
                        )))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.allocatedAmount").value(750))
                .andExpect(jsonPath("$.data.unallocatedAmount").value(250))
                .andExpect(jsonPath("$.data.allocations", hasSize(2)));

        mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + order1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paidAmount").value(400))
                .andExpect(jsonPath("$.data.outstandingBalance").value(600));

        mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + order2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paidAmount").value(350))
                .andExpect(jsonPath("$.data.outstandingBalance").value(250));

        // 3. Record CASH partial payment (300) and MOBILE_MONEY payment (300) both against Order 1 -> settles remaining 600
        mockMvc.perform(post(ApiPaths.PAYMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pay-cash-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "paymentNumber", "PAY-CASH-" + s,
                                "customerId", customerAId,
                                "paymentMethod", "CASH",
                                "amount", new BigDecimal("300.00"),
                                "allocations", List.of(Map.of("salesOrderId", order1Id, "allocatedAmount", new BigDecimal("300.00")))
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(post(ApiPaths.PAYMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pay-momo-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "paymentNumber", "PAY-MM-" + s,
                                "customerId", customerAId,
                                "paymentMethod", "MOBILE_MONEY",
                                "paymentReference", "TELEBIRR-" + s,
                                "amount", new BigDecimal("300.00"),
                                "allocations", List.of(Map.of("salesOrderId", order1Id, "allocatedAmount", new BigDecimal("300.00")))
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + order1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paidAmount").value(1000))
                .andExpect(jsonPath("$.data.outstandingBalance").value(0));

        mockMvc.perform(get(ApiPaths.PAYMENTS_BASE + "/orders/" + order1Id + "/allocations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(3)));

        // 4. Over-allocation > unallocated (300 > 250) -> 422 INSUFFICIENT_UNALLOCATED_PAYMENT
        mockMvc.perform(post(ApiPaths.PAYMENTS_BASE + "/" + bankPayId + "/allocations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "alloc-over-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("allocations", List.of(
                                Map.of("salesOrderId", order2Id, "allocatedAmount", new BigDecimal("300.00"))
                        )))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("INSUFFICIENT_UNALLOCATED_PAYMENT"));

        // 5. Cross-company allocation prevention: Company A payment allocating to Company B order -> 404
        mockMvc.perform(post(ApiPaths.PAYMENTS_BASE + "/" + bankPayId + "/allocations")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "alloc-cross-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("allocations", List.of(
                                Map.of("salesOrderId", orderBId, "allocatedAmount", new BigDecimal("100.00"))
                        )))))
                .andExpect(status().isNotFound());

        // 6. RBAC: WAREHOUSE_STAFF lacks ORDER_CREATE and PAYMENT_RECORD -> 403
        mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "staff-unauth-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "SO-UNAUTH-" + s,
                                "customerId", customerAId,
                                "items", List.of(Map.of("productVariantId", variantAId, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("1")))
                        ))))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(ApiPaths.PAYMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "staff-pay-unauth-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "paymentNumber", "PAY-UNAUTH-" + s,
                                "paymentMethod", "CASH",
                                "amount", new BigDecimal("50.00")
                        ))))
                .andExpect(status().isForbidden());

        // 7. Location-scoped Cashier assigned only to branchA1 (W1, W2) cannot access or order against branchA2 warehouse W3 (403)
        mockMvc.perform(get(ApiPaths.ORDERS_BASE)
                        .param("warehouseId", warehouseA3Id.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "cashier-w3-unauth-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "SO-W3-UNAUTH-" + s,
                                "customerId", customerAId,
                                "items", List.of(Map.of("productVariantId", variantAId, "warehouseId", warehouseA3Id, "quantity", new BigDecimal("1")))
                        ))))
                .andExpect(status().isForbidden());
    }

    // --- Helper methods ---

    private UUID createDraftOrderSingleLine(
            String token,
            String orderNumber,
            UUID customerId,
            UUID warehouseId,
            UUID variantId,
            BigDecimal qty,
            String idemSuffix
    ) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ord-" + idemSuffix)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", orderNumber,
                                "customerId", customerId,
                                "items", List.of(Map.of(
                                        "productVariantId", variantId,
                                        "warehouseId", warehouseId,
                                        "quantity", qty
                                ))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private void receiveDirect(UUID warehouseId, UUID variantId, BigDecimal qty, BigDecimal unitCost) {
        inventoryOperationsPort.receiveStock(new ReceiveStockCommand(
                companyAId, warehouseId, variantId, qty, unitCost, "ETB", "GOODS_RECEIPT",
                null, null, null, List.of(), "GOODS_RECEIPT", null, "GRN-SEED", "Seed stock",
                null, "SYSTEM", "127.0.0.1"
        ));
    }

    private UUID registerPortalAccount(String fullName, String email) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fullName", fullName, "email", email, "password", STRONG_PASS))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private String loginPortal(String email) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("email", email, "password", STRONG_PASS))))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(res).get("data").get("accessToken").asString();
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

    private UUID createCustomer(String token, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerType", "INDIVIDUAL", "customerName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createVariant(String token, String sku, BigDecimal sellingPrice) throws Exception {
        return createVariantWithCatUom(token, categoryAId, uomAId, sku, sellingPrice);
    }

    private UUID createVariantWithCatUom(String token, UUID catId, UUID uomId, String sku, BigDecimal sellingPrice) throws Exception {
        MvcResult prodRes = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("categoryId", catId, "productName", "Product " + sku))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID productId = UUID.fromString(readJson(prodRes).get("data").get("id").asString());

        MvcResult varRes = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "sku", sku,
                                "variantName", sku + " Variant",
                                "sellingPrice", sellingPrice,
                                "unitOfMeasureId", uomId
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

