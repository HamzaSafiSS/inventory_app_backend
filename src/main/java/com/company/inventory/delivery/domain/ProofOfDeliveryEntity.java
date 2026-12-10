package com.company.inventory.delivery.domain;

import com.company.inventory.common.domain.TenantScopedEntity;
import com.company.inventory.common.exception.BusinessRuleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "proof_of_deliveries")
public class ProofOfDeliveryEntity extends TenantScopedEntity {

    @Column(name = "delivery_id", nullable = false)
    private UUID deliveryId;

    @Column(name = "received_by_name", nullable = false, length = 200)
    private String receivedByName;

    @Column(name = "signature_reference", length = 255)
    private String signatureReference;

    @Column(name = "photo_reference", length = 255)
    private String photoReference;

    @Column(name = "confirmation_notes", columnDefinition = "TEXT")
    private String confirmationNotes;

    @Column(name = "confirmed_by_user_id")
    private UUID confirmedByUserId;

    @Column(name = "confirmed_at", nullable = false)
    private Instant confirmedAt;

    protected ProofOfDeliveryEntity() {
    }

    public ProofOfDeliveryEntity(
            UUID companyId,
            UUID deliveryId,
            String receivedByName,
            String signatureReference,
            String photoReference,
            String confirmationNotes,
            UUID confirmedByUserId,
            Instant confirmedAt
    ) {
        assignCompanyId(companyId);
        this.deliveryId = Objects.requireNonNull(deliveryId, "deliveryId is required");
        if (receivedByName == null || receivedByName.isBlank()) {
            throw new BusinessRuleException(
                    "POD_RECIPIENT_REQUIRED",
                    "Proof of delivery requires receivedByName"
            );
        }
        boolean hasSignature = signatureReference != null && !signatureReference.isBlank();
        boolean hasPhoto = photoReference != null && !photoReference.isBlank();
        if (!hasSignature && !hasPhoto) {
            throw new BusinessRuleException(
                    "POD_EVIDENCE_REQUIRED",
                    "Proof of delivery requires at least a signatureReference or photoReference"
            );
        }
        this.receivedByName = receivedByName.trim();
        this.signatureReference = hasSignature ? signatureReference.trim() : null;
        this.photoReference = hasPhoto ? photoReference.trim() : null;
        this.confirmationNotes = confirmationNotes;
        this.confirmedByUserId = confirmedByUserId;
        this.confirmedAt = confirmedAt != null ? confirmedAt : Instant.now();
    }

    public UUID getDeliveryId() {
        return deliveryId;
    }

    public String getReceivedByName() {
        return receivedByName;
    }

    public String getSignatureReference() {
        return signatureReference;
    }

    public String getPhotoReference() {
        return photoReference;
    }

    public String getConfirmationNotes() {
        return confirmationNotes;
    }

    public UUID getConfirmedByUserId() {
        return confirmedByUserId;
    }

    public Instant getConfirmedAt() {
        return confirmedAt;
    }
}

