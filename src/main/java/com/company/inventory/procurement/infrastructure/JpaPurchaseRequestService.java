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
import com.company.inventory.procurement.application.PurchaseOrderService.PurchaseOrderDetailView;
import com.company.inventory.procurement.application.PurchaseRequestService;
import com.company.inventory.procurement.domain.CompanyProcurementPolicyEntity;
import com.company.inventory.procurement.domain.ProcurementApprovalAction;
import com.company.inventory.procurement.domain.ProcurementApprovalHistoryEntity;
import com.company.inventory.procurement.domain.ProcurementDocumentType;
import com.company.inventory.procurement.domain.PurchaseOrderEntity;
import com.company.inventory.procurement.domain.PurchaseOrderItemEntity;
import com.company.inventory.procurement.domain.PurchaseRequestEntity;
import com.company.inventory.procurement.domain.PurchaseRequestItemEntity;
import com.company.inventory.procurement.domain.PurchaseRequestStatus;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
class JpaPurchaseRequestService implements PurchaseRequestService {

    private final PurchaseRequestRepository requestRepository;
    private final PurchaseRequestItemRepository requestItemRepository;
    private final PurchaseOrderRepository orderRepository;
    private final PurchaseOrderItemRepository orderItemRepository;
    private final ProcurementApprovalHistoryRepository approvalHistoryRepository;
    private final ProcurementSupportHelper helper;
    private final CompanyManagementPort companyManagementPort;
    private final WarehouseLookupPort warehouseLookupPort;
    private final CatalogLookupPort catalogLookupPort;
    private final SupplierLookupPort supplierLookupPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaPurchaseRequestService(
            PurchaseRequestRepository requestRepository,
            PurchaseRequestItemRepository requestItemRepository,
            PurchaseOrderRepository orderRepository,
            PurchaseOrderItemRepository orderItemRepository,
            ProcurementApprovalHistoryRepository approvalHistoryRepository,
            ProcurementSupportHelper helper,
            CompanyManagementPort companyManagementPort,
            WarehouseLookupPort warehouseLookupPort,
            CatalogLookupPort catalogLookupPort,
            SupplierLookupPort supplierLookupPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.requestRepository = requestRepository;
        this.requestItemRepository = requestItemRepository;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.approvalHistoryRepository = approvalHistoryRepository;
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
    public PagedResponse<PurchaseRequestView> listRequests(
            AuthenticatedPrincipal principal,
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
        PurchaseRequestStatus parsedStatus = helper.parsePurchaseRequestStatus(status);
        String q = helper.trimToNull(search);

        Specification<PurchaseRequestEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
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
                        cb.like(cb.lower(root.get("requestNumber")), pattern),
                        cb.like(cb.lower(root.get("title")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };

        return PagedResponse.from(requestRepository.findAll(spec, pageable).map(helper::toRequestView));
    }

    @Override
    @Transactional(readOnly = true)
    public PurchaseRequestDetailView getRequest(AuthenticatedPrincipal principal, UUID requestId) {
        UUID companyId = helper.requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        PurchaseRequestEntity pr = requestRepository.findByIdAndCompanyId(requestId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", requestId));
        helper.enforceWarehouseAccess(principal, pr.getWarehouseId());
        return loadDetail(companyId, pr);
    }

    @Override
    @Transactional
    public PurchaseRequestDetailView createRequest(
            AuthenticatedPrincipal principal,
            CreatePurchaseRequestCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        helper.enforceWarehouseAccess(principal, command.warehouseId());
        warehouseLookupPort.requireActiveWarehouse(companyId, command.warehouseId());

        String reqNo = command.requestNumber().trim();
        if (requestRepository.existsByCompanyIdAndRequestNumberIgnoreCase(companyId, reqNo)) {
            throw new ConflictException(
                    "DUPLICATE_PURCHASE_REQUEST_NUMBER",
                    "Purchase request number already exists: " + reqNo
            );
        }

        PurchaseRequestEntity pr = requestRepository.saveAndFlush(new PurchaseRequestEntity(
                companyId,
                reqNo,
                command.warehouseId(),
                command.title().trim(),
                helper.trimToNull(command.justification()),
                command.neededByDate(),
                principal.principalId()
        ));

        for (PurchaseRequestLineCommand line : command.items()) {
            ProductVariantSummary variant = catalogLookupPort.requireActiveVariant(companyId, line.productVariantId());
            if (line.preferredSupplierId() != null) {
                supplierLookupPort.requireActiveSupplier(companyId, line.preferredSupplierId());
            }
            requestItemRepository.save(new PurchaseRequestItemEntity(
                    companyId,
                    pr.getId(),
                    variant.variantId(),
                    line.preferredSupplierId(),
                    variant.sku(),
                    variant.productName(),
                    variant.variantName(),
                    line.requestedQuantity(),
                    line.estimatedUnitPrice(),
                    company.defaultCurrency(),
                    helper.trimToNull(line.notes())
            ));
        }

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PURCHASE_REQUEST_CREATED",
                "PurchaseRequest",
                pr.getId(),
                null,
                Map.of("requestNumber", pr.getRequestNumber(), "warehouseId", pr.getWarehouseId()),
                ipAddress
        ));
        return loadDetail(companyId, pr);
    }

    @Override
    @Transactional
    public PurchaseRequestDetailView submitRequest(
            AuthenticatedPrincipal principal,
            UUID requestId,
            String notes,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseRequestEntity pr = requestRepository.findByIdAndCompanyIdForUpdate(requestId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", requestId));
        helper.enforceWarehouseAccess(principal, pr.getWarehouseId());

        List<PurchaseRequestItemEntity> items = requestItemRepository
                .findAllByCompanyIdAndPurchaseRequestIdForUpdate(companyId, requestId);
        if (items.isEmpty()) {
            throw new BusinessRuleException("EMPTY_PURCHASE_REQUEST", "Purchase request must have at least one item");
        }

        Instant now = Instant.now();
        CompanyProcurementPolicyEntity policy = helper.resolveOrCreatePolicy(companyId);
        if (policy.isApprovalRequired()) {
            pr.submit(now);
            requestRepository.save(pr);
            helper.recordApprovalHistory(
                    companyId, ProcurementDocumentType.PURCHASE_REQUEST, pr.getId(),
                    ProcurementApprovalAction.SUBMITTED, notes, principal, now
            );
        } else {
            pr.autoApprove(now);
            requestRepository.save(pr);
            helper.recordApprovalHistory(
                    companyId, ProcurementDocumentType.PURCHASE_REQUEST, pr.getId(),
                    ProcurementApprovalAction.SUBMITTED, notes, principal, now
            );
            helper.recordApprovalHistory(
                    companyId, ProcurementDocumentType.PURCHASE_REQUEST, pr.getId(),
                    ProcurementApprovalAction.AUTO_APPROVED,
                    "Auto-approved because company procurement policy does not require approval",
                    principal, now
            );
        }

        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_REQUEST_SUBMITTED", "PurchaseRequest", pr.getId(),
                null, Map.of("status", pr.getStatus().name()), ipAddress
        ));
        return loadDetail(companyId, pr);
    }

