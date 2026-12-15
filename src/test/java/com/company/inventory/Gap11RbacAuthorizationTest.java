package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.idempotency.IdempotencyService;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.config.AppProperties;
import com.company.inventory.common.config.SecurityConfig;
import com.company.inventory.common.exception.GlobalExceptionHandler;
import com.company.inventory.common.web.CompanyContextFilter;
import com.company.inventory.common.web.CorrelationIdFilter;
import com.company.inventory.costing.api.CostingController;
import com.company.inventory.costing.application.CostingPort;
import com.company.inventory.identity.infrastructure.AuthorizationGuard;
import com.company.inventory.inventory.api.InventoryController;
import com.company.inventory.inventory.api.StockTransferController;
import com.company.inventory.inventory.application.InventoryService;
import com.company.inventory.inventory.application.StockTransferService;
import com.company.inventory.procurement.api.GoodsReceiptController;
import com.company.inventory.procurement.api.PurchaseOrderController;
import com.company.inventory.procurement.api.PurchaseRequestController;
import com.company.inventory.procurement.application.GoodsReceiptService;
import com.company.inventory.procurement.application.GoodsReceiptService.ReceivablePurchaseOrderDetailView;
import com.company.inventory.procurement.application.PurchaseOrderService;
import com.company.inventory.procurement.application.PurchaseRequestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        CostingController.class,
        InventoryController.class,
        StockTransferController.class,
        GoodsReceiptController.class,
        PurchaseOrderController.class,
        PurchaseRequestController.class
})
@Import({
        SecurityConfig.class,
        AuthorizationGuard.class,
        GlobalExceptionHandler.class,
        CorrelationIdFilter.class,
        CompanyContextFilter.class
})
@EnableConfigurationProperties(AppProperties.class)
@TestPropertySource(properties = {
        "app.name=Enterprise Inventory RBAC Test",
        "app.default-currency=ETB",
        "app.cors.allowed-origins[0]=http://localhost:5173",
        "app.open-api.enabled=false",
        "app.open-api.title=Test API",
        "app.open-api.version=v1",
        "app.open-api.description=Test",
        "app.pagination.default-size=20",
        "app.pagination.max-size=100",
        "app.idempotency.ttl-hours=24"
})
class Gap11RbacAuthorizationTest {

    private static final UUID COMPANY_ID = UUID.fromString("00000000-0000-0000-0000-000000000010");
    private static final UUID BRANCH_ID = UUID.fromString("00000000-0000-0000-0000-000000000020");
    private static final UUID WAREHOUSE_1 = UUID.fromString("00000000-0000-0000-0000-000000000031");
    private static final UUID WAREHOUSE_2 = UUID.fromString("00000000-0000-0000-0000-000000000032");
    private static final UUID PO_W1_ID = UUID.fromString("00000000-0000-0000-0000-000000000041");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CostingPort costingPort;

    @MockitoBean
    private InventoryService inventoryService;

    @MockitoBean
    private StockTransferService stockTransferService;

    @MockitoBean
    private GoodsReceiptService goodsReceiptService;

    @MockitoBean
    private PurchaseOrderService purchaseOrderService;

