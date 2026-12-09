package com.company.inventory.procurement.infrastructure;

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
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.organization.application.WarehouseLookupPort;
import com.company.inventory.procurement.application.PurchaseOrderService;
import com.company.inventory.procurement.domain.CompanyProcurementPolicyEntity;
import com.company.inventory.procurement.domain.GoodsReceiptEntity;
import com.company.inventory.procurement.domain.ProcurementApprovalAction;
import com.company.inventory.procurement.domain.ProcurementApprovalHistoryEntity;
import com.company.inventory.procurement.domain.ProcurementDocumentType;
import com.company.inventory.procurement.domain.PurchaseOrderEntity;
import com.company.inventory.procurement.domain.PurchaseOrderItemEntity;
import com.company.inventory.procurement.domain.PurchaseOrderStatus;
import com.company.inventory.supplier.application.SupplierLookupPort;
import com.company.inventory.supplier.application.SupplierLookupPort.SupplierProductSummary;
import com.company.inventory.supplier.application.SupplierLookupPort.SupplierSummary;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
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

@Service
class JpaPurchaseOrderService implements PurchaseOrderService {

    private final PurchaseOrderRepository orderRepository;
    private final PurchaseOrderItemRepository orderItemRepository;
    private final ProcurementApprovalHistoryRepository approvalHistoryRepository;
    private final GoodsReceiptRepository goodsReceiptRepository;
    private final ProcurementSupportHelper helper;
    private final CompanyManagementPort companyManagementPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final CatalogLookupPort catalogLookupPort;
    private final SupplierLookupPort supplierLookupPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaPurchaseOrderService(
            PurchaseOrderRepository orderRepository,
            PurchaseOrderItemRepository orderItemRepository,
            ProcurementApprovalHistoryRepository approvalHistoryRepository,
            GoodsReceiptRepository goodsReceiptRepository,
            ProcurementSupportHelper helper,
            CompanyManagementPort companyManagementPort,
            WarehouseLookupPort warehouseLookupPort,
            CatalogLookupPort catalogLookupPort,
            SupplierLookupPort supplierLookupPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.approvalHistoryRepository = approvalHistoryRepository;
        this.goodsReceiptRepository = goodsReceiptRepository;
        this.helper = helper;
        this.companyManagementPort = companyManagementPort;
        this.warehouseLookupPort = warehouseLookupPort;
        this.catalogLookupPort = catalogLookupPort;
        this.supplierLookupPort = supplierLookupPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<PurchaseOrderView> listOrders(
            AuthenticatedPrincipal principal,
            UUID supplierId,
            UUID warehouseId,
            String status,
            String search,
            Pageable pageable
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, warehouseId);
        if (!principal.companyWideLocationAccess() && principal.allowedWarehouseIds().isEmpty()) {
            return PagedResponse.from(Page.empty(pageable));
        }
        PurchaseOrderStatus parsedStatus = helper.parsePurchaseOrderStatus(status);
        String q = helper.trimToNull(search);

        Specification<PurchaseOrderEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (supplierId != null) {
                predicates.add(cb.equal(root.get("supplierId"), supplierId));
            }
            if (warehouseId != null) {
                predicates.add(cb.equal(root.get("warehouseId"), warehouseId));
            } else if (!principal.companyWideLocationAccess()) {
                predicates.add(root.get("warehouseId").in(principal.allowedWarehouseIds()));
            }
            if (parsedStatus != null) {
                predicates.add(cb.equal(root.get("status"), parsedStatus));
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

        return PagedResponse.from(orderRepository.findAll(spec, pageable).map(helper::toOrderView));
    }

    @Override
    @Transactional(readOnly = true)
    public PurchaseOrderDetailView getOrder(AuthenticatedPrincipal principal, UUID purchaseOrderId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        PurchaseOrderEntity po = orderRepository.findByIdAndCompanyId(purchaseOrderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", purchaseOrderId));
        helper.enforceWarehouseAccess(principal, po.getWarehouseId());
        return loadDetail(companyId, po);
    }

    @Override
    @Transactional(readOnly = true)
    public PurchaseOrderTrackingView getOrderTracking(AuthenticatedPrincipal principal, UUID purchaseOrderId) {
        PurchaseOrderDetailView detail = getOrder(principal, purchaseOrderId);
        BigDecimal totalOrdered = BigDecimal.ZERO;
        BigDecimal totalReceived = BigDecimal.ZERO;
        BigDecimal totalOutstanding = BigDecimal.ZERO;
        BigDecimal totalRejected = BigDecimal.ZERO;
        BigDecimal totalShort = BigDecimal.ZERO;

        for (PurchaseOrderItemView item : detail.items()) {
            totalOrdered = totalOrdered.add(item.orderedQuantity());
            totalReceived = totalReceived.add(item.receivedQuantity());
            totalOutstanding = totalOutstanding.add(item.outstandingQuantity());
            totalRejected = totalRejected.add(item.rejectedQuantity());
            totalShort = totalShort.add(item.shortDeliveredQuantity());
        }

        return new PurchaseOrderTrackingView(
                detail.id(),
                detail.poNumber(),
                detail.status(),
                detail.warehouseId(),
                MoneyConstants.normalizeStorageAmount(totalOrdered),
                MoneyConstants.normalizeStorageAmount(totalReceived),
                MoneyConstants.normalizeStorageAmount(totalOutstanding),
                MoneyConstants.normalizeStorageAmount(totalRejected),
                MoneyConstants.normalizeStorageAmount(totalShort),
                detail.items(),
                detail.receipts()
        );
    }

    @Override
    @Transactional
    public PurchaseOrderDetailView createOrder(
            AuthenticatedPrincipal principal,
            CreatePurchaseOrderCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, command.warehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, command.warehouseId());

        String poNumber = command.poNumber().trim();
        if (orderRepository.existsByCompanyIdAndPoNumberIgnoreCase(companyId, poNumber)) {
            throw new ConflictException("DUPLICATE_PO_NUMBER", "Purchase order number already exists: " + poNumber);
        }

        SupplierSummary supplier = supplierLookupPort.requireActiveSupplier(companyId, command.supplierId());
        String currency = helper.resolveCurrency(command.currency(), company.defaultCurrency());

        PurchaseOrderEntity po = orderRepository.saveAndFlush(new PurchaseOrderEntity(
                companyId,
                poNumber,
                supplier.supplierId(),
                command.warehouseId(),
                null,
                supplier.supplierCode(),
                supplier.supplierName(),
                currency,
                BigDecimal.ZERO,
                command.expectedDeliveryDate(),
                principal.principalId(),
                helper.trimToNull(command.notes())
        ));

        BigDecimal subtotal = persistOrderItems(companyId, po.getId(), supplier.supplierId(), command.items());
        po.updateDraft(command.expectedDeliveryDate(), helper.trimToNull(command.notes()), subtotal);
        orderRepository.save(po);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "PurchaseOrder", po.getId(), "PROCUREMENT_PO_CREATED",
                Map.of("purchaseOrderId", po.getId(), "poNumber", po.getPoNumber(), "supplierId", supplier.supplierId())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_ORDER_CREATED", "PurchaseOrder", po.getId(),
                null, Map.of("poNumber", po.getPoNumber(), "totalAmount", subtotal), ipAddress
        ));
        return loadDetail(companyId, po);
    }

    @Override
    @Transactional
    public PurchaseOrderDetailView updateOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            UpdatePurchaseOrderCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseOrderEntity po = orderRepository.findByIdAndCompanyIdForUpdate(purchaseOrderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", purchaseOrderId));
        helper.enforceWarehouseAccess(principal, po.getWarehouseId());

        BigDecimal subtotal = po.getSubtotalAmount();
        if (command.items() != null) {
            if (command.items().isEmpty()) {
                throw new BusinessRuleException("EMPTY_PURCHASE_ORDER", "Purchase order must have at least one line item");
            }
            if (po.getStatus() != PurchaseOrderStatus.DRAFT) {
                throw new BusinessRuleException("PURCHASE_ORDER_NOT_EDITABLE", "Only DRAFT purchase orders can be modified");
            }
            orderItemRepository.deleteAllByCompanyIdAndPurchaseOrderId(companyId, po.getId());
            orderItemRepository.flush();
            subtotal = persistOrderItems(companyId, po.getId(), po.getSupplierId(), command.items());
        }

        po.updateDraft(
                command.expectedDeliveryDate() != null ? command.expectedDeliveryDate() : po.getExpectedDeliveryDate(),
                command.notes() != null ? helper.trimToNull(command.notes()) : po.getNotes(),
                subtotal
        );
        orderRepository.save(po);

        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_ORDER_UPDATED", "PurchaseOrder", po.getId(),
                null, Map.of("poNumber", po.getPoNumber(), "totalAmount", po.getTotalAmount()), ipAddress
        ));
        return loadDetail(companyId, po);
    }

    @Override
    @Transactional
    public PurchaseOrderDetailView submitOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            String notes,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseOrderEntity po = orderRepository.findByIdAndCompanyIdForUpdate(purchaseOrderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", purchaseOrderId));
        helper.enforceWarehouseAccess(principal, po.getWarehouseId());

        List<PurchaseOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndPurchaseOrderIdForUpdate(companyId, purchaseOrderId);
        if (items.isEmpty()) {
            throw new BusinessRuleException("EMPTY_PURCHASE_ORDER", "Purchase order must contain at least one item");
        }

        CompanyProcurementPolicyEntity policy = helper.resolveOrCreatePolicy(companyId);
        boolean requiresApproval = policy.requiresApprovalForAmount(po.getTotalAmount());
        Instant now = Instant.now();

        po.submit(requiresApproval, now);
        orderRepository.save(po);

        helper.recordApprovalHistory(
                companyId, ProcurementDocumentType.PURCHASE_ORDER, po.getId(),
                ProcurementApprovalAction.SUBMITTED, notes, principal, now
        );
        if (!requiresApproval) {
            helper.recordApprovalHistory(
                    companyId, ProcurementDocumentType.PURCHASE_ORDER, po.getId(),
                    ProcurementApprovalAction.AUTO_APPROVED,
                    "Auto-approved under company procurement policy threshold",
                    principal, now
            );
        }

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "PurchaseOrder", po.getId(), "PROCUREMENT_PO_SUBMITTED",
                Map.of("purchaseOrderId", po.getId(), "poNumber", po.getPoNumber(), "status", po.getStatus().name())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_ORDER_SUBMITTED", "PurchaseOrder", po.getId(),
                null, Map.of("poNumber", po.getPoNumber(), "status", po.getStatus().name()), ipAddress
        ));
        return loadDetail(companyId, po);
    }

    @Override
    @Transactional
    public PurchaseOrderDetailView approveOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            String notes,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseOrderEntity po = orderRepository.findByIdAndCompanyIdForUpdate(purchaseOrderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", purchaseOrderId));
        helper.enforceWarehouseAccess(principal, po.getWarehouseId());

        CompanyProcurementPolicyEntity policy = helper.resolveOrCreatePolicy(companyId);
        Instant now = Instant.now();
        po.approve(principal.principalId(), policy.isAllowCreatorSelfApproval(), now);
        orderRepository.save(po);

        helper.recordApprovalHistory(
                companyId, ProcurementDocumentType.PURCHASE_ORDER, po.getId(),
                ProcurementApprovalAction.APPROVED, notes, principal, now
        );

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "PurchaseOrder", po.getId(), "PROCUREMENT_PO_APPROVED",
                Map.of("purchaseOrderId", po.getId(), "poNumber", po.getPoNumber())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_ORDER_APPROVED", "PurchaseOrder", po.getId(),
                null, Map.of("poNumber", po.getPoNumber()), ipAddress
        ));
        return loadDetail(companyId, po);
    }

    @Override
    @Transactional
    public PurchaseOrderDetailView rejectOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            String reason,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseOrderEntity po = orderRepository.findByIdAndCompanyIdForUpdate(purchaseOrderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", purchaseOrderId));
        helper.enforceWarehouseAccess(principal, po.getWarehouseId());

        Instant now = Instant.now();
        po.reject(principal.principalId(), reason, now);
        orderRepository.save(po);

        helper.recordApprovalHistory(
                companyId, ProcurementDocumentType.PURCHASE_ORDER, po.getId(),
                ProcurementApprovalAction.REJECTED, reason, principal, now
        );

        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_ORDER_REJECTED", "PurchaseOrder", po.getId(),
                null, Map.of("poNumber", po.getPoNumber(), "reason", po.getRejectionReason()), ipAddress
        ));
        return loadDetail(companyId, po);
    }

    @Override
    @Transactional
    public PurchaseOrderDetailView cancelOrder(
            AuthenticatedPrincipal principal,
            UUID purchaseOrderId,
            String reason,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseOrderEntity po = orderRepository.findByIdAndCompanyIdForUpdate(purchaseOrderId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseOrder", purchaseOrderId));
        helper.enforceWarehouseAccess(principal, po.getWarehouseId());

        List<PurchaseOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndPurchaseOrderIdForUpdate(companyId, purchaseOrderId);
        BigDecimal totalReceived = items.stream()
                .map(PurchaseOrderItemEntity::getReceivedQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Instant now = Instant.now();
        po.cancel(principal.principalId(), helper.trimToNull(reason), totalReceived, now);
        orderRepository.save(po);

        helper.recordApprovalHistory(
                companyId, ProcurementDocumentType.PURCHASE_ORDER, po.getId(),
                ProcurementApprovalAction.CANCELLED, reason, principal, now
        );

        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_ORDER_CANCELLED", "PurchaseOrder", po.getId(),
                null, Map.of("poNumber", po.getPoNumber()), ipAddress
        ));
        return loadDetail(companyId, po);
    }

    private BigDecimal persistOrderItems(
            UUID companyId,
            UUID poId,
            UUID supplierId,
            List<PurchaseOrderLineCommand> lines
    ) {
        BigDecimal subtotal = BigDecimal.ZERO;
        for (PurchaseOrderLineCommand line : lines) {
            ProductVariantSummary variant = catalogLookupPort.requireActiveVariant(companyId, line.productVariantId());
            SupplierProductSummary supplierProduct = supplierLookupPort.findSupplierProduct(
                    companyId, supplierId, variant.variantId()).orElse(null);
            BigDecimal unitPrice = helper.resolveUnitPrice(line.unitPrice(), supplierProduct, null, variant);

            PurchaseOrderItemEntity item = orderItemRepository.save(new PurchaseOrderItemEntity(
                    companyId,
                    poId,
                    null,
                    variant.variantId(),
                    variant.sku(),
                    supplierProduct != null ? supplierProduct.supplierSku() : null,
                    variant.productName(),
                    variant.variantName(),
                    line.orderedQuantity(),
                    unitPrice,
                    helper.trimToNull(line.notes())
            ));
            subtotal = MoneyConstants.normalizeStorageAmount(subtotal.add(item.getLineTotal()));
        }
        return subtotal;
    }

    private PurchaseOrderDetailView loadDetail(UUID companyId, PurchaseOrderEntity po) {
        List<PurchaseOrderItemEntity> items = orderItemRepository
                .findAllByCompanyIdAndPurchaseOrderIdOrderByCreatedAtAsc(companyId, po.getId());
        List<ProcurementApprovalHistoryEntity> history = approvalHistoryRepository
                .findAllByCompanyIdAndDocumentTypeAndDocumentIdOrderByOccurredAtAsc(
                        companyId, ProcurementDocumentType.PURCHASE_ORDER, po.getId());
        List<GoodsReceiptEntity> receipts = goodsReceiptRepository
                .findAllByCompanyIdAndPurchaseOrderIdOrderByReceivedAtDesc(companyId, po.getId());
        return helper.toOrderDetailView(po, items, history, receipts);
    }
}

