package com.company.inventory.delivery.infrastructure;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.delivery.application.DeliveryService.CustomerAttemptTrackingView;
import com.company.inventory.delivery.application.DeliveryService.CustomerProofSummaryView;
import com.company.inventory.delivery.application.DeliveryService.CustomerShipmentTrackingView;
import com.company.inventory.delivery.application.DeliveryService.DeliveryAssignmentView;
import com.company.inventory.delivery.application.DeliveryService.DeliveryAttemptView;
import com.company.inventory.delivery.application.DeliveryService.DeliveryDetailView;
import com.company.inventory.delivery.application.DeliveryService.DeliveryStatusHistoryView;
import com.company.inventory.delivery.application.DeliveryService.DeliveryView;
import com.company.inventory.delivery.application.DeliveryService.ProofOfDeliveryView;
import com.company.inventory.delivery.domain.AttemptStatus;
import com.company.inventory.delivery.domain.DeliveryAssignmentEntity;
import com.company.inventory.delivery.domain.DeliveryAttemptEntity;
import com.company.inventory.delivery.domain.DeliveryEntity;
import com.company.inventory.delivery.domain.DeliveryStatus;
import com.company.inventory.delivery.domain.DeliveryStatusHistoryEntity;
import com.company.inventory.delivery.domain.ProofOfDeliveryEntity;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Component
class DeliverySupportHelper {

    private final DeliveryStatusHistoryRepository historyRepository;

    DeliverySupportHelper(DeliveryStatusHistoryRepository historyRepository) {
        this.historyRepository = historyRepository;
    }

    UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    void requireCustomerPortalPrincipal(AuthenticatedPrincipal principal) {
        if (principal == null || !"CUSTOMER_PORTAL".equals(principal.actorType())) {
            throw new ForbiddenException("FORBIDDEN", "Customer portal access is required");
        }
    }

    boolean isAssignedDeliveryPersonnelOnly(AuthenticatedPrincipal principal) {
        return !principal.permissions().contains("DELIVERY_MANAGE")
                && principal.permissions().contains("DELIVERY_ASSIGNED_UPDATE");
    }

    void enforceReadAccess(AuthenticatedPrincipal principal, DeliveryEntity delivery) {
        if (principal.permissions().contains("DELIVERY_MANAGE")) {
            enforceWarehouseAccess(principal, delivery.getWarehouseId());
            return;
        }
        if (isAssignedDeliveryPersonnelOnly(principal)) {
            if (principal.membershipId() == null
                    || !principal.membershipId().equals(delivery.getAssignedPersonnelMembershipId())) {
                throw new ForbiddenException(
                        "DELIVERY_ACCESS_DENIED",
                        "Delivery personnel can only access deliveries assigned to them"
                );
            }
            return;
        }
        enforceWarehouseAccess(principal, delivery.getWarehouseId());
    }

    void enforceMutationAccess(AuthenticatedPrincipal principal, DeliveryEntity delivery) {
        if (principal.permissions().contains("DELIVERY_MANAGE")) {
            enforceWarehouseAccess(principal, delivery.getWarehouseId());
            return;
        }
        if (principal.permissions().contains("DELIVERY_ASSIGNED_UPDATE")) {
            if (principal.membershipId() == null
                    || !principal.membershipId().equals(delivery.getAssignedPersonnelMembershipId())) {
                throw new ForbiddenException(
                        "DELIVERY_ACCESS_DENIED",
                        "Delivery personnel can only update deliveries assigned to them"
                );
            }
            return;
        }
        throw new ForbiddenException("FORBIDDEN", "Insufficient delivery permissions");
    }

    void enforceWarehouseAccess(AuthenticatedPrincipal principal, UUID warehouseId) {
        if (warehouseId != null
                && !principal.companyWideLocationAccess()
                && !principal.allowedWarehouseIds().contains(warehouseId)) {
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this warehouse");
        }
    }