    @MockitoBean
    private PurchaseRequestService purchaseRequestService;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @Test
    void denyByDefaultRejectsUnauthenticatedCustomerAndPlatformWithoutCompanyMembership() throws Exception {
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("UNAUTHORIZED"));

        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("UNAUTHORIZED"));

        AuthenticatedPrincipal customer = new AuthenticatedPrincipal(
                UUID.randomUUID(), "cust@mail.et", "Customer", "CUSTOMER_PORTAL",
                UUID.randomUUID(), null, null, Set.of("CUSTOMER"), Set.of(), Set.of(), Set.of(), false
        );
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/balances").with(authFor(customer)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("FORBIDDEN"));
        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders").with(authFor(customer)))
                .andExpect(status().isForbidden());

        AuthenticatedPrincipal superAdmin = new AuthenticatedPrincipal(
                UUID.randomUUID(), "root@platform.et", "Super Admin", "SUPER_ADMIN",
                UUID.randomUUID(), null, null, Set.of("SUPER_ADMINISTRATOR"),
                Set.of("PLATFORM_COMPANY_VIEW", "PLATFORM_COMPANY_CREATE"), Set.of(), Set.of(), false
        );
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers").with(authFor(superAdmin)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE).with(authFor(superAdmin)))
                .andExpect(status().isForbidden());
    }

    @Test
    void cashierCanCheckStockAvailabilityButCannotAccessCostingOrReceivingEndpoints() throws Exception {
        when(inventoryService.listBalances(any(), any(), any(), any()))
                .thenReturn(PagedResponse.from(Page.empty()));
        when(stockTransferService.listTransfers(any(), any(), any(), any(), any()))
                .thenReturn(PagedResponse.from(Page.empty()));

        AuthenticatedPrincipal cashier = new AuthenticatedPrincipal(
                UUID.randomUUID(),
                "cashier@acme.et",
                "Cashier",
                "INTERNAL_USER",
                UUID.randomUUID(),
                COMPANY_ID,
                UUID.randomUUID(),
                Set.of("SALES_STAFF_CASHIER"),
                Set.of("PRODUCT_VIEW", "INVENTORY_VIEW", "ORDER_VIEW", "ORDER_CREATE", "PAYMENT_RECORD"),
                Set.of(),
                Set.of(),
                true
        );

        // Allowed: stock balances and transfer tracking views
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/balances").with(authFor(cashier)))
                .andExpect(status().isOk());
        mockMvc.perform(get(ApiPaths.STOCK_TRANSFERS_BASE).with(authFor(cashier)))
                .andExpect(status().isOk());

        // Forbidden: costing endpoints now require INVENTORY_COST_VIEW
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers").with(authFor(cashier)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("FORBIDDEN"));
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/transactions").with(authFor(cashier)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("FORBIDDEN"));

        // Forbidden: purchasing & goods receiving endpoints
        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders").with(authFor(cashier)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE).with(authFor(cashier)))
                .andExpect(status().isForbidden());
    }

    @Test
    void warehouseStaffCanReadScopedReceivableOrdersWithoutBroadPurchaseOrderOrOtherWarehouseAccess() throws Exception {
        when(goodsReceiptService.listReceivableOrders(any(), any(), any(), any(), any()))
                .thenReturn(PagedResponse.from(Page.empty()));
        when(goodsReceiptService.getReceivableOrder(any(), eq(PO_W1_ID)))
                .thenReturn(new ReceivablePurchaseOrderDetailView(
                        PO_W1_ID,
                        COMPANY_ID,
                        "PO-2026-100",
                        UUID.randomUUID(),
                        WAREHOUSE_1,
                        "SUP-01",
                        "Ethio Imports",
                        LocalDate.of(2026, 12, 20),
                        "APPROVED",
                        "Deliver at Gate B",
                        List.of(new GoodsReceiptService.ReceivablePurchaseOrderItemView(
                                UUID.randomUUID(),
                                UUID.randomUUID(),
                                "LAP-01",
                                "SUP-LAP-01",
                                "ThinkPad",
                                "16GB",
                                new BigDecimal("10.0000"),
                                BigDecimal.ZERO,
                                new BigDecimal("10.0000"),
                                BigDecimal.ZERO,
                                BigDecimal.ZERO,
                                null
                        )),
                        Instant.now()
                ));
        when(costingPort.listCostLayers(any(), any(), any(), any(), any()))
                .thenReturn(PagedResponse.from(Page.empty()));

        AuthenticatedPrincipal warehouseStaffW1 = new AuthenticatedPrincipal(
                UUID.randomUUID(),
                "staff-w1@acme.et",
                "Warehouse Staff W1",
                "INTERNAL_USER",
                UUID.randomUUID(),
                COMPANY_ID,
                UUID.randomUUID(),
                Set.of("WAREHOUSE_STAFF"),
                Set.of(
                        "WAREHOUSE_VIEW",
                        "PRODUCT_VIEW",
                        "GOODS_RECEIPT_CREATE",
                        "INVENTORY_VIEW",
                        "INVENTORY_ADJUST",
                        "INVENTORY_COUNT",
                        "FULFILLMENT_MANAGE"
                ),
                Set.of(BRANCH_ID),
                Set.of(WAREHOUSE_1),
                false
        );

        // Allowed: receivable purchase orders within assigned warehouse W1 (no prices exposed)
        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders")
                        .param("warehouseId", WAREHOUSE_1.toString())
                        .with(authFor(warehouseStaffW1)))
                .andExpect(status().isOk());

        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders/" + PO_W1_ID)
                        .with(authFor(warehouseStaffW1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.poNumber").value("PO-2026-100"))
                .andExpect(jsonPath("$.data.unitPrice").doesNotExist())
                .andExpect(jsonPath("$.data.totalAmount").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].unitPrice").doesNotExist());

        // Forbidden: WAREHOUSE_STAFF does not hold INVENTORY_COST_VIEW (even in W1)
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", WAREHOUSE_1.toString())
                        .with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/transactions")
                        .param("warehouseId", WAREHOUSE_1.toString())
                        .with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());

        // Forbidden: other warehouse W2
        mockMvc.perform(get(ApiPaths.GOODS_RECEIPTS_BASE + "/receivable-orders")
                        .param("warehouseId", WAREHOUSE_2.toString())
                        .with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());

        // Branch/Warehouse Manager W1 holds INVENTORY_COST_VIEW within assigned warehouse W1, denied on W2
        AuthenticatedPrincipal managerW1 = new AuthenticatedPrincipal(
                UUID.randomUUID(),
                "mgr-w1@acme.et",
                "Manager W1",
                "INTERNAL_USER",
                UUID.randomUUID(),
                COMPANY_ID,
                UUID.randomUUID(),
                Set.of("BRANCH_WAREHOUSE_MANAGER"),
                Set.of("PURCHASE_ORDER_VIEW", "GOODS_RECEIPT_CREATE", "INVENTORY_VIEW", "INVENTORY_COST_VIEW"),
                Set.of(BRANCH_ID),
                Set.of(WAREHOUSE_1),
                false
        );
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", WAREHOUSE_1.toString())
                        .with(authFor(managerW1)))
                .andExpect(status().isOk());
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/transactions")
                        .param("warehouseId", WAREHOUSE_1.toString())
                        .with(authFor(managerW1)))
                .andExpect(status().isOk());
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", WAREHOUSE_2.toString())
                        .with(authFor(managerW1)))
                .andExpect(status().isForbidden());

        // Forbidden: general POs, PO commercial creation/approval, and Purchase Requests remain denied
        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE).with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.PURCHASE_ORDERS_BASE + "/" + PO_W1_ID).with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.PURCHASE_REQUESTS_BASE).with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ApiPaths.PURCHASE_ORDERS_BASE + "/" + PO_W1_ID + "/approve")
                        .with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());
    }

    private RequestPostProcessor authFor(AuthenticatedPrincipal principal) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ACTOR_" + principal.actorType()));
        principal.roles().forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
        principal.permissions().forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, authorities));
    }
}

