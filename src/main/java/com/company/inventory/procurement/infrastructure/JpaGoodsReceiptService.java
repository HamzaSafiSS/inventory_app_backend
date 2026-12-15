package com.company.inventory.procurement.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.inventory.application.InventoryOperationsPort;
import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReceiveInspectedGoodsCommand;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.procurement.application.GoodsReceiptService;
import com.company.inventory.procurement.domain.GoodsReceiptEntity;
import com.company.inventory.procurement.domain.GoodsReceiptInspectionStatus;
import com.company.inventory.procurement.domain.GoodsReceiptItemEntity;
import com.company.inventory.procurement.domain.PurchaseOrderEntity;
import com.company.inventory.procurement.domain.PurchaseOrderItemEntity;
import com.company.inventory.procurement.domain.PurchaseOrderStatus;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class JpaGoodsReceiptService implements GoodsReceiptService {

    private final GoodsReceiptRepository receiptRepository;
    private final GoodsReceiptItemRepository receiptItemRepository;
    private final PurchaseOrderRepository orderRepository;
    private final PurchaseOrderItemRepository orderItemRepository;
    private final ProcurementSupportHelper helper;
    private final InventoryOperationsPort inventoryOperationsPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaGoodsReceiptService(
            GoodsReceiptRepository receiptRepository,
            GoodsReceiptItemRepository receiptItemRepository,
            PurchaseOrderRepository orderRepository,
            PurchaseOrderItemRepository orderItemRepository,
            ProcurementSupportHelper helper,
            InventoryOperationsPort inventoryOperationsPort,
            WarehouseLookupPort warehouseLookupPort,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.receiptRepository = receiptRepository;
        this.receiptItemRepository = receiptItemRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.helper = helper;
        this.inventoryOperationsPort = inventoryOperationsPort;
        this.warehouseLookupPort = warehouseLookupPort;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<GoodsReceiptView> listReceipts(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            UUID supplierId,
            UUID warehouseId,
            String search,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        String q = helper.trimToNull(search);

        Specification<GoodsReceiptEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (purchaseOrderId != null) {
                predicates.add(cb.equal(root.get("purchaseOrderId"), purchaseOrderId));
            }
            if (supplierId != null) {
                predicates.add(cb.equal(root.get("supplierId"), supplierId));
            }
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (q != null) {
                String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("receiptNumber")), pattern),
                        cb.like(cb.lower(root.get("supplierDeliveryNote")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        Page<GoodsReceiptEntity> page = receiptRepository.findAll(spec, pageable);
        List<UUID> receiptIds = page.getContent().stream().map(GoodsReceiptEntity::getId).toList();
        Map<UUID, List<GoodsReceiptItemEntity>> itemsByReceipt = receiptIds.isEmpty()
                ? Map.of()
                : receiptItemRepository.findAllByCompanyIdAndGoodsReceiptIdInOrderByCreatedAtAsc(companyId, receiptIds)
                        .stream()
                        .collect(Collectors.groupingBy(GoodsReceiptItemEntity::getGoodsReceiptId));

        boolean includeCost = principal.hasPermission("INVENTORY_COST_VIEW");
        return PagedResponse.from(page.map(r -> helper.toReceiptView(r, itemsByReceipt.getOrDefault(r.getId(), List.of()), includeCost)));
    }

    @Override
    @Transactional(readOnly = true)
    public GoodsReceiptView getReceipt(AuthenticatedPrincipal principal, UUID receiptId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        GoodsReceiptEntity receipt = receiptRepository.findByIdAndCompanyId(receiptId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("GoodsReceipt", receiptId));
        helper.enforceWarehouseAccess(principal, receipt.getWarehouseId());
        List<GoodsReceiptItemEntity> items = receiptItemRepository
                .findAllByCompanyIdAndGoodsReceiptIdOrderByCreatedAtAsc(companyId, receiptId);
        return helper.toReceiptView(receipt, items, principal.hasPermission("INVENTORY_COST_VIEW"));
    }

    @Override
    @Transactional
    public GoodsReceiptView createReceipt(
            AuthenticatedPrincipal principal,
            CreateGoodsReceiptCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        String receiptNumber = command.receiptNumber().trim();
        if (receiptRepository.existsByCompanyIdAndReceiptNumberIgnoreCase(companyId, receiptNumber)) {
            throw new ConflictException(
                    "DUPLICATE_RECEIPT_NUMBER",
                    "Goods receipt number already exists: " + receiptNumber
            );
        }

        PurchaseOrderEntity po = orderRepository.findByIdAndCompanyIdForUpdate(command.purchaseOrderId(), companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", command.purchaseOrderId()));

        if (command.warehouseId() != null && !command.warehouseId().equals(po.getWarehouseId())) {
            throw new BusinessRuleException(
                    "WAREHOUSE_MISMATCH",
                    "Goods receipt warehouse must match purchase order destination warehouse " + po.getWarehouseId()
            );
        }
        helper.enforceWarehouseAccess(principal, po.getWarehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, po.getWarehouseId());

        if (po.getStatus() != PurchaseOrderStatus.APPROVED && po.getStatus() != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
            throw new BusinessRuleException(
                    "PURCHASE_ORDER_NOT_RECEIVABLE",
                    "Goods can only be received against APPROVED or PARTIALLY_RECEIVED purchase orders"
            );
        }

        List<PurchaseOrderItemEntity> poItems = orderItemRepository
                .findAllByCompanyIdAndPurchaseOrderIdForUpdate(companyId, po.getId());
        Map<UUID, PurchaseOrderItemEntity> poItemsById = poItems.stream()
                .collect(Collectors.toMap(PurchaseOrderItemEntity::getId, Function.identity()));

        Instant now = Instant.now();
        boolean anyDiscrepancy = false;
        BigDecimal totalEnteredStockAllLines = BigDecimal.ZERO;

        List<PreparedReceiptLine> preparedLines = new ArrayList<>(command.items().size());
        for (GoodsReceiptLineCommand line : command.items()) {
            PurchaseOrderItemEntity poItem = poItemsById.get(line.purchaseOrderItemId());
            if (poItem == null) {
                throw new ResourceNotFoundException("PurchaseOrderItem", line.purchaseOrderItemId());
            }

            BigDecimal accepted = normNonNegative(line.acceptedQuantity(), "acceptedQuantity");
            BigDecimal damaged = normNonNegative(line.damagedQuantity(), "damagedQuantity");
            BigDecimal quarantined = normNonNegative(line.quarantinedQuantity(), "quarantinedQuantity");
            BigDecimal rejected = normNonNegative(line.rejectedQuantity(), "rejectedQuantity");
            BigDecimal shortDelivered = normNonNegative(line.shortDeliveredQuantity(), "shortDeliveredQuantity");

            BigDecimal stockAdded = MoneyConstants.normalizeStorageAmount(
                    accepted.add(damaged).add(quarantined)
            );
            BigDecimal discrepancyTotal = MoneyConstants.normalizeStorageAmount(
                    damaged.add(quarantined).add(rejected).add(shortDelivered)
            );
            if (stockAdded.add(rejected).add(shortDelivered).compareTo(BigDecimal.ZERO) <= 0) {
                throw new BusinessRuleException(
                        "INVALID_RECEIPT_LINE",
                        "Receipt line must contain at least one positive inspection quantity"
                );
            }
            String discrepancyReason = helper.trimToNull(line.discrepancyReason());
            if (discrepancyTotal.compareTo(BigDecimal.ZERO) > 0) {
                anyDiscrepancy = true;
                if (discrepancyReason == null) {
                    throw new BusinessRuleException(
                            "DISCREPANCY_REASON_REQUIRED",
                            "discrepancyReason is required when reporting damaged, quarantined, rejected, or short-delivered stock"
                    );
                }
            }

            poItem.applyReceiptInspection(stockAdded, rejected, shortDelivered);
            totalEnteredStockAllLines = MoneyConstants.normalizeStorageAmount(
                    totalEnteredStockAllLines.add(stockAdded)
            );
            preparedLines.add(new PreparedReceiptLine(
                    line, poItem, accepted, damaged, quarantined, rejected, shortDelivered, stockAdded, discrepancyReason
            ));
        }

        GoodsReceiptInspectionStatus receiptStatus;
        if (!anyDiscrepancy) {
            receiptStatus = GoodsReceiptInspectionStatus.ACCEPTED;
        } else if (totalEnteredStockAllLines.compareTo(BigDecimal.ZERO) == 0) {
            receiptStatus = GoodsReceiptInspectionStatus.REJECTED;
        } else {
            receiptStatus = GoodsReceiptInspectionStatus.PARTIAL_DISCREPANCY;
        }

        GoodsReceiptEntity receipt = receiptRepository.saveAndFlush(new GoodsReceiptEntity(
                companyId,
                receiptNumber,
                po.getId(),
                po.getSupplierId(),
                po.getWarehouseId(),
                helper.trimToNull(command.supplierDeliveryNote()),
                principal.principalId(),
                command.inspectedByUserId() != null ? command.inspectedByUserId() : principal.principalId(),
                now,
                receiptStatus,
                helper.trimToNull(command.notes())
        ));

        List<GoodsReceiptItemEntity> savedItems = new ArrayList<>(preparedLines.size());
        for (PreparedReceiptLine p : preparedLines) {
            UUID movementId = null;
            if (p.stockAdded().compareTo(BigDecimal.ZERO) > 0) {
                MovementView movement = inventoryOperationsPort.receiveInspectedGoods(new ReceiveInspectedGoodsCommand(
                        companyId,
                        po.getWarehouseId(),
                        p.poItem().getProductVariantId(),
                        p.accepted(),
                        p.damaged(),
                        p.quarantined(),
                        p.poItem().getUnitPrice(),
                        po.getCurrency(),
                        "GOODS_RECEIPT",
                        helper.trimToNull(p.line().batchNumber()),
                        p.line().manufactureDate(),
                        p.line().expiryDate(),
                        p.line().acceptedSerialNumbers(),
                        p.line().damagedSerialNumbers(),
                        p.line().quarantinedSerialNumbers(),
                        "GOODS_RECEIPT",
                        receipt.getId(),
                        receipt.getReceiptNumber(),
                        p.discrepancyReason() != null
                                ? p.discrepancyReason()
                                : "Goods received against PO " + po.getPoNumber(),
                        principal.principalId(),
                        principal.actorType(),
                        ipAddress
                ));
                movementId = movement.id();
            }

            savedItems.add(receiptItemRepository.save(new GoodsReceiptItemEntity(
                    companyId,
                    receipt.getId(),
                    p.poItem().getId(),
                    p.poItem().getProductVariantId(),
                    p.accepted(),
                    p.damaged(),
                    p.quarantined(),
                    p.rejected(),
                    p.shortDelivered(),
                    p.poItem().getUnitPrice(),
                    po.getCurrency(),
                    helper.trimToNull(p.line().batchNumber()),
                    p.line().manufactureDate(),
                    p.line().expiryDate(),
                    helper.serializeSerials(cleanSerials(p.line().acceptedSerialNumbers())),
                    helper.serializeSerials(cleanSerials(p.line().damagedSerialNumbers())),
                    helper.serializeSerials(cleanSerials(p.line().quarantinedSerialNumbers())),
                    p.discrepancyReason(),
                    movementId
            )));
            orderItemRepository.save(p.poItem());
        }

        boolean anyStockReceivedTotal = poItems.stream()
                .anyMatch(i -> i.getReceivedQuantity().compareTo(BigDecimal.ZERO) > 0);
        boolean allFullyReceived = poItems.stream().allMatch(PurchaseOrderItemEntity::isFullyReceived);
        po.applyReceiptProgress(anyStockReceivedTotal, allFullyReceived);
        orderRepository.save(po);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId,
                "GoodsReceipt",
                receipt.getId(),
                "PROCUREMENT_GOODS_RECEIVED",
                Map.of(
                        "goodsReceiptId", receipt.getId(),
                        "receiptNumber", receipt.getReceiptNumber(),
                        "purchaseOrderId", po.getId(),
                        "poNumber", po.getPoNumber(),
                        "inspectionStatus", receipt.getInspectionStatus().name()
                )
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "GOODS_RECEIPT_CREATED",
                "GoodsReceipt",
                receipt.getId(),
                null,
                Map.of(
                        "receiptNumber", receipt.getReceiptNumber(),
                        "purchaseOrderId", po.getId(),
                        "inspectionStatus", receipt.getInspectionStatus().name(),
                        "poStatus", po.getStatus().name()
                ),
                ipAddress
        ));
        return helper.toReceiptView(receipt, savedItems, principal.hasPermission("INVENTORY_COST_VIEW"));
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<ReceivablePurchaseOrderView> listReceivableOrders(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID warehouseId,
            String search,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        String q = helper.trimToNull(search);
        List<PurchaseOrderStatus> receivableStatuses = List.of(
                PurchaseOrderStatus.APPROVED,
                PurchaseOrderStatus.PARTIALLY_RECEIVED
        );

        Specification<PurchaseOrderEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            predicates.add(root.get("status").in(receivableStatuses));
            if (supplierId != null) {
                predicates.add(cb.equal(root.get("supplierId"), supplierId));
            }
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (q != null) {
                String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("poNumber")), pattern),
                        cb.like(cb.lower(root.get("supplierNameSnapshot")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return PagedResponse.from(orderRepository.findAll(spec, pageable).map(helper::toReceivableOrderView));
    }

    @Override
    @Transactional(readOnly = true)
    public ReceivablePurchaseOrderDetailView getReceivableOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        PurchaseOrderEntity po = orderRepository.findByIdAndCompanyId(purchaseOrderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("ReceivablePurchaseOrder", purchaseOrderId));
        if (po.getStatus() != PurchaseOrderStatus.APPROVED && po.getStatus() != PurchaseOrderStatus.PARTIALLY_RECEIVED) {
            throw new ResourceNotFoundException("ReceivablePurchaseOrder", purchaseOrderId);
        }
        helper.enforceWarehouseAccess(principal, po.getWarehouseId());
        List<PurchaseOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndPurchaseOrderIdOrderByCreatedAtAsc(companyId, po.getId());
        return helper.toReceivableOrderDetailView(po, items);
    }

    private BigDecimal normNonNegative(BigDecimal raw, String field) {
        BigDecimal value = MoneyConstants.normalizeStorageAmount(raw != null ? raw : BigDecimal.ZERO);
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessRuleException("INVALID_QUANTITY", field + " must not be negative");
        }
        return value;
    }

    private List<String> cleanSerials(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        return raw.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).toList();
    }

    private record PreparedReceiptLine(
            GoodsReceiptLineCommand line,
            PurchaseOrderItemEntity poItem,
            BigDecimal accepted,
            BigDecimal damaged,
            BigDecimal quarantined,
            BigDecimal rejected,
            BigDecimal shortDelivered,
            BigDecimal stockAdded,
            String discrepancyReason
    ) {
    }
}

