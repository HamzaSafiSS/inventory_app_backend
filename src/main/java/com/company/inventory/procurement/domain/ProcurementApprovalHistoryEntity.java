package com.company.inventory.procurement.domain;

import com.company.inventory.common.domain.AppendOnlyEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "procurement_approval_history")
public class ProcurementApprovalHistoryEntity extends AppendOnlyEntity {

    @Column(name = "company_id", nullable = false, updatable = false)
    private UUID companyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, updatable = false, length = 30)
    private ProcurementDocumentType documentType;

    @Column(name = "document_id", nullable = false, updatable = false)
    private UUID documentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "action", nullable = false, updatable = false, length = 30)
    private ProcurementApprovalAction action;

    @Column(name = "decision_notes", updatable = false, columnDefinition = "TEXT")
    private String decisionNotes;

    @Column(name = "actor_user_id", updatable = false)
    private UUID actorUserId;

    @Column(name = "actor_type", nullable = false, updatable = false, length = 30)
    private String actorType;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected ProcurementApprovalHistoryEntity() {
    }

    public ProcurementApprovalHistoryEntity(
            UUID companyId,
            ProcurementDocumentType documentType,
            UUID documentId,
            ProcurementApprovalAction action,
            String decisionNotes,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
        this.companyId = Objects.requireNonNull(companyId, "companyId is required");
        this.documentType = Objects.requireNonNull(documentType, "documentType is required");
        this.documentId = Objects.requireNonNull(documentId, "documentId is required");
        this.action = Objects.requireNonNull(action, "action is required");
        this.decisionNotes = decisionNotes;
        this.actorUserId = actorUserId;
        this.actorType = actorType != null ? actorType : "INTERNAL_USER";
        this.occurredAt = occurredAt != null ? occurredAt : Instant.now();
    }

    public UUID getCompanyId() {
        return companyId;
    }

    public ProcurementDocumentType getDocumentType() {
        return documentType;
    }

    public UUID getDocumentId() {
        return documentId;
    }

    public ProcurementApprovalAction getAction() {
        return action;
    }

    public String getDecisionNotes() {
        return decisionNotes;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public String getActorType() {
        return actorType;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}

