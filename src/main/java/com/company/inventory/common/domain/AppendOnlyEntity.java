package com.company.inventory.common.domain;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreRemove;
import jakarta.persistence.PreUpdate;
import org.springframework.data.annotation.CreatedBy;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.UUID;

/**
 * Base class for append-only ledger records (e.g., stock movements, cost transactions, audit events).
 * Enforces immutability at the JPA lifecycle level by rejecting updates and deletions.
 */
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class AppendOnlyEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @CreatedBy
    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @PrePersist
    protected void onCreateTimestamp() {
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    @PreUpdate
    private void rejectMutationOnUpdate() {
        throw new IllegalStateException(
                "Append-only entity " + getClass().getSimpleName() + " cannot be updated"
        );
    }

    @PreRemove
    private void rejectMutationOnDelete() {
        throw new IllegalStateException(
                "Append-only entity " + getClass().getSimpleName() + " cannot be deleted"
        );
    }

    public UUID getId() {
        return id;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public UUID getCreatedBy() {
        return createdBy;
    }
}

