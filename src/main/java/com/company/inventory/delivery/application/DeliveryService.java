package com.company.inventory.delivery.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface DeliveryService {

    PagedResponse<DeliveryView> listDeliveries(
            AuthenticatedPrincipal principal,
            UUID salesOrderId,
            UUID fulfillmentId,
            UUID warehouseId,
            UUID assignedPersonnelMembershipId,
            String status,
            String search,
            Pageable pageable
    );

    DeliveryDetailView getDelivery(AuthenticatedPrincipal principal, UUID deliveryId);

    DeliveryDetailView createDelivery(
            AuthenticatedPrincipal principal,
            CreateDeliveryCommand command,
            String ipAddress
    );

    DeliveryDetailView assignDelivery(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            AssignDeliveryCommand command,
            String ipAddress
    );

    DeliveryDetailView startDelivery(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            StartDeliveryCommand command,
            String ipAddress
    );

    DeliveryDetailView recordAttempt(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            RecordAttemptCommand command,
            String ipAddress
    );

    DeliveryDetailView completeDelivery(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            CompleteDeliveryCommand command,
            String ipAddress
    );

    DeliveryDetailView failDelivery(
            AuthenticatedPrincipal principal,
            UUID deliveryId,
            FailDeliveryCommand command,
            String ipAddress
    );

    CustomerOrderTrackingView getCustomerOrderTracking(AuthenticatedPrincipal principal, UUID orderId);

    record CreateDeliveryCommand(
            UUID fulfillmentId,
            UUID salesOrderId,
            String deliveryNumber,
            String trackingNumber,
            String deliveryAddressSnapshot,
            Instant scheduledAt,
            UUID deliveryPersonnelMembershipId,
            String notes
    ) {
    }

    record AssignDeliveryCommand(
            UUID deliveryPersonnelMembershipId,
            Instant scheduledAt,
            String notes
    ) {
    }

    record StartDeliveryCommand(
            String targetStatus,
            String notes
    ) {
    }

    record RecordAttemptCommand(
            String attemptStatus,
            String failureReason,
            String notes,
            Instant nextAttemptAt,
            Boolean markAsFailed
    ) {
    }

    record CompleteDeliveryCommand(
            String receivedByName,
            String signatureReference,
            String photoReference,
            String confirmationNotes
    ) {
    }

    record FailDeliveryCommand(
            String failureReason,
            Boolean returnedToSender,
            String notes
    ) {
    }

    record DeliveryView(
            UUID id,
            UUID companyId,
            String deliveryNumber,
            String trackingNumber,
            UUID salesOrderId,
            String orderNumber,
            UUID fulfillmentId,
            String fulfillmentNumber,
            UUID warehouseId,
            UUID customerId,
            String customerNameSnapshot,
            String customerPhoneSnapshot,
            String deliveryAddressSnapshot,
            String deliveryStatus,
            UUID assignedPersonnelMembershipId,
            Instant scheduledAt,
            Instant startedAt,
            Instant deliveredAt,
            Instant failedAt,
            String failureReason,
            String notes,
            UUID createdByUserId,
            Instant createdAt,
            Instant updatedAt
    ) {
    }

    record DeliveryAssignmentView(
            UUID id,
            UUID deliveryId,
            UUID deliveryPersonnelMembershipId,
            String assignmentStatus,
            UUID assignedByUserId,
            Instant assignedAt,
            Instant endedAt,
            String notes
    ) {
    }

    record DeliveryAttemptView(
            UUID id,
            UUID deliveryId,
            int attemptNumber,
            String attemptStatus,
            Instant attemptedAt,
            UUID personnelMembershipId,
            String failureReason,
            String notes,
            Instant nextAttemptAt,
            UUID recordedByUserId
    ) {
    }

    record ProofOfDeliveryView(
            UUID id,
            UUID deliveryId,
            String receivedByName,
            String signatureReference,
            String photoReference,
            String confirmationNotes,
            UUID confirmedByUserId,
            Instant confirmedAt
    ) {
    }

    record DeliveryStatusHistoryView(
            UUID id,
            String fromStatus,
            String toStatus,
            String reason,
            String notes,
            UUID actorUserId,
            String actorType,
            UUID personnelMembershipId,
            Instant occurredAt
    ) {
    }

    record DeliveryDetailView(
            DeliveryView delivery,
            List<DeliveryAssignmentView> assignments,
            List<DeliveryAttemptView> attempts,
            ProofOfDeliveryView proofOfDelivery,
            List<DeliveryStatusHistoryView> statusHistory
    ) {
    }

    record CustomerAttemptTrackingView(
            int attemptNumber,
            String outcome,
            Instant attemptedAt,
            Instant nextAttemptAt
    ) {
    }

    record CustomerProofSummaryView(
            String receivedByName,
            Instant confirmedAt
    ) {
    }

    record CustomerShipmentTrackingView(
            UUID deliveryId,
            String deliveryNumber,
            String trackingNumber,
            String deliveryStatus,
            String deliveryAddressSnapshot,
            Instant scheduledAt,
            Instant startedAt,
            Instant deliveredAt,
            CustomerProofSummaryView proofOfDelivery,
            List<CustomerAttemptTrackingView> attempts
    ) {
    }

    record CustomerOrderTrackingView(
            UUID orderId,
            String orderNumber,
            String orderStatus,
            String deliveryAddressSnapshot,
            Instant createdAt,
            Instant confirmedAt,
            List<CustomerShipmentTrackingView> shipments
    ) {
    }
}

