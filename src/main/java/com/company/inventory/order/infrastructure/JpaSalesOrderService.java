package com.company.inventory.order.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.catalog.application.CatalogLookupPort;
import com.company.inventory.catalog.application.CatalogLookupPort.ProductVariantSummary;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.customer.application.CustomerLookupPort;
import com.company.inventory.customer.application.CustomerLookupPort.CustomerAddressSummary;
import com.company.inventory.customer.application.CustomerLookupPort.CustomerPortalLinkSummary;
import com.company.inventory.customer.application.CustomerLookupPort.CustomerSummary;
import com.company.inventory.inventory.application.InventoryOperationsPort;
import com.company.inventory.inventory.application.InventoryOperationsPort.AvailabilityView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationLineInput;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReserveStockCommand;
import com.company.inventory.order.application.OrderMaintenancePort;
import com.company.inventory.order.application.SalesOrderService;
import com.company.inventory.order.domain.CompanyOrderTaxPolicyEntity;
import com.company.inventory.order.domain.DiscountType;
import com.company.inventory.order.domain.OrderSource;
import com.company.inventory.order.domain.OrderStatus;
import com.company.inventory.order.domain.SalesOrderEntity;
import com.company.inventory.order.domain.SalesOrderItemEntity;
import com.company.inventory.order.domain.SalesOrderStatusHistoryEntity;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.organization.application.WarehouseLookupPort.WarehouseSummary;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyManagementPort.InventoryPolicySnapshot;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
class JpaSalesOrderService implements SalesOrderService, OrderMaintenancePort {

    private static final String CUSTOMER_PORTAL_TYPE = "CUSTOMER_PORTAL";

