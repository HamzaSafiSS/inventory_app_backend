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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL + MockMvc verification suite for Phase 13 Returns and Refund Management:
 * return ceiling against dispatched quantity, approval and inspection gating, resaleable restocking
 * at the original consumed FIFO cost, damaged/quarantined rejection from sellable availability,
 * refund recording bounded by eligible paid amounts, duplicate/invalid return protection,
 * cross-company isolation, permission boundaries, and audit trails.
 */
@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase13ReturnsIT {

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
    private String staffW1Token;
    private String cashierAToken;
    private String ownerBToken;
    private UUID warehouseA1Id;
    private UUID categoryAId;
    private UUID uomAId;
    private UUID customerAId;

    @BeforeAll
    void setUpFixture() throws Exception {
        String s = shortRand();
        String superEmail = "p13-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase13 SuperAdmin", superEmail, STRONG_PASS);
        String superToken = loginInternal(superEmail, STRONG_PASS, null);

        companyAId = createCompany(superToken, "P13A-" + s, "Abay Retail PLC");
        companyBId = createCompany(superToken, "P13B-" + s, "Awash Retail PLC");

        UUID ownerRoleId = roleId("COMPANY_OWNER");
        UUID cashierRoleId = roleId("SALES_STAFF_CASHIER");
        UUID warehouseStaffRoleId = roleId("WAREHOUSE_STAFF");

        String ownerAEmail = "p13-owner-a-" + s + "@abay.et";
        String staffW1Email = "p13-staff-w1-" + s + "@abay.et";
        String cashierAEmail = "p13-cashier-a-" + s + "@abay.et";
        String ownerBEmail = "p13-owner-b-" + s + "@awash.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, ownerRoleId);
        UUID staffW1MembershipId = provisionUserWithMembership(companyAId, "Staff W1", staffW1Email, warehouseStaffRoleId);
        UUID cashierMembershipId = provisionUserWithMembership(companyAId, "Cashier A", cashierAEmail, cashierRoleId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, ownerRoleId);

        ownerAToken = loginInternal(ownerAEmail, STRONG_PASS, companyAId);
        ownerBToken = loginInternal(ownerBEmail, STRONG_PASS, companyBId);

        UUID branchA1 = createBranch(ownerAToken, "P13BR-" + s, "Merkato Branch");
        warehouseA1Id = createWarehouse(ownerAToken, branchA1, "P13WH-" + s, "Merkato Returns WH");

        mockMvc.perform(post(ApiPaths.LOCATIONS_BASE + "/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "membershipId", staffW1MembershipId,
                                "assignmentType", "WAREHOUSE",
                                "warehouseId", warehouseA1Id
                        ))))
                .andExpect(status().isCreated());
        staffW1Token = loginInternal(staffW1Email, STRONG_PASS, companyAId);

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

        categoryAId = createCategory(ownerAToken, "Home Goods-" + s);
        uomAId = createUom(ownerAToken, "Piece-" + s, "PC-" + s);
        customerAId = createCustomer(ownerAToken, "Selamawit Bekele");
    }

    @Test
    void fullAndPartialReturn_restocksAtOriginalFifoCost_thenRefundRecordsAndCompletesReturn() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant("P13-MAIN-" + s, new BigDecimal("700.00"));
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("10"), new BigDecimal("400.00"));

        UUID orderId = createOrder("SO-P13-MAIN-" + s, variantId, new BigDecimal("5"));
        UUID fulfillmentId = createSimpleFulfillment(orderId, warehouseA1Id, "FUL-P13-MAIN-" + s);
        completeAndDispatchFulfillment(fulfillmentId);

        JsonNode order = getOrder(orderId);
        UUID orderItemId = UUID.fromString(order.get("items").get(0).get("id").asString());
        BigDecimal totalPayable = new BigDecimal(order.get("totalPayableAmount").asString());

        assertInventory(warehouseA1Id, variantId, "5", "0", "5");

        // ---- Create a partial return of 2 of 5 dispatched units ----
        UUID returnId = createReturn("RET-P13-MAIN-" + s, orderId, orderItemId, new BigDecimal("2"), "UNOPENED");
        mockMvc.perform(get(ApiPaths.RETURNS_BASE + "/" + returnId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.returnRequest.returnStatus").value("REQUESTED"))
                .andExpect(jsonPath("$.data.returnRequest.orderNumberSnapshot").value("SO-P13-MAIN-" + s));

        // Inspection before approval must be refused
        UUID returnItemId = returnItemId(returnId);
        mockMvc.perform(post(ApiPaths.RETURNS_BASE + "/" + returnId + "/inspect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(inspectLine(returnItemId, "2", "2", "0", "0", "0", "RESTOCK"))))))
                .andExpect(status().isUnprocessableEntity());

        approveReturn(returnId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.returnRequest.returnStatus").value("APPROVED"));

        inspectReturn(returnId, returnItemId, "2", "2", "0", "0", "0", "RESTOCK")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.returnRequest.returnStatus").value("INSPECTED"))
                .andExpect(jsonPath("$.data.items[0].receivedQuantity").value(2.0))
                .andExpect(jsonPath("$.data.items[0].restockedQuantity").value(2.0));

        // Resaleable goods return to sellable availability: 5 on hand after dispatch + 2 restocked
        assertInventory(warehouseA1Id, variantId, "7", "0", "7");

        // Return progress recorded against the original order line
        BigDecimal returnedQty = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT returned_quantity FROM sales_order_items WHERE id = ?",
                    BigDecimal.class, orderItemId);
        });
        assertThat(returnedQty).isEqualByComparingTo("2");

        // RETURN_RECEIPT movement and RETURN_RESTOCK FIFO layer at the original consumed cost
        Integer receipts = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM inventory_movements WHERE company_id = ? AND movement_type = 'RETURN_RECEIPT' AND reference_id = ?",
                    Integer.class, companyAId, returnId);
        });
        assertThat(receipts).isEqualTo(1);

        BigDecimal layerCost = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT unit_cost FROM fifo_cost_layers WHERE company_id = ? AND product_variant_id = ? AND source_type = 'RETURN_RESTOCK' ORDER BY created_at DESC LIMIT 1",
                    BigDecimal.class, companyAId, variantId);
        });
        assertThat(layerCost).isEqualByComparingTo("400.00");

        BigDecimal layerQty = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT remaining_quantity FROM fifo_cost_layers WHERE company_id = ? AND product_variant_id = ? AND source_type = 'RETURN_RESTOCK' ORDER BY created_at DESC LIMIT 1",
                    BigDecimal.class, companyAId, variantId);
        });
        assertThat(layerQty).isEqualByComparingTo("2");

        // The restock layer references the inspected return item as its cost source
        UUID layerSourceRef = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT source_reference_id FROM fifo_cost_layers WHERE company_id = ? AND product_variant_id = ? AND source_type = 'RETURN_RESTOCK' ORDER BY created_at DESC LIMIT 1",
                    UUID.class, companyAId, variantId);
        });
        assertThat(layerSourceRef).isEqualTo(returnItemId);

        // Lineage: the restock layer points back to the single original layer consumed by the sale
        UUID returnedLayerOrigin = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT origin_cost_layer_id FROM fifo_cost_layers WHERE company_id = ? AND product_variant_id = ? AND source_type = 'RETURN_RESTOCK' ORDER BY created_at DESC LIMIT 1",
                    UUID.class, companyAId, variantId);
        });
        UUID saleLayerId = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT id FROM fifo_cost_layers WHERE company_id = ? AND product_variant_id = ? AND source_type = 'GOODS_RECEIPT' ORDER BY created_at ASC LIMIT 1",
                    UUID.class, companyAId, variantId);
        });
        assertThat(returnedLayerOrigin).isEqualTo(saleLayerId);

        UUID storedReturnItemLayer = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT original_cost_layer_id FROM return_items WHERE id = ?",
                    UUID.class, returnItemId);
        });
        assertThat(storedReturnItemLayer).isEqualTo(saleLayerId);

        // ---- Refund is bounded by the paid amount and records without external transfer ----
        payOrder("PAY-P13-MAIN-" + s, orderId, totalPayable);

        MvcResult refundRes = mockMvc.perform(post(ApiPaths.REFUNDS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "returnRequestId", returnId,
                                "refundReference", "RFD-P13-MAIN-" + s,
                                "paymentReference", "BANK-TX-" + s,
                                "items", List.of(Map.of(
                                        "returnItemId", returnItemId,
                                        "quantity", new BigDecimal("2"),
                                        "productAmount", new BigDecimal("1400.00")
                                ))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.refund.refundStatus").value("PENDING"))
                .andExpect(jsonPath("$.data.refund.refundAmount").value(1400.0))
                .andReturn();
        UUID refundId = UUID.fromString(readJson(refundRes).get("data").get("refund").get("id").asString());

        mockMvc.perform(post(ApiPaths.REFUNDS_BASE + "/" + refundId + "/record")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("paymentReference", "BANK-TX-" + s, "notes", "Settled externally"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refund.refundStatus").value("RECORDED"))
                .andExpect(jsonPath("$.data.refund.returnRequestId").value(returnId.toString()));

        mockMvc.perform(get(ApiPaths.RETURNS_BASE + "/" + returnId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.returnRequest.returnStatus").value("COMPLETED"));

        // Refund line relationships and remaining eligible amount after the recorded refund
        MvcResult refundDetailRes = mockMvc.perform(get(ApiPaths.REFUNDS_BASE + "/" + refundId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.refund.returnRequestId").value(returnId.toString()))
                .andExpect(jsonPath("$.data.refund.salesOrderId").value(orderId.toString()))
                .andExpect(jsonPath("$.data.items[0].returnItemId").value(returnItemId.toString()))
                .andExpect(jsonPath("$.data.items[0].quantity").value(2.0))
                .andReturn();
        BigDecimal remainingRefundable = new BigDecimal(
                readJson(refundDetailRes).get("data").get("remainingRefundableAmount").asString());
        assertThat(remainingRefundable)
                .isEqualByComparingTo(totalPayable.subtract(new BigDecimal("1400.00")));

        // ---- Return ceiling: 3 units remain returnable (5 dispatched - 2 returned) ----
        mockMvc.perform(post(ApiPaths.RETURNS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnBody("RET-P13-OVER-" + s, orderId, orderItemId, new BigDecimal("4"))))
                .andExpect(status().isUnprocessableEntity());

        createReturn("RET-P13-REM-" + s, orderId, orderItemId, new BigDecimal("3"), "OPENED");
        // The remaining 3 are now reserved by an open request, so another request is rejected
        mockMvc.perform(post(ApiPaths.RETURNS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnBody("RET-P13-EXTRA-" + s, orderId, orderItemId, new BigDecimal("1"))))
                .andExpect(status().isUnprocessableEntity());

        // Duplicate return numbers are rejected
        mockMvc.perform(post(ApiPaths.RETURNS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(returnBody("RET-P13-MAIN-" + s, orderId, orderItemId, new BigDecimal("1"))))
                .andExpect(status().isConflict());

        // Audit trail
        Integer auditCount = transactionTemplate.execute(status -> {
            setCompanyContext();
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM audit_events WHERE company_id = ? AND action IN ('RETURN_REQUESTED', 'RETURN_APPROVED', 'RETURN_INSPECTED', 'REFUND_CREATED', 'REFUND_RECORDED')",
                    Integer.class, companyAId);
        });
        assertThat(auditCount).isGreaterThanOrEqualTo(5);
    }

    @Test
    void damagedAndQuarantinedGoods_areNotSellable_whileRejectedGoodsDoNotTouchInventory() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant("P13-DMG-" + s, new BigDecimal("500.00"));
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("10"), new BigDecimal("250.00"));
        UUID orderId = createOrder("SO-P13-DMG-" + s, variantId, new BigDecimal("4"));
        UUID fulfillmentId = createSimpleFulfillment(orderId, warehouseA1Id, "FUL-P13-DMG-" + s);
        completeAndDispatchFulfillment(fulfillmentId);
        UUID orderItemId = UUID.fromString(getOrder(orderId).get("items").get(0).get("id").asString());

        assertInventory(warehouseA1Id, variantId, "6", "0", "6");

        UUID returnId = createReturn("RET-P13-DMG-" + s, orderId, orderItemId, new BigDecimal("2"), "DAMAGED");
        approveReturn(returnId).andExpect(status().isOk());
        UUID returnItemId = returnItemId(returnId);
        inspectReturn(returnId, returnItemId, "2", "0", "1", "1", "0", "MIXED")
                .andExpect(status().isOk());

        // Damaged + quarantined units increase on-hand custody but never sellable availability
        assertInventory(warehouseA1Id, variantId, "8", "0", "6");

        // A rejected-only inspection leaves physical inventory untouched
        UUID return2 = createReturn("RET-P13-REJ-" + s, orderId, orderItemId, new BigDecimal("1"), "DEFECTIVE");
        approveReturn(return2).andExpect(status().isOk());
        inspectReturn(return2, returnItemId(return2), "1", "0", "0", "0", "1", "REJECTED")
                .andExpect(status().isOk());
        assertInventory(warehouseA1Id, variantId, "8", "0", "6");

        // Inspection is terminal per return request
        mockMvc.perform(post(ApiPaths.RETURNS_BASE + "/" + return2 + "/inspect")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(inspectLine(returnItemId(return2), "1", "1", "0", "0", "0", "RESTOCK"))))))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void permissionsAndTenantIsolation_areEnforcedForReturnsAndRefunds() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant("P13-AUTH-" + s, new BigDecimal("300.00"));
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("5"), new BigDecimal("150.00"));
        UUID orderId = createOrder("SO-P13-AUTH-" + s, variantId, new BigDecimal("2"));
        UUID fulfillmentId = createSimpleFulfillment(orderId, warehouseA1Id, "FUL-P13-AUTH-" + s);
        completeAndDispatchFulfillment(fulfillmentId);
        UUID orderItemId = UUID.fromString(getOrder(orderId).get("items").get(0).get("id").asString());

        // Warehouse staff can request and inspect returns but cannot approve them
        UUID returnId = createReturnWithToken(staffW1Token, "RET-P13-AUTH-" + s, orderId, orderItemId, new BigDecimal("1"));
        mockMvc.perform(post(ApiPaths.RETURNS_BASE + "/" + returnId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isForbidden());

        approveReturn(returnId).andExpect(status().isOk());
        inspectReturn(returnId, returnItemId(returnId), "1", "1", "0", "0", "0", "RESTOCK")
                .andExpect(status().isOk());

        // Cashier has create/view but not approve
        UUID return2 = createReturnWithToken(cashierAToken, "RET-P13-CASH-" + s, orderId, orderItemId, new BigDecimal("1"));
        mockMvc.perform(post(ApiPaths.RETURNS_BASE + "/" + return2 + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isForbidden());

        // Cross-company isolation for returns and refunds
        mockMvc.perform(get(ApiPaths.RETURNS_BASE + "/" + returnId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(ApiPaths.RETURNS_BASE + "/" + returnId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(ApiPaths.RETURNS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mockMvc.perform(get(ApiPaths.REFUNDS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void refundsAreBoundedByEligiblePaidAmounts() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant("P13-PAY-" + s, new BigDecimal("500.00"));
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("5"), new BigDecimal("100.00"));
        UUID orderId = createOrder("SO-P13-PAY-" + s, variantId, new BigDecimal("2"));
        UUID fulfillmentId = createSimpleFulfillment(orderId, warehouseA1Id, "FUL-P13-PAY-" + s);
        completeAndDispatchFulfillment(fulfillmentId);
        JsonNode order = getOrder(orderId);
        UUID orderItemId = UUID.fromString(order.get("items").get(0).get("id").asString());
        BigDecimal totalPayable = new BigDecimal(order.get("totalPayableAmount").asString());

        UUID returnId = createReturn("RET-P13-PAY-" + s, orderId, orderItemId, new BigDecimal("1"), "UNOPENED");
        approveReturn(returnId).andExpect(status().isOk());
        UUID returnItemId = returnItemId(returnId);
        inspectReturn(returnId, returnItemId, "1", "1", "0", "0", "0", "RESTOCK")
                .andExpect(status().isOk());

        BigDecimal partialPaid = new BigDecimal("100.00");
        payOrder("PAY-P13-PART-" + s, orderId, partialPaid);

        // Refund above the amount actually received for the order is refused
        mockMvc.perform(post(ApiPaths.REFUNDS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "returnRequestId", returnId,
                                "refundReference", "RFD-P13-PART-" + s,
                                "items", List.of(Map.of(
                                        "returnItemId", returnItemId,
                                        "quantity", new BigDecimal("1"),
                                        "productAmount", new BigDecimal("400.00")
                                ))
                        ))))
                .andExpect(status().isUnprocessableEntity());

        // After the outstanding balance is collected, the same refund becomes eligible
        payOrder("PAY-P13-REST-" + s, orderId, totalPayable.subtract(partialPaid));
        mockMvc.perform(post(ApiPaths.REFUNDS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "returnRequestId", returnId,
                                "refundReference", "RFD-P13-FULL-" + s,
                                "items", List.of(Map.of(
                                        "returnItemId", returnItemId,
                                        "quantity", new BigDecimal("1"),
                                        "productAmount", new BigDecimal("400.00")
                                ))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.refund.refundStatus").value("PENDING"));
    }

    // ------------------------------------------------------------------
    // Return and refund helpers
    // ------------------------------------------------------------------

    private UUID createReturn(String returnNumber, UUID orderId, UUID orderItemId, BigDecimal qty, String condition)
            throws Exception {
        return createReturnWithToken(ownerAToken, returnNumber, orderId, orderItemId, qty, condition);
    }

    private UUID createReturnWithToken(
            String token,
            String returnNumber,
            UUID orderId,
            UUID orderItemId,
            BigDecimal qty
    ) throws Exception {
        return createReturnWithToken(token, returnNumber, orderId, orderItemId, qty, "UNOPENED");
    }

    private UUID createReturnWithToken(
            String token,
            String returnNumber,
            UUID orderId,
            UUID orderItemId,
            BigDecimal qty,
            String condition
    ) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.RETURNS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "salesOrderId", orderId,
                                "returnNumber", returnNumber,
                                "returnReason", "Customer reported an issue with the delivered item",
                                "items", List.of(Map.of(
                                        "salesOrderItemId", orderItemId,
                                        "quantity", qty,
                                        "returnCondition", condition
                                ))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("returnRequest").get("id").asString());
    }

    private String returnBody(String returnNumber, UUID orderId, UUID orderItemId, BigDecimal qty) {
        return json(Map.of(
                "salesOrderId", orderId,
                "returnNumber", returnNumber,
                "returnReason", "Customer reported an issue with the delivered item",
                "items", List.of(Map.of(
                        "salesOrderItemId", orderItemId,
                        "quantity", qty,
                        "returnCondition", "UNOPENED"
                ))
        ));
    }

    private org.springframework.test.web.servlet.ResultActions approveReturn(UUID returnId) throws Exception {
        return mockMvc.perform(post(ApiPaths.RETURNS_BASE + "/" + returnId + "/approve")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()));
    }

    private org.springframework.test.web.servlet.ResultActions inspectReturn(
            UUID returnId,
            UUID returnItemId,
            String received,
            String restocked,
            String damaged,
            String quarantined,
            String rejected,
            String disposition
    ) throws Exception {
        return mockMvc.perform(post(ApiPaths.RETURNS_BASE + "/" + returnId + "/inspect")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("items", List.of(inspectLine(
                        returnItemId, received, restocked, damaged, quarantined, rejected, disposition))))));
    }

    private Map<String, Object> inspectLine(
            UUID returnItemId,
            String received,
            String restocked,
            String damaged,
            String quarantined,
            String rejected,
            String disposition
    ) {
        return Map.of(
                "returnItemId", returnItemId,
                "receivedQuantity", new BigDecimal(received),
                "restockedQuantity", new BigDecimal(restocked),
                "damagedQuantity", new BigDecimal(damaged),
                "quarantinedQuantity", new BigDecimal(quarantined),
                "rejectedQuantity", new BigDecimal(rejected),
                "disposition", disposition
        );
    }

    private UUID returnItemId(UUID returnId) throws Exception {
        MvcResult res = mockMvc.perform(get(ApiPaths.RETURNS_BASE + "/" + returnId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("items").get(0).get("id").asString());
    }

    private void payOrder(String paymentNumber, UUID orderId, BigDecimal amount) throws Exception {
        mockMvc.perform(post(ApiPaths.PAYMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "paymentNumber", paymentNumber,
                                "customerId", customerAId,
                                "paymentMethod", "CASH",
                                "currency", "ETB",
                                "amount", amount,
                                "allocations", List.of(Map.of(
                                        "salesOrderId", orderId,
                                        "allocatedAmount", amount
                                ))
                        ))))
                .andExpect(status().isCreated());
    }

    // ------------------------------------------------------------------
    // Order and fulfillment helpers
    // ------------------------------------------------------------------

    private JsonNode getOrder(UUID orderId) throws Exception {
        MvcResult res = mockMvc.perform(get(ApiPaths.ORDERS_BASE + "/" + orderId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andReturn();
        return readJson(res).get("data");
    }

    private UUID createOrder(String orderNumber, UUID variantId, BigDecimal qty) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", orderNumber,
                                "orderSource", "INTERNAL_STAFF",
                                "customerId", customerAId,
                                "confirmImmediately", true,
                                "items", List.of(Map.of(
                                        "productVariantId", variantId,
                                        "warehouseId", warehouseA1Id,
                                        "quantity", qty
                                ))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
    }

    private UUID createSimpleFulfillment(UUID orderId, UUID warehouseId, String fulfillmentNumber) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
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

    private void completeAndDispatchFulfillment(UUID fulfillmentId) throws Exception {
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/start-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        MvcResult detailRes = mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode item = readJson(detailRes).get("data").get("pickingTask").get("items").get(0);
        UUID itemId = UUID.fromString(item.get("id").asString());
        BigDecimal reqQty = new BigDecimal(item.get("requestedQuantity").asString());

        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/complete-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("items", List.of(Map.of("pickingTaskItemId", itemId, "pickedQuantity", reqQty))))))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/pack")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/dispatch")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());
    }

    private void receiveDirect(UUID warehouseId, UUID variantId, BigDecimal qty, BigDecimal unitCost) {
        inventoryOperationsPort.receiveStock(new ReceiveStockCommand(
                companyAId, warehouseId, variantId, qty, unitCost, "ETB", "GOODS_RECEIPT",
                null, null, null, List.of(), "GOODS_RECEIPT", null,
                "GRN-P13-SEED", "Seed stock", null, "SYSTEM", "127.0.0.1"
        ));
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

    // ------------------------------------------------------------------
    // Identity and catalog helpers
    // ------------------------------------------------------------------

    private void setCompanyContext() {
        jdbcTemplate.queryForObject(
                "SELECT set_config('app.current_company_id', ?, true)",
                String.class,
                companyAId.toString()
        );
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

    private UUID createVariant(String sku, BigDecimal sellingPrice) throws Exception {
        MvcResult prodRes = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("categoryId", categoryAId, "productName", "Product " + sku))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID productId = UUID.fromString(readJson(prodRes).get("data").get("id").asString());

        MvcResult varRes = mockMvc.perform(post(ApiPaths.PRODUCTS_BASE + "/" + productId + "/variants")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "sku", sku,
                                "variantName", sku + " Variant",
                                "sellingPrice", sellingPrice,
                                "unitOfMeasureId", uomAId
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

    private String idem() {
        return "idem-" + UUID.randomUUID();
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
