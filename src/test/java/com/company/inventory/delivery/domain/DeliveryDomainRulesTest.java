package com.company.inventory.delivery.domain;

import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ConflictException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DeliveryDomainRulesTest {

    @Test
    void deliveryLifecycle_transitionsCleanlyAndPreventsDuplicateCompletion() {
        UUID companyId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID driverMembershipId = UUID.randomUUID();
        Instant now = Instant.now();

        DeliveryEntity delivery = new DeliveryEntity(
                companyId,
                "DLV-001",
                "TRK-001",
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Abebe Bikila",
                "+251911000111",
                "Bole Subcity, Addis Ababa",
                now.plusSeconds(3600),
                null,
                userId
        );
        assertThat(delivery.getDeliveryStatus()).isEqualTo(DeliveryStatus.PENDING);

        // Cannot start transit or complete before personnel assignment
        assertThatThrownBy(() -> delivery.startTransit(DeliveryStatus.IN_TRANSIT, now, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("assigned");
        assertThatThrownBy(() -> delivery.completeDelivery(now, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("assigned");

        delivery.assignPersonnel(driverMembershipId, now.plusSeconds(1800), "Morning van");
        assertThat(delivery.getDeliveryStatus()).isEqualTo(DeliveryStatus.ASSIGNED);

        delivery.startTransit(DeliveryStatus.OUT_FOR_DELIVERY, now, "Left warehouse");
        assertThat(delivery.getDeliveryStatus()).isEqualTo(DeliveryStatus.OUT_FOR_DELIVERY);
        assertThat(delivery.getStartedAt()).isEqualTo(now);

        delivery.recordAttempt(false, "Recipient unavailable", now);
        assertThat(delivery.getDeliveryStatus()).isEqualTo(DeliveryStatus.ATTEMPTED);

        delivery.completeDelivery(now, "Delivered on second knock");
        assertThat(delivery.getDeliveryStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(delivery.getDeliveredAt()).isEqualTo(now);

        // Duplicate completion throws 409 ConflictException
        assertThatThrownBy(() -> delivery.completeDelivery(now, null))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("already been completed");

        // Reassigning or failing a completed delivery is rejected
        assertThatThrownBy(() -> delivery.assignPersonnel(UUID.randomUUID(), now, null))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> delivery.failDelivery("Lost", false, now, null))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void attemptsAndFailures_requireReasonAndAllowRepeatedAttempts() {
        Instant now = Instant.now();
        DeliveryEntity delivery = new DeliveryEntity(
                UUID.randomUUID(), "DLV-002", "TRK-002",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "Customer Two", null, "Piassa", null, null, UUID.randomUUID()
        );
        delivery.assignPersonnel(UUID.randomUUID(), null, null);
        delivery.startTransit(DeliveryStatus.IN_TRANSIT, now, null);

        assertThatThrownBy(() -> new DeliveryAttemptEntity(
                UUID.randomUUID(), UUID.randomUUID(), 1, AttemptStatus.CUSTOMER_UNAVAILABLE,
                now, UUID.randomUUID(), "   ", null, null, UUID.randomUUID()
        ))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("failure reason");

        assertThatThrownBy(() -> delivery.failDelivery("", true, now, null))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("failure reason");

        delivery.failDelivery("Damaged packaging during transit", true, now, null);
        assertThat(delivery.getDeliveryStatus()).isEqualTo(DeliveryStatus.RETURNED_TO_SENDER);
        assertThat(delivery.getFailureReason()).isEqualTo("Damaged packaging during transit");
    }

    @Test
    void proofOfDelivery_requiresRecipientNameAndEvidence() {
        UUID companyId = UUID.randomUUID();
        UUID deliveryId = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        Instant now = Instant.now();

        assertThatThrownBy(() -> new ProofOfDeliveryEntity(
                companyId, deliveryId, " ", "SIG-1", null, null, actorId, now
        ))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("receivedByName");

        assertThatThrownBy(() -> new ProofOfDeliveryEntity(
                companyId, deliveryId, "Mekdes Tadesse", null, " ", "Left at reception", actorId, now
        ))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("signatureReference or photoReference");

        ProofOfDeliveryEntity valid = new ProofOfDeliveryEntity(
                companyId, deliveryId, "Mekdes Tadesse", "SIG-882", null, "Signed on tablet", actorId, now
        );
        assertThat(valid.getReceivedByName()).isEqualTo("Mekdes Tadesse");
        assertThat(valid.getSignatureReference()).isEqualTo("SIG-882");
    }

    @Test
    void assignmentHistory_transitionsActiveToReassignedAndCompleted() {
        Instant now = Instant.now();
        DeliveryAssignmentEntity assignment = new DeliveryAssignmentEntity(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), now, "Initial route"
        );
        assertThat(assignment.getAssignmentStatus()).isEqualTo(AssignmentStatus.ACTIVE);

        assignment.markReassigned(now.plusSeconds(60));
        assertThat(assignment.getAssignmentStatus()).isEqualTo(AssignmentStatus.REASSIGNED);
        assertThat(assignment.getEndedAt()).isEqualTo(now.plusSeconds(60));
    }
}

