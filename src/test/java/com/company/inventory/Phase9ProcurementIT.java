package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.web.HttpHeaderConstants;
import com.company.inventory.identity.application.PlatformProvisioningPort;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL + MockMvc verification suite for Phase 9 Procurement & Purchasing:
 * purchase requests, configurable PO approval thresholds, segregation of duties,
 * historical price/description snapshots, partial/multiple goods receipts, inspection classifications,
 * over-receipt prevention, Inventory & FIFO costing integration, serial/batch/expiry tracking,
 * transactional rollback on downstream failure, concurrent receipt locking, idempotency, RBAC, and tenant isolation.
 */
@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase9ProcurementIT {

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

    private UUID companyAId;
    private UUID companyBId;
    private String ownerAToken;
    private String adminAToken;
    private String managerW1Token;
    private String staffW1Token;
    private String ownerBToken;

    private UUID warehouseA1Id;
    private UUID warehouseA2Id;
    private UUID warehouseB1Id;
    private UUID categoryAId;
    private UUID uomAId;
    private UUID supplierAId;
    private UUID supplierBId;

    @BeforeAll
    void setUpProcurementFixture() throws Exception {
        String s = shortRand();
        String superEmail = "p9-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase9 SuperAdmin", superEmail, STRONG_PASS);
        String superToken = loginInternal(superEmail, STRONG_PASS, null);

        companyAId = createCompany(superToken, "P9A-" + s, "Nile Trading PLC");
        companyBId = createCompany(superToken, "P9B-" + s, "Rift Valley Distributors");

        UUID ownerRoleId = roleId("COMPANY_OWNER");
        UUID adminRoleId = roleId("COMPANY_ADMINISTRATOR");
        UUID branchManagerRoleId = roleId("BRANCH_WAREHOUSE_MANAGER");
        UUID warehouseStaffRoleId = roleId("WAREHOUSE_STAFF");

        String ownerAEmail = "p9-owner-a-" + s + "@nile.et";
        String adminAEmail = "p9-admin-a-" + s + "@nile.et";
        String managerW1Email = "p9-mgr-w1-" + s + "@nile.et";
        String staffW1Email = "p9-staff-w1-" + s + "@nile.et";
        String ownerBEmail = "p9-owner-b-" + s + "@rift.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, STRONG_PASS, ownerRoleId);
        provisionUserWithMembership(companyAId, "Admin A", adminAEmail, STRONG_PASS, adminRoleId);
        UUID managerMembershipId = provisionUserWithMembership(
                companyAId, "Manager W1", managerW1Email, STRONG_PASS, branchManagerRoleId);
        UUID staffMembershipId = provisionUserWithMembership(
                companyAId, "Staff W1", staffW1Email, STRONG_PASS, warehouseStaffRoleId);
        provisionUserWithMembership(companyBId, "Owner B", ownerBEmail, STRONG_PASS, ownerRoleId);

        ownerAToken = loginInternal(ownerAEmail, STRONG_PASS, companyAId);
        adminAToken = loginInternal(adminAEmail, STRONG_PASS, companyAId);
        ownerBToken = loginInternal(ownerBEmail, STRONG_PASS, companyBId);

        UUID branchA1 = createBranch(ownerAToken, "BRA1-" + s, "Bole Branch");
        warehouseA1Id = createWarehouse(ownerAToken, branchA1, "WHA1-" + s, "Bole Receiving Warehouse");
        warehouseA2Id = createWarehouse(ownerAToken, branchA1, "WHA2-" + s, "Akaki Secondary Warehouse");

        UUID branchB1 = createBranch(ownerBToken, "BRB1-" + s, "Hawassa Branch");
        warehouseB1Id = createWarehouse(ownerBToken, branchB1, "WHB1-" + s, "Hawassa Warehouse");

        assignWarehouse(ownerAToken, managerMembershipId, warehouseA1Id);
        assignWarehouse(ownerAToken, staffMembershipId, warehouseA1Id);

        managerW1Token = loginInternal(managerW1Email, STRONG_PASS, companyAId);
        staffW1Token = loginInternal(staffW1Email, STRONG_PASS, companyAId);

        categoryAId = createCategory(ownerAToken, "ProcurementGoods-" + s);
        uomAId = createUom(ownerAToken, "Unit-" + s, "UNT-" + s);

        supplierAId = createSupplier(ownerAToken, "SUPA-" + s, "Ethio Imports Co");
        supplierBId = createSupplier(ownerBToken, "SUPB-" + s, "Hawassa Wholesale");
    }

    @Test
    void purchaseRequestLifecycleApprovalRejectionAndPartialFullPoConversionWorkEndToEnd() throws Exception {
        String s = shortRand();
        UUID variant1Id = createVariant(ownerAToken, "PRV1-" + s, false, false, false);
        UUID variant2Id = createVariant(ownerAToken, "PRV2-" + s, false, false, false);

        // Manager creates PR-1 for warehouse W1
        MvcResult createPrRes = mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr-create-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "requestNumber", "PR-" + s,
                                "warehouseId", warehouseA1Id,
                                "title", "Monthly Beverage Replenishment",
                                "justification", "Low safety stock in Bole",
                                "items", List.of(
                                        Map.of("productVariantId", variant1Id, "preferredSupplierId", supplierAId,
                                                "requestedQuantity", new BigDecimal("10"), "estimatedUnitPrice", new BigDecimal("120.00")),
                                        Map.of("productVariantId", variant2Id,
                                                "requestedQuantity", new BigDecimal("5"), "estimatedUnitPrice", new BigDecimal("80.00"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andReturn();
        UUID prId = UUID.fromString(readJson(createPrRes).get("data").get("id").asString());
        UUID prItem1Id = UUID.fromString(readJson(createPrRes).get("data").get("items").get(0).get("id").asString());
        UUID prItem2Id = UUID.fromString(readJson(createPrRes).get("data").get("items").get(1).get("id").asString());

        // Submit PR
        mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + prId + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr-sub-" + s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"));

        // Manager lacks PURCHASE_ORDER_APPROVE -> 403
        mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + prId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr-unauth-app-" + s))
                .andExpect(status().isForbidden());

        // Admin rejects PR with reason
        mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + prId + "/reject")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr-rej-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("reason", "Wait for supplier discount"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"))
                .andExpect(jsonPath("$.data.rejectionReason").value("Wait for supplier discount"));

        // Create second PR, submit, approve by Admin (different user -> allowed)
        MvcResult pr2Res = mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr2-create-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "requestNumber", "PR2-" + s,
                                "warehouseId", warehouseA1Id,
                                "title", "Urgent Stock Request",
                                "items", List.of(
                                        Map.of("productVariantId", variant1Id, "requestedQuantity", new BigDecimal("10"), "estimatedUnitPrice", new BigDecimal("120.00")),
                                        Map.of("productVariantId", variant2Id, "requestedQuantity", new BigDecimal("5"), "estimatedUnitPrice", new BigDecimal("80.00"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID pr2Id = UUID.fromString(readJson(pr2Res).get("data").get("id").asString());
        UUID pr2Item1Id = UUID.fromString(readJson(pr2Res).get("data").get("items").get(0).get("id").asString());
        UUID pr2Item2Id = UUID.fromString(readJson(pr2Res).get("data").get("items").get(1).get("id").asString());

        mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + pr2Id + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr2-sub-" + s))
                .andExpect(status().isOk());

        mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + pr2Id + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr2-app-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("notes", "Approved for split POs"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        // Partial conversion of PR2 (6 of 10 on line 1) -> PARTIALLY_CONVERTED
        mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + pr2Id + "/convert-to-po")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr2-conv1-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "poNumber", "PO-CONV1-" + s,
                                "supplierId", supplierAId,
                                "items", List.of(Map.of(
                                        "purchaseRequestItemId", pr2Item1Id,
                                        "quantity", new BigDecimal("6"),
                                        "unitPrice", new BigDecimal("115.00")
                                ))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.purchaseRequestId").value(pr2Id.toString()))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.totalAmount").value(690));

        MvcResult pr2ConvRes = mockMvc.perform(get(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + pr2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIALLY_CONVERTED"))
                .andReturn();
        JsonNode pr2Items = readJson(pr2ConvRes).get("data").get("items");
        assertThat(pr2Items).hasSize(2);
        for (JsonNode item : pr2Items) {
            if (pr2Item1Id.toString().equals(item.get("id").asString())) {
                assertThat(new BigDecimal(item.get("remainingConvertibleQuantity").asString()))
                        .isEqualByComparingTo("4");
            } else if (pr2Item2Id.toString().equals(item.get("id").asString())) {
                assertThat(new BigDecimal(item.get("remainingConvertibleQuantity").asString()))
                        .isEqualByComparingTo("5");
            }
        }

        // Convert remaining quantities cleanly -> CONVERTED
        mockMvc.perform(post(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + pr2Id + "/convert-to-po")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "pr2-conv2-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "poNumber", "PO-CONV2-" + s,
                                "supplierId", supplierAId
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.items", hasSize(2)));

        mockMvc.perform(get(ApiPaths.PURCHASE_REQUESTS_BASE + "/" + pr2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CONVERTED"));
    }

    @Test
    void purchaseOrderThresholdsSegregationSnapshotsAndZeroInventoryBeforeReceiptWorkEndToEnd() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "SNAP-" + s, false, false, false);

        // Map supplier product SKU & price
        mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE + "/" + supplierAId + "/products")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "productVariantId", variantId,
                                "supplierSku", "ETH-SUP-" + s,
                                "lastPurchasePrice", new BigDecimal("100.00"),
                                "isPreferredSupplier", true
                        ))))
                .andExpect(status().isCreated());

        // Configure policy: auto-approve below 500.00, forbid creator self-approval
        mockMvc.perform(put(ApiPaths.PROCUREMENT_POLICY_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "approvalRequired", true,
                                "autoApproveBelowAmount", new BigDecimal("500.00"),
                                "allowCreatorSelfApproval", false
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.autoApproveBelowAmount").value(500));

        // Create small PO (3 * 100 = 300 < 500) using default supplier product price
        MvcResult smallPoRes = mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-small-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "poNumber", "PO-SMALL-" + s,
                                "supplierId", supplierAId,
                                "warehouseId", warehouseA1Id,
                                "items", List.of(Map.of("productVariantId", variantId, "orderedQuantity", new BigDecimal("3")))
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.totalAmount").value(300))
                .andExpect(jsonPath("$.data.items[0].supplierSkuSnapshot").value("ETH-SUP-" + s))
                .andReturn();
        UUID smallPoId = UUID.fromString(readJson(smallPoRes).get("data").get("id").asString());

        // Submitting small PO auto-approves immediately under threshold policy
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + smallPoId + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-small-sub-" + s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.approvalHistory", hasSize(2)))
                .andExpect(jsonPath("$.data.approvalHistory[1].action").value("AUTO_APPROVED"));

        // Create large PO (10 * 100 = 1000 >= 500) by Owner A
        MvcResult largePoRes = mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-large-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "poNumber", "PO-LARGE-" + s,
                                "supplierId", supplierAId,
                                "warehouseId", warehouseA1Id,
                                "items", List.of(Map.of("productVariantId", variantId, "orderedQuantity", new BigDecimal("10"), "unitPrice", new BigDecimal("100.00")))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID largePoId = UUID.fromString(readJson(largePoRes).get("data").get("id").asString());

        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + largePoId + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-large-sub-" + s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_APPROVAL"));

        // Creator (Owner A) cannot self-approve -> 422 SELF_APPROVAL_NOT_ALLOWED
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + largePoId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-large-self-" + s))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("SELF_APPROVAL_NOT_ALLOWED"));

        // Admin A approves -> APPROVED
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + largePoId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-large-app-" + s))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"));

        // Inventory MUST remain 0 after PO creation and approval (no stock created before GRN)
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", variantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(0))
                .andExpect(jsonPath("$.data.availableQuantity").value(0));

        // Update catalog variant & supplier names AFTER PO creation -> PO snapshots stay immutable
        mockMvc.perform(patch(ApiPaths.VARIANTS_BASE + "/" + variantId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("variantName", "Renamed Variant Later", "sellingPrice", new BigDecimal("999.00")))))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE + "/" + largePoId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].variantNameSnapshot").value("SNAP-" + s + " Variant"))
                .andExpect(jsonPath("$.data.items[0].unitPrice").value(100));

        // Cancel small PO before any receipt
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + smallPoId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + managerW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-small-can-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("notes", "No longer needed"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
    }

    @Test
    void goodsReceivingInspectionDamagedQuarantinedBatchSerialFifoAndTrackingWorkEndToEnd() throws Exception {
        String s = shortRand();
        UUID batchVariantId = createVariant(ownerAToken, "GRN-B-" + s, false, true, true);
        UUID serialVariantId = createVariant(ownerAToken, "GRN-S-" + s, true, false, false);
        LocalDate expiry = LocalDate.now(ZoneOffset.UTC).plusDays(90);

        // Reset policy threshold for deterministic approval flow
        mockMvc.perform(put(ApiPaths.PROCUREMENT_POLICY_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("approvalRequired", true, "clearAutoApproveBelowAmount", true, "allowCreatorSelfApproval", false))))
                .andExpect(status().isOk());

        MvcResult poRes = mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-grn-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "poNumber", "PO-GRN-" + s,
                                "supplierId", supplierAId,
                                "warehouseId", warehouseA1Id,
                                "items", List.of(
                                        Map.of("productVariantId", batchVariantId, "orderedQuantity", new BigDecimal("10"), "unitPrice", new BigDecimal("250.00")),
                                        Map.of("productVariantId", serialVariantId, "orderedQuantity", new BigDecimal("2"), "unitPrice", new BigDecimal("1200.00"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID poId = UUID.fromString(readJson(poRes).get("data").get("id").asString());
        UUID poBatchItemId = UUID.fromString(readJson(poRes).get("data").get("items").get(0).get("id").asString());
        UUID poSerialItemId = UUID.fromString(readJson(poRes).get("data").get("items").get(1).get("id").asString());

        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-grn-sub-" + s))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-grn-app-" + s))
                .andExpect(status().isOk());

        // Warehouse Staff W1 inspects receivable PO details & item IDs without seeing commercial prices
        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders/" + poId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.unitPrice").doesNotExist())
                .andExpect(jsonPath("$.data.totalAmount").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].unitPrice").doesNotExist())
                .andExpect(jsonPath("$.data.items", hasSize(2)));

        // Missing discrepancyReason when damaged > 0 -> 422
        mockMvc.perform(post(ApiPaths.GOODS_RECEIPTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-missing-reason-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receiptNumber", "GRN-MISS-" + s,
                                "purchaseOrderId", poId,
                                "items", List.of(Map.of(
                                        "purchaseOrderItemId", poBatchItemId,
                                        "acceptedQuantity", new BigDecimal("2"),
                                        "damagedQuantity", new BigDecimal("1"),
                                        "batchNumber", "LOT-" + s,
                                        "expiryDate", expiry.toString()
                                ))
                        ))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("DISCREPANCY_REASON_REQUIRED"));

        // Receipt #1 by scoped Warehouse Staff on W1: partial delivery with accepted, damaged, quarantined, rejected, short
        mockMvc.perform(post(ApiPaths.GOODS_RECEIPTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-1-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receiptNumber", "GRN-1-" + s,
                                "purchaseOrderId", poId,
                                "supplierDeliveryNote", "DN-101",
                                "items", List.of(
                                        Map.of(
                                                "purchaseOrderItemId", poBatchItemId,
                                                "acceptedQuantity", new BigDecimal("4"),
                                                "damagedQuantity", new BigDecimal("1"),
                                                "quarantinedQuantity", new BigDecimal("1"),
                                                "rejectedQuantity", new BigDecimal("1"),
                                                "shortDeliveredQuantity", new BigDecimal("1"),
                                                "batchNumber", "LOT-P9-" + s,
                                                "expiryDate", expiry.toString(),
                                                "discrepancyReason", "1 crushed, 1 damp carton, 1 wrong SKU rejected, 1 short"
                                        ),
                                        Map.of(
                                                "purchaseOrderItemId", poSerialItemId,
                                                "acceptedQuantity", new BigDecimal("1"),
                                                "damagedQuantity", new BigDecimal("1"),
                                                "acceptedSerialNumbers", List.of("SN-OK-" + s),
                                                "damagedSerialNumbers", List.of("SN-DMG-" + s),
                                                "discrepancyReason", "1 device screen cracked in transit"
                                        )
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.inspectionStatus").value("PARTIAL_DISCREPANCY"))
                .andExpect(jsonPath("$.data.items[0].inspectionOutcome").value("MIXED"))
                .andExpect(jsonPath("$.data.items[0].unitCost").doesNotExist())
                .andExpect(jsonPath("$.data.items[1].inspectionOutcome").value("MIXED"));

        // Verify batch variant inventory: onHand=6, damaged=1, quarantined=1, available=4
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", batchVariantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(6))
                .andExpect(jsonPath("$.data.damagedQuantity").value(1))
                .andExpect(jsonPath("$.data.quarantinedQuantity").value(1))
                .andExpect(jsonPath("$.data.availableQuantity").value(4));

        // Verify serial variant inventory: onHand=2, damaged=1, available=1, and serial states preserved
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", serialVariantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.onHandQuantity").value(2))
                .andExpect(jsonPath("$.data.damagedQuantity").value(1))
                .andExpect(jsonPath("$.data.availableQuantity").value(1));

        // Verify FIFO cost layer created for batch variant at PO unit price 250.00 (qty 6);
        // WAREHOUSE_STAFF lacks INVENTORY_COST_VIEW and is rejected (403).
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", batchVariantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", batchVariantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[0].sourceType").value("GOODS_RECEIPT"))
                .andExpect(jsonPath("$.data.items[0].unitCost").value(250))
                .andExpect(jsonPath("$.data.items[0].remainingQuantity").value(6));

        // PO tracking: PARTIALLY_RECEIVED (batch ordered=10, received=6, outstanding=4; serial received=2, outstanding=0)
        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/tracking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIALLY_RECEIVED"))
                .andExpect(jsonPath("$.data.totalOrderedQuantity").value(12))
                .andExpect(jsonPath("$.data.totalReceivedQuantity").value(8))
                .andExpect(jsonPath("$.data.totalOutstandingQuantity").value(4))
                .andExpect(jsonPath("$.data.totalRejectedQuantity").value(1))
                .andExpect(jsonPath("$.data.totalShortDeliveredQuantity").value(1))
                .andExpect(jsonPath("$.data.receipts", hasSize(1)));

        // Duplicate receiptNumber -> 409 Conflict
        mockMvc.perform(post(ApiPaths.GOODS_RECEIPTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-dup-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receiptNumber", "GRN-1-" + s,
                                "purchaseOrderId", poId,
                                "items", List.of(Map.of(
                                        "purchaseOrderItemId", poBatchItemId,
                                        "acceptedQuantity", new BigDecimal("1"),
                                        "batchNumber", "LOT-P9-" + s,
                                        "expiryDate", expiry.toString()
                                ))
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_RECEIPT_NUMBER"));

        // Over-receipt (5 > 4 remaining) -> 422 OVER_RECEIPT_NOT_ALLOWED
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/receipts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-over-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receiptNumber", "GRN-OVER-" + s,
                                "items", List.of(Map.of(
                                        "purchaseOrderItemId", poBatchItemId,
                                        "acceptedQuantity", new BigDecimal("5"),
                                        "batchNumber", "LOT-P9-" + s,
                                        "expiryDate", expiry.toString()
                                ))
                        ))))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("OVER_RECEIPT_NOT_ALLOWED"));

        // Receipt #2 (via PO alias endpoint) completes remaining 4 accepted units + verifies idempotency replay
        Map<String, Object> finalReceiptPayload = Map.of(
                "receiptNumber", "GRN-2-" + s,
                "supplierDeliveryNote", "DN-102",
                "items", List.of(Map.of(
                        "purchaseOrderItemId", poBatchItemId,
                        "acceptedQuantity", new BigDecimal("4"),
                        "batchNumber", "LOT-P9-" + s,
                        "expiryDate", expiry.toString()
                ))
        );
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/receipts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-2-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(finalReceiptPayload)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "false"))
                .andExpect(jsonPath("$.data.inspectionStatus").value("ACCEPTED"));

        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/receipts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-2-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(finalReceiptPayload)))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "true"));

        // PO is now RECEIVED with 0 outstanding
        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/tracking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.totalOutstandingQuantity").value(0))
                .andExpect(jsonPath("$.data.receipts", hasSize(2)));

        // Cancel after receipt -> 422 CANNOT_CANCEL_RECEIVED_PO
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/cancel")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-can-fail-" + s))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.errors[0].code").value("CANNOT_CANCEL_RECEIVED_PO"));

        // Resolving 1 quarantined unit via Phase 8 RESTORE_AVAILABLE brings available from 8 -> 9
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/adjustments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "adj-quar-res-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "warehouseId", warehouseA1Id,
                                "productVariantId", batchVariantId,
                                "adjustmentType", "RESTORE_AVAILABLE",
                                "sourcePool", "QUARANTINED",
                                "quantity", new BigDecimal("1"),
                                "batchNumber", "LOT-P9-" + s,
                                "reasonCode", "QC_PASSED",
                                "reasonNotes", "Lab inspection cleared wet carton"
                        ))))
                .andExpect(status().isCreated());

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA1Id.toString())
                        .param("productVariantId", batchVariantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.quarantinedQuantity").value(0))
                .andExpect(jsonPath("$.data.availableQuantity").value(9));
    }

    @Test
    void rollbackOnInventoryFailureConcurrentReceivingWarehouseAuthzAndTenantIsolation() throws Exception {
        String s = shortRand();
        UUID serialVariantId = createVariant(ownerAToken, "RB-S-" + s, true, false, false);
        UUID stdVariantId = createVariant(ownerAToken, "CONC-" + s, false, false, false);

        // 1. Transaction rollback test: existing serial causes Inventory 409 during GRN -> GRN and PO remain uncommitted
        MvcResult poSerialRes = mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-rb-1-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "poNumber", "PO-RB-" + s,
                                "supplierId", supplierAId,
                                "warehouseId", warehouseA1Id,
                                "items", List.of(Map.of("productVariantId", serialVariantId, "orderedQuantity", new BigDecimal("2"), "unitPrice", new BigDecimal("150.00")))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID poSerialId = UUID.fromString(readJson(poSerialRes).get("data").get("id").asString());
        UUID poSerialItemId = UUID.fromString(readJson(poSerialRes).get("data").get("items").get(0).get("id").asString());
        submitAndApproveByAdmin(poSerialId, "rb1-" + s);

        // Receive 1st unit with SN-EXIST
        mockMvc.perform(post(ApiPaths.GOODS_RECEIPTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-rb-ok-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receiptNumber", "GRN-RB-OK-" + s,
                                "purchaseOrderId", poSerialId,
                                "items", List.of(Map.of(
                                        "purchaseOrderItemId", poSerialItemId,
                                        "acceptedQuantity", new BigDecimal("1"),
                                        "acceptedSerialNumbers", List.of("SN-EXIST-" + s)
                                ))
                        ))))
                .andExpect(status().isCreated());

        // Second receipt reuses SN-EXIST -> fails in Inventory -> entire transaction rolls back (GRN-RB-FAIL not saved!)
        mockMvc.perform(post(ApiPaths.GOODS_RECEIPTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-rb-fail-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receiptNumber", "GRN-RB-FAIL-" + s,
                                "purchaseOrderId", poSerialId,
                                "items", List.of(Map.of(
                                        "purchaseOrderItemId", poSerialItemId,
                                        "acceptedQuantity", new BigDecimal("1"),
                                        "acceptedSerialNumbers", List.of("SN-EXIST-" + s)
                                ))
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_SERIAL_NUMBER"));

        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poSerialId + "/tracking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalReceivedQuantity").value(1))
                .andExpect(jsonPath("$.data.receipts", hasSize(1)));

        // 2. Warehouse-scoped authorization & cross-tenant isolation
        MvcResult poW2Res = mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "po-w2-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "poNumber", "PO-W2-" + s,
                                "supplierId", supplierAId,
                                "warehouseId", warehouseA2Id,
                                "items", List.of(Map.of("productVariantId", stdVariantId, "orderedQuantity", new BigDecimal("5"), "unitPrice", new BigDecimal("80.00")))
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID poW2Id = UUID.fromString(readJson(poW2Res).get("data").get("id").asString());
        UUID poW2ItemId = UUID.fromString(readJson(poW2Res).get("data").get("items").get(0).get("id").asString());
        submitAndApproveByAdmin(poW2Id, "w2-" + s);

        // Staff W1 can list & inspect receivable W1 POs without unit prices,
        // CANNOT browse broad /purchase-orders (403) or /purchase-requests (403),
        // and CANNOT inspect or receive against W2 POs (403).
        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders")
                        .param("warehouseId", warehouseA1Id.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders")
                        .param("warehouseId", warehouseA2Id.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders/" + poW2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(get(ApiPaths.PURCHASE_REQUESTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isForbidden());

        mockMvc.perform(post(ApiPaths.GOODS_RECEIPTS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "grn-w2-unauth-" + s)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receiptNumber", "GRN-W2-UNAUTH-" + s,
                                "purchaseOrderId", poW2Id,
                                "warehouseId", warehouseA2Id,
                                "items", List.of(Map.of("purchaseOrderItemId", poW2ItemId, "acceptedQuantity", new BigDecimal("1")))
                        ))))
                .andExpect(status().isForbidden());

        // Company B cannot view Company A POs or Goods Receipts (404 / empty list)
        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poW2Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE)
                        .param("warehouseId", warehouseA1Id.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));

        // 3. Concurrent goods receipt test: two threads compete to receive 4 units on a PO of qty=5 -> exactly 1 succeeds, 1 fails with 422!
        submitAndApproveConcurrentOverReceiptCheck(s, stdVariantId, poW2Id, poW2ItemId);
    }

    private void submitAndApproveConcurrentOverReceiptCheck(
            String s,
            UUID stdVariantId,
            UUID poW2Id,
            UUID poW2ItemId
    ) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < 2; i++) {
            final int idx = i;
            tasks.add(() -> {
                ready.countDown();
                go.await(5, TimeUnit.SECONDS);
                return mockMvc.perform(post(ApiPaths.GOODS_RECEIPTS_BASE)
                                .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                                .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "conc-grn-" + idx + "-" + s)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json(Map.of(
                                        "receiptNumber", "GRN-CONC-" + idx + "-" + s,
                                        "purchaseOrderId", poW2Id,
                                        "items", List.of(Map.of(
                                                "purchaseOrderItemId", poW2ItemId,
                                                "acceptedQuantity", new BigDecimal("4")
                                        ))
                                ))))
                        .andReturn().getResponse().getStatus();
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        go.countDown();

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> f : futures) {
            statuses.add(f.get(15, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(201, 422);

        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/availability")
                        .param("warehouseId", warehouseA2Id.toString())
                        .param("productVariantId", stdVariantId.toString())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.availableQuantity").value(4));
    }

    private void submitAndApproveByAdmin(UUID poId, String tag) throws Exception {
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/submit")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "sub-" + tag))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + poId + "/approve")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, "app-" + tag))
                .andExpect(status().isOk());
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

    private void assignWarehouse(String token, UUID membershipId, UUID warehouseId) throws Exception {
        mockMvc.perform(post(ApiPaths.LOCATIONS_BASE + "/assignments")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "membershipId", membershipId,
                                "assignmentType", "WAREHOUSE",
                                "warehouseId", warehouseId
                        ))))
                .andExpect(status().isCreated());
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

    private UUID createSupplier(String token, String code, String name) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.SUPPLIERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("supplierCode", code, "supplierName", name))))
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
                                "sellingPrice", new BigDecimal("350.00"),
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

