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
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end PostgreSQL + MockMvc verification suite for Phase 12 Delivery & Shipment Management:
 * dispatched fulfillment prerequisite, address preservation, delivery personnel assignment/reassignment
 * and role eligibility, personnel-scoped authorization, repeated attempts and failure reasons without
 * order auto-cancellation, PoD validation, multi-shipment delivery completion with zero duplicate
 * inventory deduction, duplicate completion protection, customer portal tracking isolation,
 * cross-company isolation, and audit event trails.
 */
@PostgresIntegrationTest
@Import(TestAuthNotificationConfig.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Phase12DeliveryIT {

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
    private UUID staffW1MembershipId;
    private String driver1Token;
    private UUID driver1MembershipId;
    private String driver2Token;
    private UUID driver2MembershipId;
    private String ownerBToken;
    private UUID ownerBMembershipId;

    private UUID warehouseA1Id;
    private UUID warehouseA2Id;
    private UUID categoryAId;
    private UUID uomAId;
    private UUID customerAId;
    private UUID customerAOtherId;
    private String portalTokenA;
    private String portalTokenOther;

    @BeforeAll
    void setUpFixture() throws Exception {
        String s = shortRand();
        String superEmail = "p12-super-" + s + "@platform.et";
        platformProvisioningPort.provisionSuperAdmin("Phase12 SuperAdmin", superEmail, STRONG_PASS);
        String superToken = loginInternal(superEmail, STRONG_PASS, null);

        companyAId = createCompany(superToken, "P12A-" + s, "Blue Nile Logistics PLC");
        companyBId = createCompany(superToken, "P12B-" + s, "Omo Trading PLC");

        UUID ownerRoleId = roleId("COMPANY_OWNER");
        UUID cashierRoleId = roleId("SALES_STAFF_CASHIER");
        UUID warehouseStaffRoleId = roleId("WAREHOUSE_STAFF");
        UUID deliveryRoleId = roleId("DELIVERY_PERSONNEL");

        String ownerAEmail = "p12-owner-a-" + s + "@bluenile.et";
        String cashierAEmail = "p12-cashier-a-" + s + "@bluenile.et";
        String staffW1Email = "p12-staff-w1-" + s + "@bluenile.et";
        String driver1Email = "p12-driver1-" + s + "@bluenile.et";
        String driver2Email = "p12-driver2-" + s + "@bluenile.et";
        String ownerBEmail = "p12-owner-b-" + s + "@omo.et";

        provisionUserWithMembership(companyAId, "Owner A", ownerAEmail, STRONG_PASS, ownerRoleId);
        UUID cashierMembershipId = provisionUserWithMembership(
                companyAId, "Cashier A", cashierAEmail, STRONG_PASS, cashierRoleId);
        staffW1MembershipId = provisionUserWithMembership(
                companyAId, "Staff W1", staffW1Email, STRONG_PASS, warehouseStaffRoleId);
        driver1MembershipId = provisionUserWithMembership(
                companyAId, "Driver Kebede", driver1Email, STRONG_PASS, deliveryRoleId);
        driver2MembershipId = provisionUserWithMembership(
                companyAId, "DriverDawit", driver2Email, STRONG_PASS, deliveryRoleId);
        ownerBMembershipId = provisionUserWithMembership(
                companyBId, "Owner B", ownerBEmail, STRONG_PASS, ownerRoleId);

        ownerAToken = loginInternal(ownerAEmail, STRONG_PASS, companyAId);
        ownerBToken = loginInternal(ownerBEmail, STRONG_PASS, companyBId);
        driver1Token = loginInternal(driver1Email, STRONG_PASS, companyAId);
        driver2Token = loginInternal(driver2Email, STRONG_PASS, companyAId);

        UUID branchA1 = createBranch(ownerAToken, "BRA1-" + s, "Bole Branch");
        warehouseA1Id = createWarehouse(ownerAToken, branchA1, "WHA1-" + s, "Bole Dispatch WH");
        warehouseA2Id = createWarehouse(ownerAToken, branchA1, "WHA2-" + s, "Kaliti Dispatch WH");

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
                                "membershipId", staffW1MembershipId,
                                "assignmentType", "WAREHOUSE",
                                "warehouseId", warehouseA1Id
                        ))))
                .andExpect(status().isCreated());
        staffW1Token = loginInternal(staffW1Email, STRONG_PASS, companyAId);

        categoryAId = createCategory(ownerAToken, "Electronics-" + s);
        uomAId = createUom(ownerAToken, "Box-" + s, "BX-" + s);
        customerAId = createCustomerWithDefaultAddress(ownerAToken, "Selamawit Bekele", "Bole Medhanialem Street 42, Addis Ababa");
        customerAOtherId = createCustomerWithDefaultAddress(ownerAToken, "Other Buyer", "Kazanchis Ave 10, Addis Ababa");

        String portalEmailA = "p12-portal-a-" + s + "@gmail.com";
        String portalEmailOther = "p12-portal-other-" + s + "@gmail.com";
        UUID portalAccA = registerPortalAccount("Selamawit Portal", portalEmailA);
        UUID portalAccOther = registerPortalAccount("Other Portal", portalEmailOther);

        mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerAId + "/portal-links")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerAccountId", portalAccA))))
                .andExpect(status().isCreated());

        mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerAOtherId + "/portal-links")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerAccountId", portalAccOther))))
                .andExpect(status().isCreated());

        portalTokenA = loginPortal(portalEmailA);
        portalTokenOther = loginPortal(portalEmailOther);
    }

    @Test
    void fullDeliveryLifecycle_fromDispatchedFulfillmentThroughPod_doesNotRedeductStockAndExposesSafePortalTracking() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "DLV-MAIN-" + s, new BigDecimal("700.00"));
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("10"), new BigDecimal("400.00"));
        receiveDirect(warehouseA2Id, variantId, new BigDecimal("10"), new BigDecimal("420.00"));

        // Customer Portal Order split across WH1 (2 units) and WH2 (3 units) -> total 5 ordered
        UUID addressId = createCustomerAddress(ownerAToken, customerAId, "Mexico Square Building 3, Addis Ababa");
        MvcResult portalOrderRes = mockMvc.perform(post(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "orderNumber", "PO-DLV-" + s,
                                "customerId", customerAId,
                                "deliveryAddressId", addressId,
                                "confirmImmediately", true,
                                "items", List.of(
                                        Map.of("productVariantId", variantId, "preferredWarehouseId", warehouseA1Id, "quantity", new BigDecimal("2")),
                                        Map.of("productVariantId", variantId, "preferredWarehouseId", warehouseA2Id, "quantity", new BigDecimal("3"))
                                )
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andReturn();
        UUID orderId = UUID.fromString(readJson(portalOrderRes).get("data").get("id").asString());

        // Create Fulfillment F1 (still PENDING - NOT dispatched)
        UUID ful1Id = createSimpleFulfillment(ownerAToken, orderId, warehouseA1Id, "FUL-DLV1-" + s);

        // Reject shipment creation BEFORE dispatch (422 FULFILLMENT_NOT_DISPATCHED)
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fulfillmentId", ful1Id))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("FULFILLMENT_NOT_DISPATCHED"));

        // Pick, pack, and dispatch F1 (WH1: onHand drops 10 -> 8, reserved 2 -> 0)
        completeAndDispatchFulfillment(ownerAToken, ful1Id);
        assertInventory(warehouseA1Id, variantId, "8.0000", "0.0000", "8.0000");

        // Also dispatch F2 from WH2 (WH2: onHand drops 10 -> 7, reserved 3 -> 0; order becomes DISPATCHED)
        UUID ful2Id = createSimpleFulfillment(ownerAToken, orderId, warehouseA2Id, "FUL-DLV2-" + s);
        completeAndDispatchFulfillment(ownerAToken, ful2Id);
        assertInventory(warehouseA2Id, variantId, "7.0000", "0.0000", "7.0000");
        assertOrderStatus(orderId, "DISPATCHED");

        // Snapshot of movements count before deliveries so we prove zero inventory deductions during delivery
        Integer movementsBeforeDelivery = transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM inventory_movements WHERE company_id = ? AND product_variant_id = ?",
                    Integer.class, companyAId, variantId
            );
        });

        // Create Shipment #1 for F1 (captures "Mexico Square Building 3, Addis Ababa")
        MvcResult createDlv1 = mockMvc.perform(post(ApiPaths.DELIVERIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fulfillmentId", ful1Id,
                                "deliveryNumber", "DLV-1-" + s,
                                "trackingNumber", "TRK-1-" + s,
                                "notes", "Internal courier note: fragile dock"
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.delivery.deliveryStatus").value("PENDING"))
                .andExpect(jsonPath("$.data.delivery.deliveryAddressSnapshot").value("Ethiopia, Addis Ababa, Bole, Mexico Square Building 3, Addis Ababa"))
                .andReturn();
        UUID dlv1Id = UUID.fromString(readJson(createDlv1).get("data").get("delivery").get("id").asString());
        String originalAddressSnapshot = readJson(createDlv1).get("data").get("delivery").get("deliveryAddressSnapshot").asString();

        // Duplicate active delivery for same fulfillment rejected (409 DUPLICATE_DELIVERY_FOR_FULFILLMENT)
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fulfillmentId", ful1Id))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DUPLICATE_DELIVERY_FOR_FULFILLMENT"));

        // Customer updates address later -> Shipment #1 retains historical snapshot!
        createCustomerAddress(ownerAToken, customerAId, "New Relocated Address 99");
        mockMvc.perform(get(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.delivery.deliveryAddressSnapshot").value(originalAddressSnapshot));

        // Reject assigning non-DELIVERY_PERSONNEL (staffW1MembershipId) or cross-company membership (ownerBMembershipId)
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/assign")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("deliveryPersonnelMembershipId", staffW1MembershipId))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_DELIVERY_PERSONNEL_ROLE"));

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/assign")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("deliveryPersonnelMembershipId", ownerBMembershipId))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("INVALID_DELIVERY_PERSONNEL"));

        // Assign Driver 2 then reassign Driver 1 -> assignment history shows REASSIGNED + ACTIVE
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/assign")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("deliveryPersonnelMembershipId", driver2MembershipId, "notes", "First assignment"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.delivery.deliveryStatus").value("ASSIGNED"));

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/assign")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("deliveryPersonnelMembershipId", driver1MembershipId, "notes", "Handed over to Driver 1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.delivery.assignedPersonnelMembershipId").value(driver1MembershipId.toString()))
                .andExpect(jsonPath("$.data.assignments", hasSize(2)))
                .andExpect(jsonPath("$.data.assignments[0].assignmentStatus").value("REASSIGNED"))
                .andExpect(jsonPath("$.data.assignments[1].assignmentStatus").value("ACTIVE"));

        // Driver 2 CANNOT view or start Driver 1's shipment anymore (403 DELIVERY_ACCESS_DENIED)
        mockMvc.perform(get(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver2Token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("DELIVERY_ACCESS_DENIED"));

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/start")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver2Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("DELIVERY_ACCESS_DENIED"));

        // Driver 1 starts transit (ASSIGNED -> OUT_FOR_DELIVERY) and completes with PoD validation
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/start")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("targetStatus", "OUT_FOR_DELIVERY", "notes", "Out on morning route"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.delivery.deliveryStatus").value("OUT_FOR_DELIVERY"));

        // PoD validation rejects missing evidence (signatureReference & photoReference both absent -> 422 POD_EVIDENCE_REQUIRED)
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("receivedByName", "Selamawit Bekele"))))
                .andExpect(status().is(422))
                .andExpect(jsonPath("$.errors[0].code").value("POD_EVIDENCE_REQUIRED"));

        // Valid Proof of Delivery completes Shipment #1; order stays DISPATCHED because Shipment #2 (WH2) is still not delivered
        String completeKey1 = "dlv1-complete-" + s;
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, completeKey1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receivedByName", "Selamawit Bekele",
                                "signatureReference", "SIG-DLV1-" + s,
                                "photoReference", "PHOTO-DLV1-" + s,
                                "confirmationNotes", "Handed to receptionist"
                        ))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "false"))
                .andExpect(jsonPath("$.data.delivery.deliveryStatus").value("DELIVERED"))
                .andExpect(jsonPath("$.data.proofOfDelivery.receivedByName").value("Selamawit Bekele"))
                .andExpect(jsonPath("$.data.proofOfDelivery.signatureReference").value("SIG-DLV1-" + s));
        assertOrderStatus(orderId, "DISPATCHED");

        // Duplicate completion: replays with Idempotency-Key; returns 409 DELIVERY_ALREADY_COMPLETED without key
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, completeKey1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receivedByName", "Selamawit Bekele",
                                "signatureReference", "SIG-DLV1-" + s,
                                "photoReference", "PHOTO-DLV1-" + s,
                                "confirmationNotes", "Handed to receptionist"
                        ))))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaderConstants.IDEMPOTENCY_REPLAYED_HEADER, "true"));

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv1Id + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receivedByName", "Selamawit Bekele",
                                "signatureReference", "SIG-DUP"
                        ))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errors[0].code").value("DELIVERY_ALREADY_COMPLETED"));

        // Create Shipment #2 assigned directly to Driver 2, start, and complete -> Order transitions DISPATCHED -> DELIVERED!
        MvcResult createDlv2 = mockMvc.perform(post(ApiPaths.DELIVERIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fulfillmentId", ful2Id,
                                "deliveryNumber", "DLV-2-" + s,
                                "trackingNumber", "TRK-2-" + s,
                                "deliveryPersonnelMembershipId", driver2MembershipId
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.delivery.deliveryStatus").value("ASSIGNED"))
                .andReturn();
        UUID dlv2Id = UUID.fromString(readJson(createDlv2).get("data").get("delivery").get("id").asString());

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv2Id + "/start")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver2Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlv2Id + "/complete")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver2Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "receivedByName", "Selamawit Bekele",
                                "photoReference", "PHOTO-DLV2-" + s
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.delivery.deliveryStatus").value("DELIVERED"));

        assertOrderStatus(orderId, "DELIVERED");

        // Inventory MUST remain completely untouched (zero new movements, same WH1=8 & WH2=7 balances)
        assertInventory(warehouseA1Id, variantId, "8.0000", "0.0000", "8.0000");
        assertInventory(warehouseA2Id, variantId, "7.0000", "0.0000", "7.0000");
        Integer movementsAfterDelivery = transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM inventory_movements WHERE company_id = ? AND product_variant_id = ?",
                    Integer.class, companyAId, variantId
            );
        });
        assertThat(movementsAfterDelivery).isEqualTo(movementsBeforeDelivery);

        // Customer Portal Tracking: linked customer accesses tracking (NO internal employee IDs, driver memberships, or internal notes exposed)
        MvcResult trackingRes = mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + orderId + "/tracking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderStatus").value("DELIVERED"))
                .andExpect(jsonPath("$.data.shipments", hasSize(2)))
                .andExpect(jsonPath("$.data.shipments[0].proofOfDelivery.receivedByName").value("Selamawit Bekele"))
                .andReturn();
        String trackingBody = trackingRes.getResponse().getContentAsString();
        assertThat(trackingBody).doesNotContain(driver1MembershipId.toString());
        assertThat(trackingBody).doesNotContain(driver2MembershipId.toString());
        assertThat(trackingBody).doesNotContain("Internal courier note");

        // Unrelated portal user CANNOT track customerA's order (404)
        mockMvc.perform(get(ApiPaths.CUSTOMER_PORTAL_BASE + "/orders/" + orderId + "/tracking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + portalTokenOther))
                .andExpect(status().isNotFound());
    }

    @Test
    void repeatedDeliveryAttemptsAndFailures_preserveOrderAndAuditHistory_andEnforceIsolation() throws Exception {
        String s = shortRand();
        UUID variantId = createVariant(ownerAToken, "DLV-FAIL-" + s, new BigDecimal("300.00"));
        receiveDirect(warehouseA1Id, variantId, new BigDecimal("5"), new BigDecimal("120.00"));

        UUID orderId = createOrder(ownerAToken, "ORD-FAIL-" + s, warehouseA1Id, variantId, new BigDecimal("2"), true);
        UUID fulId = createSimpleFulfillment(ownerAToken, orderId, warehouseA1Id, "FUL-FAIL-" + s);
        completeAndDispatchFulfillment(ownerAToken, fulId);

        MvcResult createDlv = mockMvc.perform(post(ApiPaths.DELIVERIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "fulfillmentId", fulId,
                                "deliveryNumber", "DLV-F-" + s,
                                "trackingNumber", "TRK-F-" + s,
                                "deliveryPersonnelMembershipId", driver1MembershipId
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID dlvId = UUID.fromString(readJson(createDlv).get("data").get("delivery").get("id").asString());

        // Start transit -> Attempt #1 (CUSTOMER_UNAVAILABLE) -> Attempt #2 (RESCHEDULED) -> Fail delivery
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlvId + "/start")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlvId + "/attempts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "attemptStatus", "CUSTOMER_UNAVAILABLE",
                                "failureReason", "Gate locked, phone unreachable",
                                "notes", "Left missed-delivery card"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.delivery.deliveryStatus").value("ATTEMPTED"))
                .andExpect(jsonPath("$.data.attempts", hasSize(1)))
                .andExpect(jsonPath("$.data.attempts[0].attemptNumber").value(1));

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlvId + "/attempts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "attemptStatus", "ADDRESS_NOT_FOUND",
                                "failureReason", "Building demolished / address unreachable"
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attempts", hasSize(2)))
                .andExpect(jsonPath("$.data.attempts[1].attemptNumber").value(2));

        // Blank failureReason rejected on /fail (400)
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlvId + "/fail")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("failureReason", "  "))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE + "/" + dlvId + "/fail")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "failureReason", "Unable to reach recipient after 2 attempts",
                                "returnedToSender", false
                        ))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.delivery.deliveryStatus").value("FAILED"))
                .andExpect(jsonPath("$.data.delivery.failureReason").value("Unable to reach recipient after 2 attempts"));

        // Failed delivery MUST NOT auto-cancel SalesOrder or touch inventory
        assertOrderStatus(orderId, "DISPATCHED");
        assertInventory(warehouseA1Id, variantId, "3.0000", "0.0000", "3.0000");

        // Role & tenant checks:
        // 1. Driver 1 list sees dlvId; Driver 2 list does NOT see dlvId
        mockMvc.perform(get(ApiPaths.DELIVERIES_BASE)
                        .param("search", "DLV-F-" + s)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver1Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(1)));

        mockMvc.perform(get(ApiPaths.DELIVERIES_BASE)
                        .param("search", "DLV-F-" + s)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + driver2Token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items", hasSize(0)));

        // 2. Cashier can read deliveries (DELIVERY_VIEW), CANNOT create or assign (403); Warehouse Staff lacks DELIVERY_* (403); Company B gets 404
        mockMvc.perform(get(ApiPaths.DELIVERIES_BASE + "/" + dlvId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken))
                .andExpect(status().isOk());
        mockMvc.perform(post(ApiPaths.DELIVERIES_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + cashierAToken)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("fulfillmentId", fulId))))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.DELIVERIES_BASE + "/" + dlvId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + staffW1Token))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.DELIVERIES_BASE + "/" + dlvId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + ownerBToken))
                .andExpect(status().isNotFound());

        // Audit events recorded for delivery actions
        Integer auditCount = transactionTemplate.execute(status -> {
            jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyAId.toString());
            return jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM audit_events WHERE company_id = ? AND entity_id = ? AND action IN ('DELIVERY_CREATED', 'DELIVERY_ASSIGNED', 'DELIVERY_STARTED', 'DELIVERY_ATTEMPT_RECORDED', 'DELIVERY_FAILED')",
                    Integer.class, companyAId, dlvId
            );
        });
        assertThat(auditCount).isGreaterThanOrEqualTo(5);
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

    private void completeAndDispatchFulfillment(String token, UUID fulfillmentId) throws Exception {
        mockMvc.perform(post(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId + "/start-picking")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem()))
                .andExpect(status().isOk());

        MvcResult detailRes = mockMvc.perform(get(ApiPaths.FULFILLMENTS_BASE + "/" + fulfillmentId)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode item = readJson(detailRes).get("data").get("pickingTask").get("items").get(0);
        UUID itemId = UUID.fromString(item.get("id").asString());
        BigDecimal reqQty = new BigDecimal(item.get("requestedQuantity").asString());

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
                        .header(HttpHeaderConstants.IDEMPOTENCY_KEY_HEADER, idem())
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

    private void receiveDirect(UUID warehouseId, UUID variantId, BigDecimal qty, BigDecimal unitCost) {
        inventoryOperationsPort.receiveStock(new ReceiveStockCommand(
                companyAId, warehouseId, variantId, qty, unitCost, "ETB", "GOODS_RECEIPT",
                null, null, null, List.of(), "GOODS_RECEIPT", null,
                "GRN-SEED", "Seed stock", null, "SYSTEM", "127.0.0.1"
        ));
    }

    private UUID createCustomerWithDefaultAddress(String token, String name, String street) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("customerType", "INDIVIDUAL", "customerName", name))))
                .andExpect(status().isCreated())
                .andReturn();
        UUID custId = UUID.fromString(readJson(res).get("data").get("id").asString());
        createCustomerAddress(token, custId, street);
        return custId;
    }

    private UUID createCustomerAddress(String token, UUID customerId, String street) throws Exception {
        MvcResult res = mockMvc.perform(post(ApiPaths.CUSTOMERS_BASE + "/" + customerId + "/addresses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "addressType", "DELIVERY",
                                "country", "Ethiopia",
                                "city", "Addis Ababa",
                                "subCity", "Bole",
                                "street", street,
                                "isDefault", true
                        ))))
                .andExpect(status().isCreated())
                .andReturn();
        return UUID.fromString(readJson(res).get("data").get("id").asString());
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

    private UUID createVariant(String token, String sku, BigDecimal sellingPrice) throws Exception {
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
