package com.company.inventory.procurement.infrastructure;

import com.company.inventory.audit.application.AuditEventPublisher;
import com.company.inventory.audit.application.AuditEventRequest;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.procurement.application.ProcurementPolicyService;
import com.company.inventory.procurement.domain.CompanyProcurementPolicyEntity;
import com.company.inventory.tenant.application.CompanyManagementPort;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
class JpaProcurementPolicyService implements ProcurementPolicyService {

    private final CompanyProcurementPolicyRepository policyRepository;
    private final ProcurementSupportHelper helper;
    private final CompanyManagementPort companyManagementPort;
    private final TenantContextPort tenantContextPort;
    private final AuditEventPublisher auditEventPublisher;

    JpaProcurementPolicyService(
            CompanyProcurementPolicyRepository policyRepository,
            ProcurementSupportHelper helper,
            CompanyManagementPort companyManagementPort,
            TenantContextPort tenantContextPort,
            AuditEventPublisher auditEventPublisher
    ) {
        this.policyRepository = policyRepository;
        this.helper = helper;
        this.companyManagementPort = companyManagementPort;
        this.tenantContextPort = tenantContextPort;
        this.auditEventPublisher = auditEventPublisher;
    }

    @Override
    @Transactional
    public ProcurementPolicyView getPolicy(AuthenticatedPrincipal principal) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);
        return helper.toPolicyView(helper.resolveOrCreatePolicy(companyId));
    }

    @Override
    @Transactional
    public ProcurementPolicyView updatePolicy(
            AuthenticatedPrincipal principal,
            UpdateProcurementPolicyCommand command,
            String ipAddress
    ) {
        UUID companyId = helper.requireCompanyId(principal);
        companyManagementPort.requireActiveCompany(companyId);
        tenantContextPort.applyTransactionTenantContext(companyId);

        CompanyProcurementPolicyEntity policy = helper.resolveOrCreatePolicy(companyId);
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("approvalRequired", policy.isApprovalRequired());
        before.put("autoApproveBelowAmount", policy.getAutoApproveBelowAmount());
        before.put("allowCreatorSelfApproval", policy.isAllowCreatorSelfApproval());

        BigDecimal threshold = Boolean.TRUE.equals(command.clearAutoApproveBelowAmount())
                ? null
                : (command.autoApproveBelowAmount() != null
                        ? command.autoApproveBelowAmount()
                        : policy.getAutoApproveBelowAmount());

        policy.updatePolicy(
                Boolean.TRUE.equals(command.approvalRequired()),
                threshold,
                Boolean.TRUE.equals(command.allowCreatorSelfApproval())
        );
        CompanyProcurementPolicyEntity saved = policyRepository.save(policy);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("approvalRequired", saved.isApprovalRequired());
        after.put("autoApproveBelowAmount", saved.getAutoApproveBelowAmount());
        after.put("allowCreatorSelfApproval", saved.isAllowCreatorSelfApproval());

        auditEventPublisher.record(AuditEventRequest.success(
                companyId,
                principal.principalId(),
                principal.actorType(),
                "PROCUREMENT_POLICY_UPDATED",
                "CompanyProcurementPolicy",
                saved.getId(),
                before,
                after,
                ipAddress
        ));
        return helper.toPolicyView(saved);
    }
}