    @Override
    @Transactional
    public PurchaseRequestDetailView approveRequest(
            AuthenticatedPrincipal principal,
            UUID requestId,
            String notes,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseRequestEntity pr = requestRepository.findByIdAndCompanyIdForUpdate(requestId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", requestId));
        helper.enforceWarehouseAccess(principal, pr.getWarehouseId());

        CompanyProcurementPolicyEntity policy = helper.resolveOrCreatePolicy(companyId);
        Instant now = Instant.now();
        pr.approve(principal.principalId(), policy.isAllowCreatorSelfApproval(), now);
        requestRepository.save(pr);

        helper.recordApprovalHistory(
                companyId, ProcurementDocumentType.PURCHASE_REQUEST, pr.getId(),
                ProcurementApprovalAction.APPROVED, notes, principal, now
        );
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_REQUEST_APPROVED", "PurchaseRequest", pr.getId(),
                null, Map.of("requestNumber", pr.getRequestNumber()), ipAddress
        ));
        return loadDetail(companyId, pr);
    }

    @Override
    @Transactional
    public PurchaseRequestDetailView rejectRequest(
            AuthenticatedPrincipal principal,
            UUID requestId,
            String reason,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseRequestEntity pr = requestRepository.findByIdAndCompanyIdForUpdate(requestId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", requestId));
        helper.enforceWarehouseAccess(principal, pr.getWarehouseId());
        if (reason == null || reason.isBlank()) {
            throw new BusinessRuleException("REJECTION_REASON_REQUIRED", "Rejection reason is required");
        }

        Instant now = Instant.now();
        pr.reject(principal.principalId(), reason.trim(), now);
        requestRepository.save(pr);

        helper.recordApprovalHistory(
                companyId, ProcurementDocumentType.PURCHASE_REQUEST, pr.getId(),
                ProcurementApprovalAction.REJECTED, reason, principal, now
        );
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_REQUEST_REJECTED", "PurchaseRequest", pr.getId(),
                null, Map.of("requestNumber", pr.getRequestNumber(), "reason", reason.trim()), ipAddress
        ));
        return loadDetail(companyId, pr);
    }

    @Override
    @Transactional
    public PurchaseRequestDetailView cancelRequest(
            AuthenticatedPrincipal principal,
            UUID requestId,
            String reason,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseRequestEntity pr = requestRepository.findByIdAndCompanyIdForUpdate(requestId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", requestId));
        helper.enforceWarehouseAccess(principal, pr.getWarehouseId());

        Instant now = Instant.now();
        pr.cancel(principal.principalId(), helper.trimToNull(reason), now);
        requestRepository.save(pr);

        helper.recordApprovalHistory(
                companyId, ProcurementDocumentType.PURCHASE_REQUEST, pr.getId(),
                ProcurementApprovalAction.CANCELLED, reason, principal, now
        );
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_REQUEST_CANCELLED", "PurchaseRequest", pr.getId(),
                null, Map.of("requestNumber", pr.getRequestNumber()), ipAddress
        ));
        return loadDetail(companyId, pr);
    }

    @Override
    @Transactional
    public PurchaseOrderDetailView convertToPurchaseOrder(
            AuthenticatedPrincipal principal,
            UUID requestId,
            ConvertToPurchaseOrderCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PurchaseRequestEntity pr = requestRepository.findByIdAndCompanyIdForUpdate(requestId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("PurchaseRequest", requestId));
        helper.enforceWarehouseAccess(principal, pr.getWarehouseId());

        UUID targetWarehouseId = command.warehouseId() != null ? command.warehouseId() : pr.getWarehouseId();
        helper.enforceWarehouseAccess(principal, targetWarehouseId);
        warehouseLookupPort.requireActiveWarehouse(companyId, targetWarehouseId);
        SupplierSummary supplier = supplierLookupPort.requireActiveSupplier(companyId, command.supplierId());

        String poNumber = command.poNumber().trim();
        if (orderRepository.existsByCompanyIdAndPoNumberIgnoreCase(companyId, poNumber)) {
            throw new ConflictException("DUPLICATE_PO_NUMBER", "Purchase order number already exists: " + poNumber);
        }

        List<PurchaseRequestItemEntity> prItems = requestItemRepository
                .findAllByCompanyIdAndPurchaseRequestIdForUpdate(companyId, requestId);
        Map<UUID, PurchaseRequestItemEntity> byId = prItems.stream()
                .collect(Collectors.toMap(PurchaseRequestItemEntity::getId, Function.identity()));

        List<ConvertLineCommand> linesToConvert;
        if (command.items() == null || command.items().isEmpty()) {
            linesToConvert = prItems.stream()
                    .filter(i -> i.remainingConvertibleQuantity().compareTo(BigDecimal.ZERO) > 0)
                    .map(i -> new ConvertLineCommand(i.getId(), i.remainingConvertibleQuantity(), null, i.getNotes()))
                    .toList();
        } else {
            linesToConvert = command.items();
        }

        if (linesToConvert.isEmpty()) {
            throw new BusinessRuleException(
                    "NO_CONVERTIBLE_ITEMS",
                    "No remaining quantities available to convert on purchase request " + pr.getRequestNumber()
            );
        }

        PurchaseOrderEntity po = orderRepository.saveAndFlush(new PurchaseOrderEntity(
                companyId,
                poNumber,
                supplier.supplierId(),
                targetWarehouseId,
                pr.getId(),
                supplier.supplierCode(),
                supplier.supplierName(),
                company.defaultCurrency(),
                BigDecimal.ZERO,
                command.expectedDeliveryDate(),
                principal.principalId(),
                helper.trimToNull(command.notes())
        ));

        BigDecimal subtotal = BigDecimal.ZERO;
        List<PurchaseOrderItemEntity> createdPoItems = new ArrayList<>();
        for (ConvertLineCommand line : linesToConvert) {
            PurchaseRequestItemEntity prItem = byId.get(line.purchaseRequestItemId());
            if (prItem == null) {
                throw new ResourceNotFoundException("PurchaseRequestItem", line.purchaseRequestItemId());
            }
            BigDecimal convertQty = line.quantity() != null
                    ? line.quantity()
                    : prItem.remainingConvertibleQuantity();
            prItem.recordConverted(convertQty);
            requestItemRepository.save(prItem);

            ProductVariantSummary variant = catalogLookupPort.requireActiveVariant(
                    companyId, prItem.getProductVariantId());
            SupplierProductSummary supplierProduct = supplierLookupPort.findSupplierProduct(
                    companyId, supplier.supplierId(), variant.variantId()).orElse(null);
            BigDecimal unitPrice = helper.resolveUnitPrice(
                    line.unitPrice(), supplierProduct, prItem.getEstimatedUnitPrice(), variant);

            PurchaseOrderItemEntity poItem = orderItemRepository.save(new PurchaseOrderItemEntity(
                    companyId,
                    po.getId(),
                    prItem.getId(),
                    variant.variantId(),
                    variant.sku(),
                    supplierProduct != null ? supplierProduct.supplierSku() : null,
                    variant.productName(),
                    variant.variantName(),
                    convertQty,
                    unitPrice,
                    helper.trimToNull(line.notes()) != null ? helper.trimToNull(line.notes()) : prItem.getNotes()
            ));
            createdPoItems.add(poItem);
            subtotal = MoneyConstants.normalizeStorageAmount(subtotal.add(poItem.getLineTotal()));
        }

        boolean allConverted = prItems.stream()
                .allMatch(i -> i.remainingConvertibleQuantity().compareTo(BigDecimal.ZERO) == 0);
        pr.applyConversionProgress(allConverted);
        requestRepository.save(pr);

        po.updateDraft(command.expectedDeliveryDate(), helper.trimToNull(command.notes()), subtotal);
        orderRepository.save(po);

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "PurchaseOrder", po.getId(), "PROCUREMENT_PO_CREATED",
                Map.of("purchaseOrderId", po.getId(), "poNumber", po.getPoNumber(), "purchaseRequestId", pr.getId())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PURCHASE_REQUEST_CONVERTED_TO_PO", "PurchaseRequest", pr.getId(),
                null, Map.of("purchaseOrderId", po.getId(), "poNumber", po.getPoNumber()), ipAddress
        ));

        List<ProcurementApprovalHistoryEntity> poHistory = approvalHistoryRepository
                .findAllByCompanyIdAndDocumentTypeAndDocumentIdOrderByOccurredAtAsc(
                        companyId, ProcurementDocumentType.PURCHASE_ORDER, po.getId());
        return helper.toOrderDetailView(po, createdPoItems, poHistory, List.of());
    }

    private PurchaseRequestDetailView loadDetail(UUID companyId, PurchaseRequestEntity pr) {
        List<PurchaseRequestItemEntity> items = requestItemRepository
                .findAllByCompanyIdAndPurchaseRequestIdOrderByCreatedAtAsc(companyId, pr.getId());
        List<ProcurementApprovalHistoryEntity> history = approvalHistoryRepository
                .findAllByCompanyIdAndDocumentTypeAndDocumentIdOrderByOccurredAtAsc(
                        companyId, ProcurementDocumentType.PURCHASE_REQUEST, pr.getId());
        return helper.toRequestDetailView(pr, items, history);
    }
}

