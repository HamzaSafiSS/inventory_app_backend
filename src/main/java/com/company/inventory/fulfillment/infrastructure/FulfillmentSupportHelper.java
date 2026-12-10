package com.company.inventory.fulfillment.infrastructure;

import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.fulfillment.application.FulfillmentService.DispatchRecordView;
import com.company.inventory.fulfillment.application.FulfillmentService.FulfillmentDetailView;
import com.company.inventory.fulfillment.application.FulfillmentService.FulfillmentStatusHistoryView;
import com.company.inventory.fulfillment.application.FulfillmentService.FulfillmentView;
import com.company.inventory.fulfillment.application.FulfillmentService.PackingRecordView;
import com.company.inventory.fulfillment.application.FulfillmentService.PickingTaskItemView;
import com.company.inventory.fulfillment.application.FulfillmentService.PickingTaskView;
import com.company.inventory.fulfillment.domain.DispatchRecordEntity;
import com.company.inventory.fulfillment.domain.FulfillmentEntity;
import com.company.inventory.fulfillment.domain.FulfillmentStatus;
import com.company.inventory.fulfillment.domain.FulfillmentStatusHistoryEntity;
import com.company.inventory.fulfillment.domain.PackingRecordEntity;
import com.company.inventory.fulfillment.domain.PickingTaskEntity;
import com.company.inventory.fulfillment.domain.PickingTaskItemEntity;
import com.company.inventory.organization.application.WarehouseLookupPort.WarehouseSummary;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Component
class FulfillmentSupportHelper {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private final FulfillmentStatusHistoryRepository historyRepository;
    private final ObjectMapper objectMapper;

    FulfillmentSupportHelper(
            FulfillmentStatusHistoryRepository historyRepository,
            ObjectMapper objectMapper
    ) {
        this.historyRepository = historyRepository;
        this.objectMapper = objectMapper;
    }

    UUID requireCompanyId(AuthenticatedPrincipal principal) {
        if (principal == null || principal.activeCompanyId() == null) {
            throw new ForbiddenException("COMPANY_CONTEXT_REQUIRED", "An active company context is required");
        }
        return principal.activeCompanyId();
    }

    void enforceWarehouseAccess(AuthenticatedPrincipal principal, UUID warehouseId) {
        if (warehouseId != null
                && !principal.companyWideLocationAccess()
                && !principal.allowedWarehouseIds().contains(warehouseId)) {
            throw new ForbiddenException("LOCATION_ACCESS_DENIED", "You do not have access to this warehouse");
        }
    }