    private final SalesOrderRepository orderRepository;
    private final SalesOrderItemRepository orderItemRepository;
    private final SalesOrderStatusHistoryRepository historyRepository;
    private final OrderSupportHelper helper;
    private final CompanyManagementPort companyManagementPort;
    private final CustomerLookupPort customerLookupPort;
    private final CatalogLookupPort catalogLookupPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final InventoryOperationsPort inventoryOperationsPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaSalesOrderService(
            SalesOrderRepository orderRepository,
            SalesOrderItemRepository orderItemRepository,
            SalesOrderStatusHistoryRepository historyRepository,
            OrderSupportHelper helper,
            CompanyManagementPort companyManagementPort,
            CustomerLookupPort customerLookupPort,
            CatalogLookupPort catalogLookupPort,
            WarehouseLookupPort warehouseLookupPort,
            InventoryOperationsPort inventoryOperationsPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.historyRepository = historyRepository;
        this.helper = helper;
        this.companyManagementPort = companyManagementPort;
        this.customerLookupPort = customerLookupPort;
        this.catalogLookupPort = catalogLookupPort;
        this.warehouseLookupPort = warehouseLookupPort;
        this.inventoryOperationsPort = inventoryOperationsPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<SalesOrderView> listOrders(
            AuthenticatedPrincipal principal,
            UUID customerId,
            UUID warehouseId,
            String status,
            String orderSource,
            String search,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }

        OrderStatus parsedStatus = helper.parseOrderStatus(status);
        OrderSource parsedSource = helper.parseOrderSourceFilter(orderSource);
        String q = helper.trimToNull(search);

        Specification<SalesOrderEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (customerId != null) {
                predicates.add(cb.equal(root.get("customerId"), customerId));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
            }
            if (parsedSource != null) {
                predicates.add(cb.equal(root.get("orderSource"), parsedSource));
            }
            if (q != null) {
                String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("orderNumber")), pattern),
                        cb.like(cb.lower(root.get("customerNameSnapshot")), pattern)
                ));
            }
            if (warehouseId != null || !principal.companyWideLocationAccess()) {
                Subquery<UUID> itemSub = query.subquery(UUID.class);
                Root<SalesOrderItemEntity> itemRoot = itemSub.from(SalesOrderItemEntity.class);
                List<Predicate> subPreds = new ArrayList<>();
                subPreds.add(cb.equal(itemRoot.get("companyId"), companyId));
                subPreds.add(cb.equal(itemRoot.get("salesOrderId"), root.get("id")));
                if (warehouseId != null) {
                    subPreds.add(cb.equal(itemRoot.get("warehouseId"), warehouseId));
                } else {
                    subPreds.add(itemRoot.get("warehouseId").in(principal.allowedWarehouseIds()));
                }
                itemSub.select(itemRoot.get("salesOrderId")).where(subPreds.toArray(Predicate[]::new));
                predicates.add(root.get("id").in(itemSub));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return PagedResponse.from(orderRepository.findAll(spec, pageable).map(helper::toOrderView));
    }

    @Override
    @Transactional(readOnly = true)
    public SalesOrderDetailView getOrder(AuthenticatedPrincipal principal, UUID orderId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        SalesOrderEntity order = orderRepository.findByIdAndCompanyId(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        enforceOrderWarehouseScope(principal, order, items);
        return loadDetail(companyId, order, items);
    }

    @Override
    @Transactional(readOnly = true)
    public AllocationSuggestionView suggestWarehouseAllocation(
            AuthenticatedPrincipal principal,
            SuggestAllocationCommand command
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        List<WarehouseSummary> activeWarehouses = warehouseLookupPort.listActiveWarehouses(companyId);
        List<AllocationLineSuggestion> suggestions = new ArrayList<>(command.lines().size());
        boolean allSatisfiable = true;

        for (AllocationRequestLine line : command.lines()) {
            catalogLookupPort.requireActiveVariant(companyId, line.productVariantId());
            if (line.preferredWarehouseId() != null) {
                helper.enforceWarehouseAccess(principal, line.preferredWarehouseId());
                warehouseLookupPort.requireActiveWarehouse(companyId, line.preferredWarehouseId());
            }
            AllocationLineSuggestion suggestion = computeAllocationForLine(
                    companyId,
                    activeWarehouses,
                    principal.companyWideLocationAccess() ? null : principal.allowedWarehouseIds(),
                    line.productVariantId(),
                    line.quantity(),
                    line.preferredWarehouseId()
            );
            if (!suggestion.fullySatisfiable()) {
                allSatisfiable = false;
            }
            suggestions.add(suggestion);
        }
        return new AllocationSuggestionView(allSatisfiable, suggestions);
    }

    @Override
    @Transactional
    public SalesOrderDetailView createOrder(
            AuthenticatedPrincipal principal,
            CreateSalesOrderCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        if (Boolean.TRUE.equals(command.confirmImmediately())
                && !principal.permissions().contains("ORDER_CONFIRM")) {
            throw new ForbiddenException("FORBIDDEN", "ORDER_CONFIRM permission is required to confirm orders");
        }

        OrderSource orderSource = helper.parseInternalOrderSource(command.orderSource());
        String orderNumber = command.orderNumber().trim();
        if (orderRepository.existsByCompanyIdAndOrderNumberIgnoreCase(companyId, orderNumber)) {
            throw new ConflictException("DUPLICATE_ORDER_NUMBER", "Order number already exists: " + orderNumber);
        }

        String extSource = helper.trimToNull(command.externalSourceName());
        String extRef = helper.trimToNull(command.externalOrderReference());
        if (orderSource == OrderSource.EXTERNAL_INTEGRATION && (extSource == null || extRef == null)) {
            throw new BusinessRuleException(
                    "EXTERNAL_REFERENCE_REQUIRED",
                    "externalSourceName and externalOrderReference are required for EXTERNAL_INTEGRATION orders"
            );
        }
        if (extSource != null && extRef != null
                && orderRepository.existsByCompanyIdAndExternalSourceNameIgnoreCaseAndExternalOrderReferenceIgnoreCase(
                        companyId, extSource, extRef)) {
            throw new ConflictException(
                    "DUPLICATE_EXTERNAL_ORDER",
                    "External order reference already exists: " + extSource + ":" + extRef
            );
        }

        CustomerSummary customer = customerLookupPort.requireActiveCustomer(companyId, command.customerId());
        String addressSnapshot = resolveAddressSnapshot(companyId, customer.customerId(), command.deliveryAddressId());

        if (command.primaryWarehouseId() != null) {
            helper.enforceWarehouseAccess(principal, command.primaryWarehouseId());
            warehouseLookupPort.requireActiveWarehouse(companyId, command.primaryWarehouseId());
        }

        String currency = helper.resolveCurrency(command.currency(), company.defaultCurrency());
        CompanyOrderTaxPolicyEntity taxPolicy = helper.resolveOrCreateTaxPolicy(companyId);
        List<WarehouseSummary> activeWarehouses = warehouseLookupPort.listActiveWarehouses(companyId);
        boolean taxExempt = Boolean.TRUE.equals(command.taxExempt());

        SalesOrderEntity order = orderRepository.saveAndFlush(new SalesOrderEntity(
                companyId,
                orderNumber,
                orderSource,
                extSource,
                extRef,
                customer.customerId(),
                null,
                customer.customerName(),
                command.deliveryAddressId(),
                addressSnapshot,
                command.primaryWarehouseId(),
                currency,
                helper.parseDiscountType(command.orderDiscountType()),
                command.orderDiscountValue(),
                command.shippingCharge(),
                taxExempt,
                taxPolicy.getTaxLabel(),
                taxPolicy.getDefaultTaxRatePercent(),
                principal.principalId(),
                helper.trimToNull(command.notes())
        ));

        List<SalesOrderItemEntity> createdItems = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        BigDecimal itemDiscountTotal = BigDecimal.ZERO;

        for (OrderLineInput line : command.items()) {
            ProductVariantSummary variant = catalogLookupPort.requireActiveVariant(companyId, line.productVariantId());
            BigDecimal unitPrice = line.unitPrice() != null
                    ? MoneyConstants.normalizeStorageAmount(line.unitPrice())
                    : variant.sellingPrice();
            DiscountType lineDiscountType = helper.parseDiscountType(line.discountType());

            UUID explicitWh = line.warehouseId() != null ? line.warehouseId() : command.primaryWarehouseId();
            if (explicitWh != null) {
                helper.enforceWarehouseAccess(principal, explicitWh);
                warehouseLookupPort.requireActiveWarehouse(companyId, explicitWh);
                SalesOrderItemEntity item = orderItemRepository.save(new SalesOrderItemEntity(
                        companyId,
                        order.getId(),
                        variant.variantId(),
                        explicitWh,
                        variant.sku(),
                        variant.productName(),
                        variant.variantName(),
                        line.quantity(),
                        unitPrice,
                        lineDiscountType,
                        line.discountValue(),
                        helper.trimToNull(line.notes())
                ));
                createdItems.add(item);
                subtotal = subtotal.add(item.getLineSubtotal());
                itemDiscountTotal = itemDiscountTotal.add(item.getDiscountAmount());
            } else {
                AllocationLineSuggestion alloc = computeAllocationForLine(
                        companyId,
                        activeWarehouses,
                        principal.companyWideLocationAccess() ? null : principal.allowedWarehouseIds(),
                        variant.variantId(),
                        line.quantity(),
                        null
                );
                if (!alloc.fullySatisfiable()) {
                    throw new BusinessRuleException(
                            "INSUFFICIENT_AVAILABLE_STOCK",
                            "Insufficient available stock across authorized warehouses for SKU " + variant.sku()
                    );
                }
                List<SuggestedWarehouseSlice> slices = alloc.allocations();
                for (int i = 0; i < slices.size(); i++) {
                    SuggestedWarehouseSlice slice = slices.get(i);
                    BigDecimal sliceDiscountVal = (lineDiscountType == DiscountType.FIXED && i > 0)
                            ? BigDecimal.ZERO
                            : line.discountValue();
                    DiscountType sliceDiscountType = (lineDiscountType == DiscountType.FIXED && i > 0)
                            ? DiscountType.NONE
                            : lineDiscountType;
                    SalesOrderItemEntity item = orderItemRepository.save(new SalesOrderItemEntity(
                            companyId,
                            order.getId(),
                            variant.variantId(),
                            slice.warehouseId(),
                            variant.sku(),
                            variant.productName(),
                            variant.variantName(),
                            slice.allocatedQuantity(),
                            unitPrice,
                            sliceDiscountType,
                            sliceDiscountVal,
                            helper.trimToNull(line.notes())
                    ));
                    createdItems.add(item);
                    subtotal = subtotal.add(item.getLineSubtotal());
                    itemDiscountTotal = itemDiscountTotal.add(item.getDiscountAmount());
                }
            }
        }

        order.recalculateTotals(subtotal, itemDiscountTotal, taxPolicy.isShippingTaxable());
        orderRepository.save(order);

        Instant now = Instant.now();
        helper.recordStatusHistory(
                companyId, order.getId(), null, OrderStatus.DRAFT,
                "Order created (" + orderSource.name() + ")",
                principal.principalId(), principal.actorType(), now
        );

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "SalesOrder", order.getId(), "ORDER_CREATED",
                Map.of("orderId", order.getId(), "orderNumber", order.getOrderNumber(), "orderSource", orderSource.name())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "SALES_ORDER_CREATED", "SalesOrder", order.getId(),
                null, Map.of("orderNumber", order.getOrderNumber(), "totalPayable", order.getTotalPayableAmount()), ipAddress
        ));

        if (Boolean.TRUE.equals(command.confirmImmediately())) {
            return confirmOrderInternal(
                    companyId, order, createdItems, "Confirmed on creation",
                    principal.principalId(), principal.actorType(), ipAddress
            );
        }
        return loadDetail(companyId, order, createdItems);
    }

    @Override
    @Transactional
    public SalesOrderDetailView submitOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String notes,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        SalesOrderEntity order = orderRepository.findByIdAndCompanyIdForUpdate(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        enforceOrderWarehouseScope(principal, order, items);

        OrderStatus prev = order.getStatus();
        Instant now = Instant.now();
        order.submit(now);
        orderRepository.save(order);

        helper.recordStatusHistory(
                companyId, order.getId(), prev, OrderStatus.PENDING_CONFIRMATION,
                notes, principal.principalId(), principal.actorType(), now
        );
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "SALES_ORDER_SUBMITTED", "SalesOrder", order.getId(),
                null, Map.of("orderNumber", order.getOrderNumber()), ipAddress
        ));
        return loadDetail(companyId, order, items);
    }

    @Override
    @Transactional
    public SalesOrderDetailView confirmOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String notes,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        SalesOrderEntity order = orderRepository.findByIdAndCompanyIdForUpdate(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        enforceOrderWarehouseScope(principal, order, items);

        return confirmOrderInternal(
                companyId, order, items, notes,
                principal.principalId(), principal.actorType(), ipAddress
        );
    }

    @Override
    @Transactional
    public SalesOrderDetailView cancelOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String reason,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        SalesOrderEntity order = orderRepository.findByIdAndCompanyIdForUpdate(orderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(companyId, orderId);
        enforceOrderWarehouseScope(principal, order, items);

        return cancelOrderInternal(
                companyId, order, items, reason,
                principal.principalId(), principal.actorType(), ipAddress
        );
    }

    @Override
    @Transactional
    public int expireStaleOnlineOrders(AuthenticatedPrincipal principal, String ipAddress) {
        UUID companyId = helper.requireCompanyId(principal);
        return expireStaleOnlineOrdersInternal(companyId, principal.principalId(), principal.actorType(), ipAddress);
    }

    @Override
    @Transactional
    public int expireStaleOnlineOrdersForCompany(UUID companyId, UUID actorUserId, String actorType) {
        return expireStaleOnlineOrdersInternal(
                companyId,
                actorUserId,
                actorType == null || actorType.isBlank() ? "SYSTEM" : actorType,
                null
        );
    }

    private int expireStaleOnlineOrdersInternal(
            UUID companyId,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        List<UUID> expiredOrderIds = inventoryOperationsPort.expireStaleOrderReservations(
                companyId, actorUserId, actorType
        );
        if (expiredOrderIds.isEmpty()) {
            return 0;
        }
        List<SalesOrderEntity> orders = orderRepository.findAllByCompanyIdAndIdInForUpdate(companyId, expiredOrderIds);
        Instant now = Instant.now();
        int count = 0;
        for (SalesOrderEntity order : orders) {
            if (order.getStatus() == OrderStatus.CONFIRMED) {
                order.markExpired();
                orderRepository.save(order);
                helper.recordStatusHistory(
                        companyId, order.getId(), OrderStatus.CONFIRMED, OrderStatus.EXPIRED,
                        "Online reservation expired", actorUserId, actorType, now
                );
                auditEventPublisher.record(AuditEventRequest.success(
                        companyId, actorUserId, actorType,
                        "SALES_ORDER_EXPIRED", "SalesOrder", order.getId(),
                        null, Map.of("orderNumber", order.getOrderNumber()), ipAddress
                ));
                count++;
            }
        }
        return count;
    }

    // --- Customer Portal Operations ---

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<SalesOrderView> listPortalOrders(AuthenticatedPrincipal principal, Pageable pageable) {
        requireCustomerPortalPrincipal(principal);
        List<CustomerPortalLinkSummary> activeLinks = customerLookupPort.findActivePortalLinks(principal.principalId());
        if (activeLinks.isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        Map<UUID, Set<UUID>> customerIdsByCompany = new LinkedHashMap<>();
        for (CustomerPortalLinkSummary link : activeLinks) {
            customerIdsByCompany
                    .computeIfAbsent(link.companyId(), ignored -> new LinkedHashSet<>())
                    .add(link.customerId());
        }

        if (customerIdsByCompany.size() == 1) {
            Map.Entry<UUID, Set<UUID>> single = customerIdsByCompany.entrySet().iterator().next();
            UUID companyId = single.getKey();
            Set<UUID> customerIds = single.getValue();
            tenantContextPort.applyTransactionTenantContext(companyId);
            Specification<SalesOrderEntity> spec = (root, query, cb) -> cb.and(
                    cb.equal(root.get("companyId"), companyId),
                    root.get("customerId").in(customerIds)
            );
            return PagedResponse.from(orderRepository.findAll(spec, pageable).map(helper::toOrderView));
        }

        Map<UUID, SalesOrderView> deduplicatedById = new LinkedHashMap<>();
        for (Map.Entry<UUID, Set<UUID>> entry : customerIdsByCompany.entrySet()) {
            UUID companyId = entry.getKey();
            Set<UUID> customerIds = entry.getValue();
            tenantContextPort.applyTransactionTenantContext(companyId);
            Specification<SalesOrderEntity> spec = (root, query, cb) -> cb.and(
                    cb.equal(root.get("companyId"), companyId),
                    root.get("customerId").in(customerIds)
            );
            for (SalesOrderEntity entity : orderRepository.findAll(spec, pageable.getSort())) {
                deduplicatedById.putIfAbsent(entity.getId(), helper.toOrderView(entity));
            }
        }

        List<SalesOrderView> combined = new ArrayList<>(deduplicatedById.values());
        combined.sort(portalOrderComparator(pageable.getSort()));
        if (pageable.isUnpaged()) {
            return PagedResponse.from(new PageImpl<>(combined, pageable, combined.size()));
        }
        int total = combined.size();
        int fromIndex = (int) Math.min(pageable.getOffset(), total);
        int toIndex = Math.min(fromIndex + pageable.getPageSize(), total);
        List<SalesOrderView> slice = combined.subList(fromIndex, toIndex);
        return PagedResponse.from(new PageImpl<>(slice, pageable, total));
    }

    @Override
    @Transactional(readOnly = true)
    public SalesOrderDetailView getPortalOrder(AuthenticatedPrincipal principal, UUID orderId) {
        requireCustomerPortalPrincipal(principal);
        SalesOrderEntity order = findOrderForPortalPrincipal(principal.principalId(), orderId);
        List<SalesOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(order.getCompanyId(), order.getId());
        return loadDetail(order.getCompanyId(), order, items);
    }

    @Override
    @Transactional
    public SalesOrderDetailView createPortalOrder(
            AuthenticatedPrincipal principal,
            CreatePortalOrderCommand command,
            String ipAddress
    ) {
        requireCustomerPortalPrincipal(principal);
        CustomerPortalLinkSummary link = customerLookupPort.requireActivePortalCustomerLink(
                principal.principalId(), command.customerId());
        UUID companyId = link.companyId();
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        String orderNumber = command.orderNumber().trim();
        if (orderRepository.existsByCompanyIdAndOrderNumberIgnoreCase(companyId, orderNumber)) {
            throw new ConflictException("DUPLICATE_ORDER_NUMBER", "Order number already exists: " + orderNumber);
        }

        String addressSnapshot = resolveAddressSnapshot(companyId, link.customerId(), command.deliveryAddressId());
        CompanyOrderTaxPolicyEntity taxPolicy = helper.resolveOrCreateTaxPolicy(companyId);
        List<WarehouseSummary> activeWarehouses = warehouseLookupPort.listActiveWarehouses(companyId);

        SalesOrderEntity order = orderRepository.saveAndFlush(new SalesOrderEntity(
                companyId,
                orderNumber,
                OrderSource.CUSTOMER_PORTAL,
                null,
                null,
                link.customerId(),
                principal.principalId(),
                link.customerName(),
                command.deliveryAddressId(),
                addressSnapshot,
                null,
                company.defaultCurrency(),
                DiscountType.NONE,
                BigDecimal.ZERO,
                command.shippingCharge(),
                false,
                taxPolicy.getTaxLabel(),
                taxPolicy.getDefaultTaxRatePercent(),
                principal.principalId(),
                helper.trimToNull(command.notes())
        ));

        List<SalesOrderItemEntity> createdItems = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (PortalOrderLineInput line : command.items()) {
            ProductVariantSummary variant = catalogLookupPort.requireActiveVariant(companyId, line.productVariantId());
            if (line.preferredWarehouseId() != null) {
                warehouseLookupPort.requireActiveWarehouse(companyId, line.preferredWarehouseId());
            }
            AllocationLineSuggestion alloc = computeAllocationForLine(
                    companyId, activeWarehouses, null, variant.variantId(), line.quantity(), line.preferredWarehouseId()
            );
            if (!alloc.fullySatisfiable()) {
                throw new BusinessRuleException(
                        "INSUFFICIENT_AVAILABLE_STOCK",
                        "Insufficient available stock for SKU " + variant.sku()
                );
            }
            for (SuggestedWarehouseSlice slice : alloc.allocations()) {
                SalesOrderItemEntity item = orderItemRepository.save(new SalesOrderItemEntity(
                        companyId,
                        order.getId(),
                        variant.variantId(),
                        slice.warehouseId(),
                        variant.sku(),
                        variant.productName(),
                        variant.variantName(),
                        slice.allocatedQuantity(),
                        variant.sellingPrice(),
                        DiscountType.NONE,
                        BigDecimal.ZERO,
                        helper.trimToNull(line.notes())
                ));
                createdItems.add(item);
                subtotal = subtotal.add(item.getLineSubtotal());
            }
        }

        order.recalculateTotals(subtotal, BigDecimal.ZERO, taxPolicy.isShippingTaxable());
        orderRepository.save(order);

        Instant now = Instant.now();
        helper.recordStatusHistory(
                companyId, order.getId(), null, OrderStatus.DRAFT,
                "Customer portal order created", principal.principalId(), CUSTOMER_PORTAL_TYPE, now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "SalesOrder", order.getId(), "ORDER_CREATED",
                Map.of("orderId", order.getId(), "orderNumber", order.getOrderNumber(), "orderSource", "CUSTOMER_PORTAL")
        ));

        if (Boolean.TRUE.equals(command.confirmImmediately())) {
            return confirmOrderInternal(
                    companyId, order, createdItems, "Customer portal immediate confirmation",
                    principal.principalId(), CUSTOMER_PORTAL_TYPE, ipAddress
            );
        }
        return loadDetail(companyId, order, createdItems);
    }

    @Override
    @Transactional
    public SalesOrderDetailView confirmPortalOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String ipAddress
    ) {
        requireCustomerPortalPrincipal(principal);
        SalesOrderEntity order = findOrderForPortalPrincipal(principal.principalId(), orderId);
        SalesOrderEntity locked = orderRepository.findByIdAndCompanyIdForUpdate(order.getId(), order.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(locked.getCompanyId(), locked.getId());
        return confirmOrderInternal(
                locked.getCompanyId(), locked, items, "Confirmed via customer portal",
                principal.principalId(), CUSTOMER_PORTAL_TYPE, ipAddress
        );
    }

    @Override
    @Transactional
    public SalesOrderDetailView cancelPortalOrder(
            AuthenticatedPrincipal principal,
            UUID orderId,
            String reason,
            String ipAddress
    ) {
        requireCustomerPortalPrincipal(principal);
        SalesOrderEntity order = findOrderForPortalPrincipal(principal.principalId(), orderId);
        SalesOrderEntity locked = orderRepository.findByIdAndCompanyIdForUpdate(order.getId(), order.getCompanyId())
                .orElseThrow(() -> new ResourceNotFoundException("SalesOrder", orderId));
        List<SalesOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByCreatedAtAsc(locked.getCompanyId(), locked.getId());
        return cancelOrderInternal(
                locked.getCompanyId(), locked, items, reason,
                principal.principalId(), CUSTOMER_PORTAL_TYPE, ipAddress
        );
    }

    // --- Internal Core Workflows ---

    private SalesOrderDetailView confirmOrderInternal(
            UUID companyId,
            SalesOrderEntity order,
            List<SalesOrderItemEntity> items,
            String notes,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
        if (items.isEmpty()) {
            throw new BusinessRuleException("EMPTY_ORDER", "Cannot confirm an order with no line items");
        }
        if (order.getStatus() == OrderStatus.CONFIRMED) {
            throw new ConflictException(
                    "ORDER_ALREADY_CONFIRMED",
                    "Order " + order.getOrderNumber() + " is already confirmed"
            );
        }

        OrderStatus previousStatus = order.getStatus();
        InventoryPolicySnapshot invPolicy = companyManagementPort.getInventoryPolicyForCompany(companyId);
        Instant now = Instant.now();

        String reservationPolicy;
        Instant expiresAt;
        if (order.getOrderSource() == OrderSource.CUSTOMER_PORTAL || invPolicy.staffOrderAutoExpire()) {
            reservationPolicy = "ONLINE_TIMED_EXPIRY";
            expiresAt = now.plus(invPolicy.onlineReservationDurationMinutes(), ChronoUnit.MINUTES);
        } else {
            reservationPolicy = "STAFF_NO_AUTO_EXPIRY";
            expiresAt = null;
        }

        List<ReservationLineInput> reserveLines = items.stream()
                .map(i -> new ReservationLineInput(
                        i.getWarehouseId(),
                        i.getProductVariantId(),
                        null,
                        i.getOrderedQuantity(),
                        List.of()
                ))
                .toList();

        ReservationView reservation = inventoryOperationsPort.reserveStock(new ReserveStockCommand(
                companyId,
                order.getOrderNumber(),
                "SALES_ORDER",
                order.getId(),
                reservationPolicy,
                expiresAt,
                reserveLines,
                actorUserId,
                actorType,
                ipAddress
        ));

        order.confirm(reservation.id(), reservation.reservationPolicy(), reservation.expiresAt(), actorUserId, now);
        orderRepository.save(order);

        helper.recordStatusHistory(
                companyId, order.getId(), previousStatus, OrderStatus.CONFIRMED,
                notes != null ? notes : "Order confirmed and full stock reserved",
                actorUserId, actorType, now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "SalesOrder", order.getId(), "ORDER_CONFIRMED",
                Map.of("orderId", order.getId(), "orderNumber", order.getOrderNumber(),
                        "reservationId", reservation.id(), "customerId", order.getCustomerId())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, actorUserId, actorType,
                "SALES_ORDER_CONFIRMED", "SalesOrder", order.getId(),
                null, Map.of("orderNumber", order.getOrderNumber(), "reservationId", reservation.id()), ipAddress
        ));
        return loadDetail(companyId, order, items);
    }

    private SalesOrderDetailView cancelOrderInternal(
            UUID companyId,
            SalesOrderEntity order,
            List<SalesOrderItemEntity> items,
            String reason,
            UUID actorUserId,
            String actorType,
            String ipAddress
    ) {
        if (order.getStatus() == OrderStatus.CANCELLED) {
            return loadDetail(companyId, order, items);
        }
        OrderStatus previousStatus = order.getStatus();
        if (order.getReservationId() != null) {
            ReservationView existingRes = inventoryOperationsPort.findReservation(companyId, order.getReservationId())
                    .orElse(null);
            if (existingRes != null
                    && ("ACTIVE".equals(existingRes.status()) || "PARTIALLY_FULFILLED".equals(existingRes.status()))) {
                inventoryOperationsPort.releaseReservation(
                        companyId,
                        order.getReservationId(),
                        helper.trimToNull(reason) != null ? reason.trim() : "Order cancelled",
                        actorUserId,
                        actorType,
                        ipAddress
                );
            }
        }

        Instant now = Instant.now();
        order.cancel(actorUserId, helper.trimToNull(reason), now);
        orderRepository.save(order);

        helper.recordStatusHistory(
                companyId, order.getId(), previousStatus, OrderStatus.CANCELLED,
                reason, actorUserId, actorType, now
        );
        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "SalesOrder", order.getId(), "ORDER_CANCELLED",
                Map.of("orderId", order.getId(), "orderNumber", order.getOrderNumber(),
                        "customerId", order.getCustomerId())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, actorUserId, actorType,
                "SALES_ORDER_CANCELLED", "SalesOrder", order.getId(),
                null, Map.of("orderNumber", order.getOrderNumber()), ipAddress
        ));
        return loadDetail(companyId, order, items);
    }

    private AllocationLineSuggestion computeAllocationForLine(
            UUID companyId,
            List<WarehouseSummary> activeWarehouses,
            Set<UUID> allowedWarehouseIds,
            UUID variantId,
            BigDecimal requestedQty,
            UUID preferredWarehouseId
    ) {
        BigDecimal requested = MoneyConstants.normalizeStorageAmount(requestedQty);
        List<WarehouseCandidate> candidates = new ArrayList<>();
        for (WarehouseSummary wh : activeWarehouses) {
            if (allowedWarehouseIds != null && !allowedWarehouseIds.contains(wh.warehouseId())) {
                continue;
            }
            AvailabilityView avail = inventoryOperationsPort.checkAvailability(companyId, wh.warehouseId(), variantId);
            if (avail.availableQuantity().compareTo(BigDecimal.ZERO) > 0) {
                candidates.add(new WarehouseCandidate(
                        wh,
                        avail.availableQuantity(),
                        wh.warehouseId().equals(preferredWarehouseId)
                ));
            }
        }
        candidates.sort(Comparator
                .comparing(WarehouseCandidate::preferred).reversed()
                .thenComparing(WarehouseCandidate::available, Comparator.reverseOrder())
                .thenComparing(c -> c.warehouse().warehouseCode()));

        BigDecimal remaining = requested;
        BigDecimal allocatedTotal = BigDecimal.ZERO;
        List<SuggestedWarehouseSlice> slices = new ArrayList<>();
        for (WarehouseCandidate c : candidates) {
            if (remaining.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }
            BigDecimal take = c.available().min(remaining);
            slices.add(new SuggestedWarehouseSlice(
                    c.warehouse().warehouseId(),
                    c.warehouse().warehouseCode(),
                    c.warehouse().warehouseName(),
                    c.available(),
                    take
            ));
            allocatedTotal = MoneyConstants.normalizeStorageAmount(allocatedTotal.add(take));
            remaining = MoneyConstants.normalizeStorageAmount(remaining.subtract(take));
        }

        return new AllocationLineSuggestion(
                variantId,
                requested,
                allocatedTotal,
                remaining.compareTo(BigDecimal.ZERO) == 0,
                slices
        );
    }

    private String resolveAddressSnapshot(UUID companyId, UUID customerId, UUID deliveryAddressId) {
        if (deliveryAddressId == null) {
            return null;
        }
        CustomerAddressSummary address = customerLookupPort.findAddress(companyId, customerId, deliveryAddressId)
                .orElseThrow(() -> new ResourceNotFoundException("CustomerAddress", deliveryAddressId));
        return helper.formatAddressSnapshot(address);
    }

    private void enforceOrderWarehouseScope(
            AuthenticatedPrincipal principal,
            SalesOrderEntity order,
            List<SalesOrderItemEntity> items
    ) {
        if (principal.companyWideLocationAccess()) {
            return;
        }
        if (order.getPrimaryWarehouseId() != null) {
            helper.enforceWarehouseAccess(principal, order.getPrimaryWarehouseId());
        }
        for (SalesOrderItemEntity item : items) {
            helper.enforceWarehouseAccess(principal, item.getWarehouseId());
        }
    }

    private SalesOrderEntity findOrderForPortalPrincipal(UUID customerAccountId, UUID orderId) {
        List<CustomerPortalLinkSummary> activeLinks = customerLookupPort.findActivePortalLinks(customerAccountId);
        for (CustomerPortalLinkSummary link : activeLinks) {
            tenantContextPort.applyTransactionTenantContext(link.companyId());
            SalesOrderEntity found = orderRepository.findByIdAndCompanyId(orderId, link.companyId()).orElse(null);
            if (found != null && found.getCustomerId().equals(link.customerId())) {
                return found;
            }
        }
        throw new ForbiddenException("CUSTOMER_ACCESS_DENIED", "You do not have access to this order");
    }

    private Comparator<SalesOrderView> portalOrderComparator(Sort sort) {
        Comparator<SalesOrderView> comparator = null;
        if (sort != null && sort.isSorted()) {
            for (Sort.Order order : sort) {
                Comparator<SalesOrderView> fieldComp = switch (order.getProperty()) {
                    case "orderNumber" -> Comparator.comparing(
                            SalesOrderView::orderNumber,
                            Comparator.nullsLast(String::compareToIgnoreCase)
                    );
                    case "status" -> Comparator.comparing(
                            SalesOrderView::status,
                            Comparator.nullsLast(String::compareTo)
                    );
                    case "createdAt" -> Comparator.comparing(
                            SalesOrderView::createdAt,
                            Comparator.nullsLast(Comparator.naturalOrder())
                    );
                    default -> Comparator.comparing(
                            SalesOrderView::createdAt,
                            Comparator.nullsLast(Comparator.naturalOrder())
                    );
                };
                if (order.isDescending()) {
                    fieldComp = fieldComp.reversed();
                }
                comparator = comparator == null ? fieldComp : comparator.thenComparing(fieldComp);
            }
        }
        Comparator<SalesOrderView> tieBreaker = Comparator.comparing(
                SalesOrderView::createdAt,
                Comparator.nullsLast(Comparator.reverseOrder())
        ).thenComparing(SalesOrderView::id);
        return comparator == null ? tieBreaker : comparator.thenComparing(tieBreaker);
    }

    private void requireCustomerPortalPrincipal(AuthenticatedPrincipal principal) {
        if (principal == null || !CUSTOMER_PORTAL_TYPE.equals(principal.actorType())) {
            throw new ForbiddenException("FORBIDDEN", "Only customer portal accounts may access this endpoint");
        }
    }

    private SalesOrderDetailView loadDetail(
            UUID companyId,
            SalesOrderEntity order,
            List<SalesOrderItemEntity> items
    ) {
        List<SalesOrderStatusHistoryEntity> history = historyRepository
                .findAllByCompanyIdAndSalesOrderIdOrderByOccurredAtAsc(companyId, order.getId());
        return helper.toOrderDetailView(order, items, history);
    }

    private record WarehouseCandidate(WarehouseSummary warehouse, BigDecimal available, boolean preferred) {
    }
}

