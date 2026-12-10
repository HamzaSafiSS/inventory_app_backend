package com.company.inventory.order.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.order.application.OrderTaxPolicyService;
import com.company.inventory.order.domain.CompanyOrderTaxPolicyEntity;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
class JpaOrderTaxPolicyService implements OrderTaxPolicyService {

    private final CompanyOrderTaxPolicyRepository taxPolicyRepository;
    private final OrderSupportHelper helper;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaOrderTaxPolicyService(
            CompanyOrderTaxPolicyRepository taxPolicyRepository,
            OrderSupportHelper helper,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.taxPolicyRepository = taxPolicyRepository;
        this.helper = helper;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional
    public OrderTaxPolicyView getTaxPolicy(AuthenticatedPrincipal principal) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return helper.toTaxPolicyView(helper.resolveOrCreateTaxPolicy(companyId));
    }

    @Override
    @Transactional
    public OrderTaxPolicyView updateTaxPolicy(
            AuthenticatedPrincipal principal,
            UpdateOrderTaxPolicyCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        CompanyOrderTaxPolicyEntity policy = helper.resolveOrCreateTaxPolicy(companyId);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("taxLabel", policy.getTaxLabel());
        before.put("defaultTaxRatePercent", policy.getDefaultTaxRatePercent());
        before.put("shippingTaxable", policy.isShippingTaxable());

        policy.update(
                command.taxLabel(),
                command.defaultTaxRatePercent(),
                Boolean.TRUE.equals(command.shippingTaxable())
        );
        CompanyOrderTaxPolicyEntity saved = taxPolicyRepository.save(policy);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("taxLabel", saved.getTaxLabel());
        after.put("defaultTaxRatePercent", saved.getDefaultTaxRatePercent());
        after.put("shippingTaxable", saved.isShippingTaxable());

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "ORDER_TAX_POLICY_UPDATED",
                "CompanyOrderTaxPolicy",
                saved.getId(),
                before,
                after,
                ipAddress
        ));
        return helper.toTaxPolicyView(saved);
    }
}

