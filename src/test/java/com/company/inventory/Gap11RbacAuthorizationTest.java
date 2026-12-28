package com.company.inventory;

import com.company.inventory.common.api.ApiPaths;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.idempotency.IdempotencyResult;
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
import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryService;
import com.company.inventory.inventory.application.StockTransferService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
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
        StockTransferController.class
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
    private static final UUID VARIANT_1 = UUID.fromString("00000000-0000-0000-0000-000000000041");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CostingPort costingPort;

    @MockitoBean
    private InventoryService inventoryService;

    @MockitoBean
    private StockTransferService stockTransferService;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @Test
    void denyByDefaultRejectsUnauthenticatedCustomerAndPlatformWithoutCompanyMembership() throws Exception {
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("UNAUTHORIZED"));

        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errors[0].code").value("UNAUTHORIZED"));

        AuthenticatedPrincipal customer = new AuthenticatedPrincipal(
                UUID.randomUUID(), "cust@mail.et", "Customer", "CUSTOMER_PORTAL",
                UUID.randomUUID(), null, null, Set.of("CUSTOMER"), Set.of(), Set.of(), Set.of(), false
        );
        mockMvc.perform(get(ApiPaths.INVENTORY_BASE + "/balances").with(authFor(customer)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("FORBIDDEN"));
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .with(authFor(customer))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"warehouseId\":\"" + WAREHOUSE_1 + "\",\"productVariantId\":\"" + VARIANT_1 + "\",\"quantity\":5}"))
                .andExpect(status().isForbidden());

        AuthenticatedPrincipal superAdmin = new AuthenticatedPrincipal(
                UUID.randomUUID(), "root@platform.et", "Super Admin", "SUPER_ADMIN",
                UUID.randomUUID(), null, null, Set.of("SUPER_ADMINISTRATOR"),
                Set.of("PLATFORM_COMPANY_VIEW", "PLATFORM_COMPANY_CREATE"), Set.of(), Set.of(), false
        );
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers").with(authFor(superAdmin)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .with(authFor(superAdmin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"warehouseId\":\"" + WAREHOUSE_1 + "\",\"productVariantId\":\"" + VARIANT_1 + "\",\"quantity\":5}"))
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

        // Forbidden: costing endpoints require INVENTORY_COST_VIEW
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers").with(authFor(cashier)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("FORBIDDEN"));
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/transactions").with(authFor(cashier)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errors[0].code").value("FORBIDDEN"));

        // Forbidden: direct stock-in requires INVENTORY_STOCK_IN
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .with(authFor(cashier))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"warehouseId\":\"" + WAREHOUSE_1 + "\",\"productVariantId\":\"" + VARIANT_1 + "\",\"quantity\":5}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void warehouseStaffCanPerformScopedStockInWithoutCostVisibilityWhileManagersCanAccessCosting() throws Exception {
        MovementView staffMovement = new MovementView(
                UUID.randomUUID(), COMPANY_ID, WAREHOUSE_1, VARIANT_1, "RECEIPT",
                new BigDecimal("5.0000"), BigDecimal.ZERO, new BigDecimal("5.0000"),
                BigDecimal.ZERO, BigDecimal.ZERO, null, null, "ETB",
                null, null, null, List.of(), "STOCK_IN", null, "STK-100", "Restock",
                UUID.randomUUID(), "INTERNAL_USER", Instant.now()
        );
        when(idempotencyService.execute(eq(COMPANY_ID), eq("INVENTORY_STOCK_IN"), any(), any(), eq(201), eq(MovementView.class), any()))
                .thenReturn(new IdempotencyResult<>(false, 201, staffMovement));
        when(costingPort.listCostLayers(any(), any(), any(), any(), any()))
                .thenReturn(PagedResponse.from(Page.empty()));
        when(costingPort.listCostTransactions(any(), any(), any(), any(), any()))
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
                        "INVENTORY_STOCK_IN",
                        "INVENTORY_VIEW",
                        "INVENTORY_ADJUST",
                        "INVENTORY_COUNT",
                        "FULFILLMENT_MANAGE"
                ),
                Set.of(BRANCH_ID),
                Set.of(WAREHOUSE_1),
                false
        );

        // Allowed: direct stock-in within assigned warehouse W1 (cost redacted)
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .with(authFor(warehouseStaffW1))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"warehouseId\":\"" + WAREHOUSE_1 + "\",\"productVariantId\":\"" + VARIANT_1 + "\",\"quantity\":5,\"referenceCode\":\"STK-100\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.referenceType").value("STOCK_IN"))
                .andExpect(jsonPath("$.data.unitCost").doesNotExist())
                .andExpect(jsonPath("$.data.totalCost").doesNotExist());

        // Forbidden: WAREHOUSE_STAFF does not hold INVENTORY_COST_VIEW (even in W1)
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/layers")
                        .param("warehouseId", WAREHOUSE_1.toString())
                        .with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get(ApiPaths.COSTING_BASE + "/transactions")
                        .param("warehouseId", WAREHOUSE_1.toString())
                        .with(authFor(warehouseStaffW1)))
                .andExpect(status().isForbidden());

        // Forbidden: stock-in to unassigned warehouse W2
        mockMvc.perform(post(ApiPaths.INVENTORY_BASE + "/stock-in")
                        .with(authFor(warehouseStaffW1))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"warehouseId\":\"" + WAREHOUSE_2 + "\",\"productVariantId\":\"" + VARIANT_1 + "\",\"quantity\":5}"))
                .andExpect(status().isForbidden());

        // Branch/Warehouse Manager W1 holds INVENTORY_COST_VIEW + INVENTORY_STOCK_IN within W1, denied on W2
        AuthenticatedPrincipal managerW1 = new AuthenticatedPrincipal(
                UUID.randomUUID(),
                "mgr-w1@acme.et",
                "Manager W1",
                "INTERNAL_USER",
                UUID.randomUUID(),
                COMPANY_ID,
                UUID.randomUUID(),
                Set.of("BRANCH_WAREHOUSE_MANAGER"),
                Set.of("INVENTORY_STOCK_IN", "INVENTORY_VIEW", "INVENTORY_COST_VIEW"),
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
    }

    private RequestPostProcessor authFor(AuthenticatedPrincipal principal) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        authorities.add(new SimpleGrantedAuthority("ACTOR_" + principal.actorType()));
        principal.roles().forEach(r -> authorities.add(new SimpleGrantedAuthority("ROLE_" + r)));
        principal.permissions().forEach(p -> authorities.add(new SimpleGrantedAuthority(p)));
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, authorities));
    }
}