    DeliveryStatus parseDeliveryStatus(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return DeliveryStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_DELIVERY_STATUS", "Unknown delivery status: " + trimmed);
        }
    }

    AttemptStatus parseAttemptStatus(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return AttemptStatus.FAILED;
        }
        try {
            AttemptStatus parsed = AttemptStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
            if (parsed == AttemptStatus.SUCCEEDED) {
                throw new BusinessRuleException(
                        "USE_COMPLETE_FOR_SUCCEEDED_DELIVERY",
                        "Use the /complete endpoint with Proof of Delivery to mark delivery as SUCCEEDED"
                );
            }
            return parsed;
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_ATTEMPT_STATUS", "Unknown delivery attempt status: " + trimmed);
        }
    }

    void recordStatusHistory(
            UUID companyId,
            UUID deliveryId,
            DeliveryStatus fromStatus,
            DeliveryStatus toStatus,
            String reason,
            String notes,
            UUID actorUserId,
            String actorType,
            UUID personnelMembershipId,
            Instant occurredAt
    ) {
        historyRepository.save(new DeliveryStatusHistoryEntity(
                companyId,
                deliveryId,
                fromStatus,
                toStatus,
                trimToNull(reason),
                trimToNull(notes),
                actorUserId,
                actorType != null ? actorType : "INTERNAL_USER",
                personnelMembershipId,
                occurredAt
        ));
    }

    DeliveryView toView(DeliveryEntity entity, String orderNumber, String fulfillmentNumber) {
        return new DeliveryView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getDeliveryNumber(),
                entity.getTrackingNumber(),
                entity.getSalesOrderId(),
                orderNumber,
                entity.getFulfillmentId(),
                fulfillmentNumber,
                entity.getWarehouseId(),
                entity.getCustomerId(),
                entity.getCustomerNameSnapshot(),
                entity.getCustomerPhoneSnapshot(),
                entity.getDeliveryAddressSnapshot(),
                entity.getDeliveryStatus().name(),
                entity.getAssignedPersonnelMembershipId(),
                entity.getScheduledAt(),
                entity.getStartedAt(),
                entity.getDeliveredAt(),
                entity.getFailedAt(),
                entity.getFailureReason(),
                entity.getNotes(),
                entity.getCreatedByUserId(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    DeliveryDetailView toDetailView(
            DeliveryEntity entity,
            String orderNumber,
            String fulfillmentNumber,
            List<DeliveryAssignmentEntity> assignments,
            List<DeliveryAttemptEntity> attempts,
            ProofOfDeliveryEntity pod,
            List<DeliveryStatusHistoryEntity> history
    ) {
        List<DeliveryAssignmentView> assignmentViews = assignments.stream()
                .map(a -> new DeliveryAssignmentView(
                        a.getId(),
                        a.getDeliveryId(),
                        a.getDeliveryPersonnelMembershipId(),
                        a.getAssignmentStatus().name(),
                        a.getAssignedByUserId(),
                        a.getAssignedAt(),
                        a.getEndedAt(),
                        a.getNotes()
                ))
                .toList();

        List<DeliveryAttemptView> attemptViews = attempts.stream()
                .map(a -> new DeliveryAttemptView(
                        a.getId(),
                        a.getDeliveryId(),
                        a.getAttemptNumber(),
                        a.getAttemptStatus().name(),
                        a.getAttemptedAt(),
                        a.getPersonnelMembershipId(),
                        a.getFailureReason(),
                        a.getNotes(),
                        a.getNextAttemptAt(),
                        a.getRecordedByUserId()
                ))
                .toList();

        ProofOfDeliveryView podView = pod != null
                ? new ProofOfDeliveryView(
                        pod.getId(),
                        pod.getDeliveryId(),
                        pod.getReceivedByName(),
                        pod.getSignatureReference(),
                        pod.getPhotoReference(),
                        pod.getConfirmationNotes(),
                        pod.getConfirmedByUserId(),
                        pod.getConfirmedAt()
                )
                : null;

        List<DeliveryStatusHistoryView> historyViews = history.stream()
                .map(h -> new DeliveryStatusHistoryView(
                        h.getId(),
                        h.getFromStatus() != null ? h.getFromStatus().name() : null,
                        h.getToStatus().name(),
                        h.getReason(),
                        h.getNotes(),
                        h.getActorUserId(),
                        h.getActorType(),
                        h.getPersonnelMembershipId(),
                        h.getOccurredAt()
                ))
                .toList();

        return new DeliveryDetailView(
                toView(entity, orderNumber, fulfillmentNumber),
                assignmentViews,
                attemptViews,
                podView,
                historyViews
        );
    }

    CustomerShipmentTrackingView toCustomerTrackingView(
            DeliveryEntity entity,
            List<DeliveryAttemptEntity> attempts,
            ProofOfDeliveryEntity pod
    ) {
        List<CustomerAttemptTrackingView> safeAttempts = attempts.stream()
                .map(a -> new CustomerAttemptTrackingView(
                        a.getAttemptNumber(),
                        a.getAttemptStatus().name(),
                        a.getAttemptedAt(),
                        a.getNextAttemptAt()
                ))
                .toList();
        CustomerProofSummaryView safePod = pod != null
                ? new CustomerProofSummaryView(pod.getReceivedByName(), pod.getConfirmedAt())
                : null;
        return new CustomerShipmentTrackingView(
                entity.getId(),
                entity.getDeliveryNumber(),
                entity.getTrackingNumber(),
                entity.getDeliveryStatus().name(),
                entity.getDeliveryAddressSnapshot(),
                entity.getScheduledAt(),
                entity.getStartedAt(),
                entity.getDeliveredAt(),
                safePod,
                safeAttempts
        );
    }

    String generateNumber(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}

