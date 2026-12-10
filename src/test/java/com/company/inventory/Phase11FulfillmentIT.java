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
 * End-to-end PostgreSQL + MockMvc integration suite for Phase 11 Order Fulfillment:
 * fulfillment creation from confirmed orders (and rejection of draft/cancelled), picking & packing
 * bounds without deducting stock, atomic dispatch inventory & FIFO cost consumption,
 * serial/batch/expiry traceability, multi-warehouse fulfillment & order progress, duplicate/concurrent
 * dispatch protection, transactional rollback, tenant isolation, and warehouse authorization.
 */
@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase11FulfillmentIT {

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
    private UUID warehouseB1Id;
    private UUID categoryAId;
    private UUID uomAId;
    private UUID customerAId;

    @BeforeAll
    void setUpFixture() throws Exception {
        String s = shortRand();
        String superEmail = "p11-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase11 SuperAdmin", superEmail, STRONG_PASS);
        String superToken = loginInternal(superEmail, STRONG_PASS, null);

        companyAId = createCompany(superToken, "P11A-" + s, "Tana Fulfillment PLC");
        companyBId = createCompany(superToken, "P11B-" + s, "Awash Commerce PLC");

        UUID ownerRoleId = roleId("COMPANY_OWNER");
        UUID cashierRoleId = roleId("SALES_STAFF_CASHIER");
        UUID warehouseStaffRoleId = roleId("WAREHOUSE_STAFF");

        String ownerAEmail = "p11-owner-a-" + s + "@tana.et";
        String cashierAEmail = "p11-cashier-a-" + s + "@tana.et";
        String staffW1Email = "p11-staff-w1-" + s + "@tana.et";
        String ownerBEmail = "p11-owner-b-" + s + "@awash.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, STRONG_PASS, ownerRoleId);
        UUID cashierMembershipId = provisionUserWithMembership(
                companyAId, "Cashier A", cashierAEmail, STRONG_PASS, cashierRoleId);
        UUID staffMembershipId = provisionUserWithMembership(
                companyAId, "Staff W1", staffW1Email, STRONG_PASS, warehouseStaffRoleId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, STRONG_PASS, ownerRoleId);

        ownerAToken = loginInternal(ownerAEmail, STRONG_PASS, companyAId);
        ownerBToken = loginInternal(ownerBEmail, STRONG_PASS, companyBId);

        UUID branchA1 = createBranch(ownerAToken, "BRA1-" + s, "Addis Hub Branch");
        warehouseA1Id = createWarehouse(ownerAToken, branchA1, "WHA1-" + s, "Addis Central WH");
        warehouseA2Id = createWarehouse(ownerAToken, branchA1, "WHA2-" + s, "Akaki Annex WH");

        UUID branchB1 = createBranch(ownerBToken, "BRB1-" + s, "Adama Branch");
        warehouseB1Id = createWarehouse(ownerBToken, branchB1, "WHB1-" + s, "Adama WH");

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

        categoryAId = createCategory(ownerAToken, "Hardware-" + s);
        uomAId = createUom(ownerAToken, "Unit-" + s, "U-" + s);
        customerAId = createCustomer(ownerAToken, "Selam Retail");
    }

    @Test
    void fullPickingPackingDispatchFlow_deductsStockAndConsumesFifoOnlyAtDispatch() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "FUL-FIFO-" + s, false, false, false);

        // Two cost layers in WH1: 4 @ 100.00 ETB, then 6 @ 250.00 ETB (total on-hand = 10)
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("4"), new BigDecimal("100.00"), null, null, List.of());
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("6"), new BigDecimal("250.00"), null, null, List.of());

        // Draft and cancelled orders CANNOT enter fulfillment
        UUID draftOrderId = createOrder(ownerAToken, "ORD-DRAFT-" + s, warehouseA1Id, variantId, new BigDecimal("2"), false);
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("salesOrderId", draftOrderId, "warehouseId", warehouseA1Id))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("ORDER_NOT_ELIGIBLE_FOR_FULFILLMENT"));

        mockMvc.perform(post(ApiPaths.ORDERS_BASE + "/" + draftOrderId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "Cancelled before confirmation"))))
                .andExpect(status().isOk());

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("salesOrderId", draftOrderId, "warehouseId", warehouseA1Id))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("ORDER_NOT_ELIGIBLE_FOR_FULFILLMENT"));

        // Confirmed order for qty 6: on-hand=10, reserved=6, available=4
        UUID orderId = createOrder(ownerAToken, "ORD-FUL-" + s, warehouseA1Id, variantId, new BigDecimal("6"), true);
        assertInventory(warehouseA1Id, variantId, "10.0000", "6.0000", "4.0000");

        // Create fulfillment (order transitions CONFIRMED -> PROCESSING, stock STILL NOT DEDUCTED)
        MvcResult createFulRes = mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ful-cr-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "salesOrderId", orderId,
                                "warehouseId", warehouseA1Id,
                                "fulfillmentNumber", "FUL-" + s,
                                "notes", "Standard aisle pick"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.fulfillment.status").value("PENDING"))
                .andExpect(jsonPath("$.data.pickingTask.pickingStatus").value("PENDING"))
                .andExpect(jsonPath("$.data.pickingTask.items", hasSize(1)))
                .andReturn();
        UUID fulfillmentId = UUID.fromString(readJson(createFulRes).get("data").get("fulfillment").get("id").asString());
        UUID taskItemId = UUID.fromString(readJson(createFulRes).get("data").get("pickingTask").get("items").get(0).get("id").asString());
        assertOrderStatus(orderId, "PROCESSING");
        assertInventory(warehouseA1Id, variantId, "10.0000", "6.0000", "4.0000");

        // Start picking (PENDING -> PICKING, stock STILL NOT DEDUCTED)
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/start-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("notes", "Started by W1 picker"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("PICKING"))
                .andExpect(jsonPath("$.data.pickingTask.pickingStatus").value("IN_PROGRESS"));
        assertInventory(warehouseA1Id, variantId, "10.0000", "6.0000", "4.0000");

        // Cannot pick more than allocated (7 > 6)
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "pickingTaskItemId", taskItemId,
                                "pickedQuantity", new BigDecimal("7")
                        ))))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("PICKED_QUANTITY_EXCEEDS_REQUESTED"));

        // Complete picking for 6 units (PICKING -> PICKED, stock STILL NOT DEDUCTED)
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "pickingTaskItemId", taskItemId,
                                "pickedQuantity", new BigDecimal("6"),
                                "binLocation", "A-04-02"
                        ))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("PICKED"))
                .andExpect(jsonPath("$.data.pickingTask.pickingStatus").value("COMPLETED"));
        assertInventory(warehouseA1Id, variantId, "10.0000", "6.0000", "4.0000");

        // Cannot pack more than picked (7 > 6)
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/pack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "packageReference", "BOX-ERR",
                                "items", List.of(Map.of("pickingTaskItemId", taskItemId, "packedQuantity", new BigDecimal("7")))
                        ))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("PACKED_QUANTITY_EXCEEDS_PICKED"));

        // Pack 6 units (PICKED -> PACKED) and prepare dispatch (PACKED -> READY_FOR_DISPATCH), stock STILL NOT DEDUCTED
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/pack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "packageReference", "BOX-01",
                                "packageWeight", new BigDecimal("12.5"),
                                "weightUnit", "KG"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("PACKED"))
                .andExpect(jsonPath("$.data.packingRecords", hasSize(1)))
                .andExpect(jsonPath("$.data.packingRecords[0].packageReference").value("BOX-01"));

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/prepare-dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("notes", "Staged on dock 2"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("READY_FOR_DISPATCH"));
        assertInventory(warehouseA1Id, variantId, "10.0000", "6.0000", "4.0000");

        // Dispatch! Deducts 6 reserved & on-hand units (10 -> 4 on-hand, 6 -> 0 reserved), consumes FIFO layers (4@100 + 2@250)
        String dispatchIdemKey = "ful-disp-" + s;
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, dispatchIdemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "dispatchNumber", "DSP-" + s,
                                "carrierReference", "DHL-ET-901",
                                "notes", "Handed to carrier"
                        ))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "false"))
                .andExpect(jsonPath("$.data.fulfillment.status").value("DISPATCHED"))
                .andExpect(jsonPath("$.data.dispatchRecord.dispatchNumber").value("DSP-" + s))
                .andExpect(jsonPath("$.data.dispatchRecord.totalDispatchedQuantity").value(6))
                .andExpect(jsonPath("$.data.pickingTask.items[0].dispatchedQuantity").value(6))
                .andExpect(jsonPath("$.data.pickingTask.items[0].inventoryMovementId").isNotEmpty());

        assertInventory(warehouseA1Id, variantId, "4.0000", "0.0000", "4.0000");
        assertOrderStatus(orderId, "DISPATCHED");

        // Verify FIFO layers consumed strictly in acquisition order (Layer 1 @ 100 exhausted, Layer 2 @ 250 has 4 left)
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            List<Map<String, Object>> layers = jdbcTemplate.queryForList(
                    "SELECT unit_cost, remaining_quantity FROM fifo_cost_layers WHERE company_id = ? AND warehouse_id = ? AND product_variant_id = ? ORDER BY received_at ASC",
                    companyAId, warehouseA1Id, variantId
            );
            assertThat(layers).hasSize(2);
            assertThat(new BigDecimal(layers.get(0).get("unit_cost").toString())).isEqualByComparingTo("100.0000");
            assertThat(new BigDecimal(layers.get(0).get("remaining_quantity").toString())).isEqualByComparingTo("0.0000");
            assertThat(new BigDecimal(layers.get(1).get("unit_cost").toString())).isEqualByComparingTo("250.0000");
            assertThat(new BigDecimal(layers.get(1).get("remaining_quantity").toString())).isEqualByComparingTo("4.0000");
        });

        // Duplicate dispatch with same Idempotency-Key replays cleanly; without key returns 409 ALREADY_DISPATCHED
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, dispatchIdemKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "dispatchNumber", "DSP-" + s,
                                "carrierReference", "DHL-ET-901",
                                "notes", "Handed to carrier"
                        ))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "true"));

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("ALREADY_DISPATCHED"));

        // Post-dispatch cancel is rejected
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "Too late"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("ALREADY_DISPATCHED"));
    }

    @Test
    void multiWarehouseFulfillmentAndPickingShortage_updatesPartialAndFinalProgressAccurately() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "FUL-MULTI-" + s, false, false, false);

        receiveDirect(warehouseA1Id, variantId, new BigDecimal("5"), new BigDecimal("50.00"), null, null, List.of());
        receiveDirect(warehouseA2Id, variantId, new BigDecimal("5"), new BigDecimal("60.00"), null, null, List.of());

        // Create and confirm multi-warehouse order: WH1 qty 3, WH2 qty 2
        MvcResult orderRes = mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ord-mw-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "ORD-MW-" + s,
                                "orderSource", "INTERNAL_STAFF",
                                "customerId", customerAId,
                                "confirmImmediately", true,
                                "items", List.of(
                                        Map.of("productVariantId", variantId, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("3")),
                                        Map.of("productVariantId", variantId, "warehouseId", warehouseA2Id, "quantity", new BigDecimal("2"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andReturn();
        JsonNode orderData = readJson(orderRes).get("data");
        UUID orderId = UUID.fromString(orderData.get("id").asString());
        BigDecimal payableBefore = new BigDecimal(orderData.get("totalPayableAmount").asString());

        // Warehouse A1 fulfillment (3 ordered, simulate shortage of 1 -> picked 2, packed 2, dispatched 2)
        UUID ful1Id = createSimpleFulfillment(ownerAToken, orderId, warehouseA1Id, "FUL-MW1-" + s);
        UUID item1Id = getFirstTaskItemId(ownerAToken, ful1Id);

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + ful1Id + "/start-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        // Shortage without discrepancyReason fails (422)
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + ful1Id + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "pickingTaskItemId", item1Id,
                                "pickedQuantity", new BigDecimal("2"),
                                "shortageQuantity", new BigDecimal("1")
                        ))))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("DISCREPANCY_REASON_REQUIRED"));

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + ful1Id + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "pickingTaskItemId", item1Id,
                                "pickedQuantity", new BigDecimal("2"),
                                "shortageQuantity", new BigDecimal("1"),
                                "discrepancyReason", "1 unit found scratched during pick"
                        ))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("PICKED"))
                .andExpect(jsonPath("$.data.pickingTask.pickingStatus").value("PARTIAL_SHORTAGE"));

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + ful1Id + "/pack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("packageReference", "MW1-BOX1"))))
                .andExpect(status().isOk());

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + ful1Id + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dispatchRecord.totalDispatchedQuantity").value(2));

        assertOrderStatus(orderId, "PARTIALLY_DISPATCHED");
        assertInventory(warehouseA1Id, variantId, "3.0000", "1.0000", "2.0000");

        // Staff W1 CANNOT create or view fulfillment for Warehouse A2 (warehouse isolation -> 403)
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("salesOrderId", orderId, "warehouseId", warehouseA2Id))))
                .andExpect(status().isForbidden());

        // Owner creates, picks, packs, dispatches Warehouse A2 fulfillment (qty 2)
        UUID ful2Id = createSimpleFulfillment(ownerAToken, orderId, warehouseA2Id, "FUL-MW2-" + s);
        UUID item2Id = getFirstTaskItemId(ownerAToken, ful2Id);
        completeFullHappyPath(ownerAToken, ful2Id, item2Id);

        assertInventory(warehouseA2Id, variantId, "3.0000", "0.0000", "3.0000");
        // WH1 still has 1 unit remaining from the shortage, so order stays PARTIALLY_DISPATCHED until remaining 1 is dispatched!
        assertOrderStatus(orderId, "PARTIALLY_DISPATCHED");

        // Fulfill remaining 1 unit from WH1 and dispatch -> Order becomes DISPATCHED!
        UUID ful3Id = createSimpleFulfillment(ownerAToken, orderId, warehouseA1Id, "FUL-MW3-" + s);
        UUID item3Id = getFirstTaskItemId(ownerAToken, ful3Id);
        completeFullHappyPath(ownerAToken, ful3Id, item3Id);

        assertOrderStatus(orderId, "DISPATCHED");
        assertInventory(warehouseA1Id, variantId, "2.0000", "0.0000", "2.0000");

        // Order progress endpoint reports accurate totals, and order pricing remained untouched
        mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/orders/" + orderId + "/progress")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("DISPATCHED"))
                .andExpect(jsonPath("$.data.totalOrderedQuantity").value(5))
                .andExpect(jsonPath("$.data.totalDispatchedQuantity").value(5))
                .andExpect(jsonPath("$.data.totalRemainingQuantity").value(0))
                .andExpect(jsonPath("$.data.fulfillments", hasSize(3)));

        MvcResult reloadOrder = mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(new BigDecimal(readJson(reloadOrder).get("data").get("totalPayableAmount").asString()))
                .isEqualByComparingTo(payableBefore);
    }

    @Test
    void serialBatchExpiryTracking_isPreservedThroughPickPackAndDispatch() throws Exception {
        String s = shortRand();
        UUID trackedVariantId = createVariant(ownerAToken, "FUL-SBE-" + s, true, true, true);
        LocalDate earlyExpiry = LocalDate.now(ZoneOffset.UTC).plusDays(15);
        LocalDate laterExpiry = LocalDate.now(ZoneOffset.UTC).plusDays(90);

        receiveDirect(warehouseA1Id, trackedVariantId, new BigDecimal("2"), new BigDecimal("400.00"),
                "BATCH-E-" + s, earlyExpiry, List.of("SN-E1-" + s, "SN-E2-" + s));
        receiveDirect(warehouseA1Id, trackedVariantId, new BigDecimal("2"), new BigDecimal("450.00"),
                "BATCH-L-" + s, laterExpiry, List.of("SN-L1-" + s, "SN-L2-" + s));

        UUID orderId = createOrder(ownerAToken, "ORD-SBE-" + s, warehouseA1Id, trackedVariantId, new BigDecimal("2"), true);
        UUID fulfillmentId = createSimpleFulfillment(ownerAToken, orderId, warehouseA1Id, "FUL-SBE-" + s);
        UUID itemId = getFirstTaskItemId(ownerAToken, fulfillmentId);

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/start-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        // Serial count mismatch rejected (422)
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "pickingTaskItemId", itemId,
                                "pickedQuantity", new BigDecimal("2"),
                                "pickedBatchNumber", "BATCH-E-" + s,
                                "pickedSerials", List.of("SN-E1-" + s)
                        ))))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("SERIAL_COUNT_MISMATCH"));

        // Pick with exact early batch and serials -> pack -> dispatch
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of(
                                "pickingTaskItemId", itemId,
                                "pickedQuantity", new BigDecimal("2"),
                                "pickedBatchNumber", "BATCH-E-" + s,
                                "pickedSerials", List.of("SN-E1-" + s, "SN-E2-" + s)
                        ))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pickingTask.items[0].pickedBatchNumber").value("BATCH-E-" + s))
                .andExpect(jsonPath("$.data.pickingTask.items[0].pickedSerials", hasSize(2)));

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/pack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        MvcResult dispatchRes = mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("DISPATCHED"))
                .andReturn();

        UUID movementId = UUID.fromString(
                readJson(dispatchRes).get("data").get("pickingTask").get("items").get(0).get("inventoryMovementId").asString()
        );
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            Map<String, Object> mov = jdbcTemplate.queryForMap(
                    "SELECT movement_type, batch_number, expiry_date, serial_numbers_json FROM inventory_movements WHERE id = ?",
                    movementId
            );
            assertThat(mov.get("movement_type")).isEqualTo("DISPATCH");
            assertThat(mov.get("batch_number")).isEqualTo("BATCH-E-" + s);
            assertThat(mov.get("expiry_date").toString()).isEqualTo(earlyExpiry.toString());
            assertThat(mov.get("serial_numbers_json").toString()).contains("SN-E1-" + s, "SN-E2-" + s);

            Integer dispatchedSerials = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM inventory_serial_items WHERE company_id = ? AND status = 'DISPATCHED' AND serial_number IN (?, ?)",
                    Integer.class, companyAId, "SN-E1-" + s, "SN-E2-" + s
            );
            assertThat(dispatchedSerials).isEqualTo(2);
        });
    }

    @Test
    void concurrencyRollbackTenantIsolationAndRbac_areStrictlyEnforced() throws Exception {
        String s = shortRand();
        UUID v1 = createVariant(ownerAToken, "FUL-CONC1-" + s, false, false, false);
        UUID v2 = createVariant(ownerAToken, "FUL-CONC2-" + s, false, false, false);
        receiveDirect(warehouseA1Id, v1, new BigDecimal("4"), new BigDecimal("80.00"), null, null, List.of());
        receiveDirect(warehouseA1Id, v2, new BigDecimal("4"), new BigDecimal("90.00"), null, null, List.of());

        // 1. Rollback test: 2-item order confirmed & packed; corrupt reservation on v2 before dispatch so item 2 fails
        MvcResult multiItemOrder = mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ord-rb-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "ORD-RB-" + s,
                                "orderSource", "INTERNAL_STAFF",
                                "customerId", customerAId,
                                "confirmImmediately", true,
                                "items", List.of(
                                        Map.of("productVariantId", v1, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("2")),
                                        Map.of("productVariantId", v2, "warehouseId", warehouseA1Id, "quantity", new BigDecimal("2"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID rbOrderId = UUID.fromString(readJson(multiItemOrder).get("data").get("id").asString());
        UUID rbFulId = createSimpleFulfillment(ownerAToken, rbOrderId, warehouseA1Id, "FUL-RB-" + s);

        MvcResult rbDetail = mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/" + rbFulId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode rbItems = readJson(rbDetail).get("data").get("pickingTask").get("items");

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + rbFulId + "/start-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + rbFulId + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(
                                Map.of("pickingTaskItemId", rbItems.get(0).get("id").asString(), "pickedQuantity", new BigDecimal("2")),
                                Map.of("pickingTaskItemId", rbItems.get(1).get("id").asString(), "pickedQuantity", new BigDecimal("2"))
                        )))))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + rbFulId + "/pack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        // Sabotage reserved_quantity on v2 at DB level so item 1 dispatches ok then item 2 fails
        transactionTemplate.executeWithoutResult(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            jdbcTemplate.update(
                    "UPDATE stock_reservation_items SET reserved_quantity = 0 WHERE company_id = ? AND product_variant_id = ?",
                    companyAId, v2
            );
        });

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + rbFulId + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().is(422));

        // Item 1 MUST remain completely rolled back (still onHand=4, reserved=2; fulfillment still PACKED; 0 dispatch records)
        assertInventory(warehouseA1Id, v1, "4.0000", "2.0000", "2.0000");
        mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/" + rbFulId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("PACKED"))
                .andExpect(jsonPath("$.data.dispatchRecord").doesNotExist());

        // Restore v2 reservation so cleanup/subsequent tests remain clean, and cancel rbFulId
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + rbFulId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "Aborted after shortage verification"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("CANCELLED"));

        // 2. Concurrent dispatch: 2 threads race to dispatch the same packed fulfillment -> 1 succeeds, 1 gets 409
        UUID v3 = createVariant(ownerAToken, "FUL-CONC3-" + s, false, false, false);
        receiveDirect(warehouseA1Id, v3, new BigDecimal("4"), new BigDecimal("85.00"), null, null, List.of());
        UUID cOrderId = createOrder(ownerAToken, "ORD-RACE-" + s, warehouseA1Id, v3, new BigDecimal("2"), true);
        UUID raceFulId = createSimpleFulfillment(ownerAToken, cOrderId, warehouseA1Id, "FUL-RACE-" + s);
        UUID raceItemId = getFirstTaskItemId(ownerAToken, raceFulId);

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + raceFulId + "/start-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + raceFulId + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of("pickingTaskItemId", raceItemId, "pickedQuantity", new BigDecimal("2")))))))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + raceFulId + "/pack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Integer>> tasks = List.of(
                concurrentDispatchCall(raceFulId, "DSP-RACE-1-" + s, ready, start),
                concurrentDispatchCall(raceFulId, "DSP-RACE-2-" + s, ready, start)
        );
        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> c : tasks) {
            futures.add(pool.submit(c));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();
        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdownNow();

        assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        assertInventory(warehouseA1Id, v3, "2.0000", "0.0000", "2.0000");

        // 3. Cross-company isolation (Company B sees 404 for Company A fulfillment) & RBAC permission checks
        mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/" + raceFulId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());

        // Cashier has ORDER_VIEW (can GET fulfillment & progress) but lacks FULFILLMENT_MANAGE (403 on mutations)
        mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/" + raceFulId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("salesOrderId", cOrderId, "warehouseId", warehouseA1Id))))
                .andExpect(status().isForbidden());
    }

    private Callable<Integer> concurrentDispatchCall(
            UUID fulfillmentId,
            String dispatchNumber,
            CountDownLatch ready,
            CountDownLatch start
    ) {
        return () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            return mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/dispatch")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                            .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("dispatchNumber", dispatchNumber))))
                    .andReturn()
                    .getResponse()
                    .getStatus();
        };
    }

    private UUID createSimpleFulfillment(String token, UUID orderId, UUID warehouseId, String fulfillmentNumber) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "salesOrderId", orderId,
                                "warehouseId", warehouseId,
                                "fulfillmentNumber", fulfillmentNumber
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("fulfillment").get("id").asString());
    }

    private UUID getFirstTaskItemId(String token, UUID fulfillmentId) throws Exception {
        MvcResult res = mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        return UUID.fromString(
                readJson(res).get("data").get("pickingTask").get("items").get(0).get("id").asString()
        );
    }

    private void completeFullHappyPath(String token, UUID fulfillmentId, UUID itemId) throws Exception {
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/start-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        MvcResult detailRes = mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        BigDecimal reqQty = new BigDecimal(
                readJson(detailRes).get("data").get("pickingTask").get("items").get(0).get("requestedQuantity").asString()
        );

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of("pickingTaskItemId", itemId, "pickedQuantity", reqQty))))))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/pack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fulfillment.status").value("DISPATCHED"));
    }

    private String idem() {
        return "idem-" + UUID.randomUUID();
    }

    private void assertInventory(
            UUID warehouseId,
            UUID variantId,
            String expectedOnHand,
            String expectedReserved,
            String expectedAvailable
    ) throws Exception {
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseId.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(new BigDecimal(expectedOnHand).doubleValue()))
                .andExpect(jsonPath("$.data.reservedQuantity").value(new BigDecimal(expectedReserved).doubleValue()))
                .andExpect(jsonPath("$.data.availableQuantity").value(new BigDecimal(expectedAvailable).doubleValue()));
    }

    private void assertOrderStatus(UUID orderId, String expectedStatus) throws Exception {
        mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value(expectedStatus));
    }

    private UUID createOrder(
            String token,
            String orderNumber,
            UUID warehouseId,
            UUID variantId,
            BigDecimal qty,
            boolean confirmImmediately
    ) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "ord-" + orderNumber)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", orderNumber,
                                "orderSource", "INTERNAL_STAFF",
                                "customerId", customerAId,
                                "confirmImmediately", confirmImmediately,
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

    private void receiveDirect(
            UUID warehouseId,
            UUID variantId,
            BigDecimal qty,
            BigDecimal unitCost,
            String batchNumber,
            LocalDate expiryDate,
            List<String> serialNumbers
    ) {
        inventoryOperationsPort.receiveStock(new ReceiveStockCommand(
                companyAId, warehouseId, variantId, qty, unitCost, "ETB", "GOODS_RECEIPT",
                batchNumber, null, expiryDate, serialNumbers, "GOODS_RECEIPT", null,
                "GRN-SEED", "Seed stock", null, "SYSTEM", "127.0.0.1"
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

    private UUID createCustomer(String token, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerType", "INDIVIDUAL", "customerName", name))))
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
                                "sellingPrice", new BigDecimal("500.00"),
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
