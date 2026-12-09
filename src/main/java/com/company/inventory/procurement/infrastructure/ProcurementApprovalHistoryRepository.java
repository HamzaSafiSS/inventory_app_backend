package com.company.inventory.procurement.infrastructure;

import com.company.inventory.procurement.domain.ProcurementApprovalHistoryEntity;
import com.company.inventory.procurement.domain.ProcurementDocumentType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

interface ProcurementApprovalHistoryRepository extends JpaRepository<ProcurementApprovalHistoryEntity, UUID> {

    List<ProcurementApprovalHistoryEntity> findAllByCompanyIdAndDocumentTypeAndDocumentIdOrderByOccurredAtAsc(
            UUID companyId,
            ProcurementDocumentType documentType,
            UUID documentId
    );
}