    FulfillmentStatus parseStatusFilter(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return FulfillmentStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BadRequestException("INVALID_FULFILLMENT_STATUS", "Unknown fulfillment status: " + trimmed);
        }
    }

    void recordStatusHistory(
            UUID companyId,
            UUID fulfillmentId,
            FulfillmentStatus fromStatus,
            FulfillmentStatus toStatus,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
        historyRepository.save(new FulfillmentStatusHistoryEntity(
                companyId,
                fulfillmentId,
                fromStatus,
                toStatus,
                trimToNull(reason),
                actorUserId,
                actorType != null ? actorType : "INTERNAL_USER",
                occurredAt
        ));
    }

    List<String> normalizeSerials(List<String> rawSerials) {
        if (rawSerials == null || rawSerials.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String s : rawSerials) {
            String trimmed = trimToNull(s);
            if (trimmed == null) {
                throw new BusinessRuleException("INVALID_SERIAL_NUMBER", "Serial numbers must not be blank");
            }
            if (!seen.add(trimmed)) {
                throw new BusinessRuleException("DUPLICATE_SERIAL_NUMBER", "Duplicate serial number: " + trimmed);
            }
        }
        return new ArrayList<>(seen);
    }

    String serializeSerials(List<String> serials) {
        if (serials == null || serials.isEmpty()) {
            return null;
        }
        return objectMapper.writeValueAsString(serials);
    }

    List<String> parseSerials(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return objectMapper.readValue(json, STRING_LIST_TYPE);
    }

    FulfillmentView toView(
            FulfillmentEntity entity,
            String orderNumber,
            WarehouseSummary warehouse
    ) {
        return new FulfillmentView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getFulfillmentNumber(),
                entity.getSalesOrderId(),
                orderNumber,
                entity.getWarehouseId(),
                warehouse != null ? warehouse.warehouseCode() : null,
                warehouse != null ? warehouse.warehouseName() : null,
                entity.getReservationId(),
                entity.getStatus().name(),
                entity.getAssignedToUserId(),
                entity.getCreatedByUserId(),
                entity.getReadyForDispatchByUserId(),
                entity.getReadyForDispatchAt(),
                entity.getDispatchedAt(),
                entity.getCompletedAt(),
                entity.getFailureReason(),
                entity.getNotes(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }

    FulfillmentDetailView toDetailView(
            FulfillmentEntity entity,
            String orderNumber,
            WarehouseSummary warehouse,
            PickingTaskEntity pickingTask,
            List<PickingTaskItemEntity> pickingItems,
            List<PackingRecordEntity> packingRecords,
            DispatchRecordEntity dispatchRecord,
            List<FulfillmentStatusHistoryEntity> history
    ) {
        PickingTaskView taskView = null;
        if (pickingTask != null) {
            List<PickingTaskItemView> itemViews = pickingItems.stream()
                    .map(item -> new PickingTaskItemView(
                            item.getId(),
                            item.getPickingTaskId(),
                            item.getOrderItemId(),
                            item.getProductVariantId(),
                            item.getSkuSnapshot(),
                            item.getBinLocation(),
                            item.getRequestedQuantity(),
                            item.getPickedQuantity(),
                            item.getPackedQuantity(),
                            item.getShortageQuantity(),
                            item.getDispatchedQuantity(),
                            item.getPickingStatus().name(),
                            item.getPickedBatchId(),
                            item.getPickedBatchNumber(),
                            parseSerials(item.getPickedSerialsJson()),
                            item.getDiscrepancyReason(),
                            item.getInventoryMovementId()
                    ))
                    .toList();
            taskView = new PickingTaskView(
                    pickingTask.getId(),
                    pickingTask.getFulfillmentId(),
                    pickingTask.getAssignedToUserId(),
                    pickingTask.getPickingStatus().name(),
                    pickingTask.getStartedByUserId(),
                    pickingTask.getStartedAt(),
                    pickingTask.getCompletedByUserId(),
                    pickingTask.getCompletedAt(),
                    pickingTask.getVerifiedByUserId(),
                    pickingTask.getVerifiedAt(),
                    pickingTask.getNotes(),
                    itemViews
            );
        }

        List<PackingRecordView> packingViews = packingRecords.stream()
                .map(rec -> new PackingRecordView(
                        rec.getId(),
                        rec.getFulfillmentId(),
                        rec.getPackageReference(),
                        rec.getPackageDescription(),
                        rec.getPackageWeight(),
                        rec.getWeightUnit(),
                        rec.getPackingStatus().name(),
                        rec.getPackedByUserId(),
                        rec.getVerifiedByUserId(),
                        rec.getPackedAt(),
                        rec.getDiscrepancyNotes()
                ))
                .toList();

        DispatchRecordView dispatchView = dispatchRecord != null
                ? new DispatchRecordView(
                        dispatchRecord.getId(),
                        dispatchRecord.getFulfillmentId(),
                        dispatchRecord.getDispatchNumber(),
                        dispatchRecord.getDispatchStatus().name(),
                        dispatchRecord.getDispatchedAt(),
                        dispatchRecord.getDispatchedByUserId(),
                        dispatchRecord.getTotalDispatchedQuantity(),
                        dispatchRecord.getCarrierReference(),
                        dispatchRecord.getNotes()
                )
                : null;

        List<FulfillmentStatusHistoryView> historyViews = history.stream()
                .map(h -> new FulfillmentStatusHistoryView(
                        h.getId(),
                        h.getFromStatus() != null ? h.getFromStatus().name() : null,
                        h.getToStatus().name(),
                        h.getReason(),
                        h.getActorUserId(),
                        h.getActorType(),
                        h.getOccurredAt()
                ))
                .toList();

        return new FulfillmentDetailView(
                toView(entity, orderNumber, warehouse),
                taskView,
                packingViews,
                dispatchView,
                historyViews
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

