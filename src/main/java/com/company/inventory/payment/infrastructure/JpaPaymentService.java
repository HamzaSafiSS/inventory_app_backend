package com.company.inventory.payment.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.common.exception.ResourceNotFoundException;
import com.company.inventory.customer.application.CustomerLookupPort;
import com.company.inventory.order.application.OrderPaymentPort;
import com.company.inventory.order.application.OrderPaymentPort.OrderPaymentSummary;
import com.company.inventory.payment.application.PaymentService;
import com.company.inventory.payment.domain.PaymentAllocationEntity;
import com.company.inventory.payment.domain.PaymentEntity;
import com.company.inventory.payment.domain.PaymentMethod;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.CompanyView;
import com.company.inventory.tenant.application.TenantContextPort;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Service
class JpaPaymentService implements PaymentService {

    private final PaymentRepository paymentRepository;
    private final PaymentAllocationRepository allocationRepository;
    private final OrderPaymentPort orderPaymentPort;
    private final CustomerLookupPort customerLookupPort;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final OutboxEventPublisher outboxEventPublisher;
    private final AuditEventPublisher auditEventPublisher;

    JpaPaymentService(
            PaymentRepository paymentRepository,
            PaymentAllocationRepository allocationRepository,
            OrderPaymentPort orderPaymentPort,
            CustomerLookupPort customerLookupPort,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            OutboxEventPublisher outboxEventPublisher,
            AuditEventPublisher auditEventPublisher
    ) {
        this.paymentRepository = paymentRepository;
        this.allocationRepository = allocationRepository;
        this.orderPaymentPort = orderPaymentPort;
        this.customerLookupPort = customerLookupPort;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.outboxEventPublisher = outboxEventPublisher;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional(readOnly = true)
    public PagedResponse<PaymentView> listPayments(
            AuthenticatedPrincipal principal,
            UUID customerId,
            String paymentMethod,
            String search,
            Pageable pageable
    ) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        PaymentMethod parsedMethod = parseMethodNullable(paymentMethod);
        String q = trimToNull(search);

        Specification<PaymentEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("companyId"), companyId));
            if (customerId != null) {
                predicates.add(cb.equal(root.get("customerId"), customerId));
            }
            if (parsedMethod != null) {
                predicates.add(cb.equal(root.get("paymentMethod"), parsedMethod));
            }
            if (q != null) {
                String pattern = "%" + q.toLowerCase(Locale.ROOT) + "%";
                predicates.add(cb.or(
                        cb.like(cb.lower(root.get("paymentNumber")), pattern),
                        cb.like(cb.lower(cb.coalesce(root.get("paymentReference"), "")), pattern)
                ));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
        return PagedResponse.from(paymentRepository.findAll(spec, pageable).map(this::toView));
    }

    @Override
    @Transactional(readOnly = true)
    public PaymentDetailView getPayment(AuthenticatedPrincipal principal, UUID paymentId) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        PaymentEntity payment = paymentRepository.findByIdAndCompanyId(paymentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));
        return toDetailView(payment);
    }

    @Override
    @Transactional
    public PaymentDetailView recordPayment(
            AuthenticatedPrincipal principal,
            RecordPaymentCommand command,
            String ipAddress
    ) {
        UUID companyId = requireCompanyId(principal);
        CompanyView company = companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        if (command.allocations() != null && !command.allocations().isEmpty()
                && !principal.permissions().contains("PAYMENT_ALLOCATE")) {
            throw new ForbiddenException("FORBIDDEN", "PAYMENT_ALLOCATE permission is required to allocate payments");
        }

        String paymentNumber = command.paymentNumber().trim();
        if (paymentRepository.existsByCompanyIdAndPaymentNumberIgnoreCase(companyId, paymentNumber)) {
            throw new ConflictException("DUPLICATE_PAYMENT_NUMBER", "Payment number already exists: " + paymentNumber);
        }

        if (command.customerId() != null) {
            customerLookupPort.requireCustomer(companyId, command.customerId());
        }

        PaymentMethod method = parseMethodRequired(command.paymentMethod());
        String currency = resolveCurrency(command.currency(), company.defaultCurrency());
        Instant now = Instant.now();

        PaymentEntity payment = paymentRepository.saveAndFlush(new PaymentEntity(
                companyId,
                paymentNumber,
                command.customerId(),
                method,
                trimToNull(command.paymentReference()),
                currency,
                command.amount(),
                command.receivedAt() != null ? command.receivedAt() : now,
                principal.principalId(),
                trimToNull(command.notes())
        ));

        if (command.allocations() != null && !command.allocations().isEmpty()) {
            applyAllocations(companyId, payment, command.allocations(), principal, now, ipAddress);
        }

        outboxEventPublisher.publish(new OutboxEventRequest(
                companyId, "Payment", payment.getId(), "PAYMENT_RECORDED",
                Map.of("paymentId", payment.getId(), "paymentNumber", payment.getPaymentNumber(), "amount", payment.getAmount())
        ));
        auditEventPublisher.record(AuditEventRequest.success(
                companyId, principal.principalId(), principal.actorType(),
                "PAYMENT_RECORDED", "Payment", payment.getId(),
                null, Map.of("paymentNumber", payment.getPaymentNumber(), "amount", payment.getAmount(), "method", method.name()),
                ipAddress
        ));
        return toDetailView(payment);
    }

    @Override
    @Transactional
    public PaymentDetailView allocatePayment(
            AuthenticatedPrincipal principal,
            UUID paymentId,
            AllocatePaymentCommand command,
            String ipAddress
    ) {
        UUID companyId = requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        PaymentEntity payment = paymentRepository.findByIdAndCompanyIdForUpdate(paymentId, companyId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment", paymentId));

        applyAllocations(companyId, payment, command.allocations(), principal, Instant.now(), ipAddress);
        return toDetailView(payment);
    }

    @Override
    @Transactional(readOnly = true)
    public List<PaymentAllocationView> listOrderAllocations(AuthenticatedPrincipal principal, UUID orderId) {
        UUID companyId = requireCompanyId(principal);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return allocationRepository.findAllByCompanyIdAndSalesOrderIdOrderByAllocatedAtAsc(companyId, orderId)
                .stream()
                .map(this::toAllocationView)
                .toList();
    }

    private void applyAllocations(
            UUID companyId,
            PaymentEntity payment,
            List<AllocationLineInput> lines,
            AuthenticatedPrincipal principal,
            Instant now,
            String ipAddress
    ) {
        for (AllocationLineInput line : lines) {
            OrderPaymentSummary order = orderPaymentPort.requireOrderForPaymentAllocation(companyId, line.salesOrderId());
            if (!payment.getCurrency().equalsIgnoreCase(order.currency())) {
                throw new BusinessRuleException(
                        "CURRENCY_MISMATCH",
                        "Payment currency (" + payment.getCurrency() + ") must match order currency (" + order.currency() + ")"
                );
            }
            if (payment.getCustomerId() != null && !payment.getCustomerId().equals(order.customerId())) {
                throw new BusinessRuleException(
                        "CUSTOMER_MISMATCH",
                        "Payment is restricted to customer " + payment.getCustomerId()
                                + " and cannot be allocated to order " + order.orderNumber()
                );
            }
            payment.allocate(line.allocatedAmount());
            paymentRepository.save(payment);

            OrderPaymentSummary updatedOrder = orderPaymentPort.applyPaymentAllocation(
                    companyId, order.orderId(), line.allocatedAmount());

            allocationRepository.save(new PaymentAllocationEntity(
                    companyId,
                    payment.getId(),
                    order.orderId(),
                    line.allocatedAmount(),
                    payment.getCurrency(),
                    principal.principalId(),
                    now,
                    trimToNull(line.notes())
            ));

            outboxEventPublisher.publish(new OutboxEventRequest(
                    companyId, "Payment", payment.getId(), "PAYMENT_ALLOCATED",
                    Map.of(
                            "paymentId", payment.getId(),
                            "salesOrderId", order.orderId(),
                            "allocatedAmount", line.allocatedAmount(),
                            "orderOutstandingBalance", updatedOrder.outstandingBalance()
                    )
            ));
            auditEventPublisher.record(AuditEventRequest.success(
                    companyId, principal.principalId(), principal.actorType(),
                    "PAYMENT_ALLOCATED", "SalesOrder", order.orderId(),
                    null,
                    Map.of("paymentId", payment.getId(), "allocatedAmount", line.allocatedAmount()),
                    ipAddress
            ));
        }
    }

    private UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    private PaymentMethod parseMethodRequired(String raw) {
        try {
            return PaymentMethod.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (Exception ex) {
            throw new BadRequestException(
                    "INVALID_PAYMENT_METHOD",
                    "Payment method must be CASH, BANK_TRANSFER, or MOBILE_MONEY"
            );
        }
    }

    private PaymentMethod parseMethodNullable(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        return parseMethodRequired(trimmed);
    }

    private String resolveCurrency(String rawCurrency, String companyCurrency) {
        String trimmed = trimToNull(rawCurrency);
        if (trimmed == null) {
            return companyCurrency;
        }
        if (!companyCurrency.equalsIgnoreCase(trimmed)) {
            throw new BusinessRuleException(
                    "UNSUPPORTED_CURRENCY",
                    "Currency must match company default currency: " + companyCurrency
            );
        }
        return companyCurrency;
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private PaymentView toView(PaymentEntity entity) {
        return new PaymentView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getPaymentNumber(),
                entity.getCustomerId(),
                entity.getPaymentMethod().name(),
                entity.getPaymentReference(),
                entity.getCurrency(),
                entity.getAmount(),
                entity.getAllocatedAmount(),
                entity.getUnallocatedAmount(),
                entity.getReceivedAt(),
                entity.getRecordedByUserId(),
                entity.getCreatedAt()
        );
    }

    private PaymentAllocationView toAllocationView(PaymentAllocationEntity entity) {
        return new PaymentAllocationView(
                entity.getId(),
                entity.getPaymentId(),
                entity.getSalesOrderId(),
                entity.getAllocatedAmount(),
                entity.getCurrency(),
                entity.getAllocatedByUserId(),
                entity.getAllocatedAt(),
                entity.getNotes()
        );
    }

    private PaymentDetailView toDetailView(PaymentEntity entity) {
        List<PaymentAllocationView> allocations = allocationRepository
                .findAllByCompanyIdAndPaymentIdOrderByAllocatedAtAsc(entity.getCompanyId(), entity.getId())
                .stream()
                .map(this::toAllocationView)
                .toList();
        return new PaymentDetailView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getPaymentNumber(),
                entity.getCustomerId(),
                entity.getPaymentMethod().name(),
                entity.getPaymentReference(),
                entity.getCurrency(),
                entity.getAmount(),
                entity.getAllocatedAmount(),
                entity.getUnallocatedAmount(),
                entity.getReceivedAt(),
                entity.getRecordedByUserId(),
                entity.getNotes(),
                allocations,
                entity.getCreatedAt()
        );
    }
}

