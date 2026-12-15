package com.company.inventory.inventory.infrastructure;

import com.company.inventory.catalog.application.CatalogLookupPort.TrackingConfigurationSummary;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import com.company.inventory.common.domain.MoneyConstants;
import com.company.inventory.common.exception.BusinessRuleException;
import com.company.inventory.common.exception.ForbiddenException;
import com.company.inventory.inventory.application.InventoryOperationsPort.AvailabilityView;
import com.company.inventory.inventory.application.InventoryOperationsPort.MovementView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationItemView;
import com.company.inventory.inventory.application.InventoryOperationsPort.ReservationView;
import com.company.inventory.inventory.application.InventoryService.InventoryBalanceView;
import com.company.inventory.inventory.application.InventoryService.InventoryBatchView;
import com.company.inventory.inventory.application.InventoryService.InventorySerialItemView;
import com.company.inventory.inventory.application.InventoryService.StockAdjustmentView;
import com.company.inventory.inventory.application.InventoryService.StockCountItemView;
import com.company.inventory.inventory.application.InventoryService.StockCountView;
import com.company.inventory.inventory.domain.InventoryBalanceEntity;
import com.company.inventory.inventory.domain.InventoryBatchEntity;
import com.company.inventory.inventory.domain.InventoryMovementEntity;
import com.company.inventory.inventory.domain.InventorySerialItemEntity;
import com.company.inventory.inventory.domain.MovementType;
import com.company.inventory.inventory.domain.StockAdjustmentEntity;
import com.company.inventory.inventory.domain.StockCountEntity;
import com.company.inventory.inventory.domain.StockCountItemEntity;
import com.company.inventory.inventory.domain.StockReservationEntity;
import com.company.inventory.inventory.domain.StockReservationItemEntity;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
class InventorySupportHelper {

    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {
    };

    private final InventoryBalanceRepository balanceRepository;
    private final InventoryBatchRepository batchRepository;
    private final InventoryMovementRepository movementRepository;
    private final ObjectMapper objectMapper;

    InventorySupportHelper(
            InventoryBalanceRepository balanceRepository,
            InventoryBatchRepository batchRepository,
            InventoryMovementRepository movementRepository,
            ObjectMapper objectMapper
    ) {
        this.balanceRepository = balanceRepository;
        this.batchRepository = batchRepository;
        this.movementRepository = movementRepository;
        this.objectMapper = objectMapper;
    }

    LocalDate todayUtc() {
        return LocalDate.now(ZoneOffset.UTC);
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

    InventoryBalanceEntity lockAndGetOrCreateBalance(UUID companyId, UUID warehouseId, UUID variantId) {
        balanceRepository.insertIfAbsent(UUID.randomUUID(), companyId, warehouseId, variantId);
        return balanceRepository.findForUpdate(companyId, warehouseId, variantId)
                .orElseThrow(() -> new IllegalStateException("Failed to acquire inventory balance row lock"));
    }

    Map<WarehouseVariantKey, InventoryBalanceEntity> lockBalancesInDeterministicOrder(
            UUID companyId,
            Collection<WarehouseVariantKey> keys
    ) {
        List<WarehouseVariantKey> sorted = keys.stream()
                .distinct()
                .sorted(Comparator.comparing((WarehouseVariantKey k) -> k.warehouseId().toString())
                        .thenComparing(k -> k.productVariantId().toString()))
                .toList();
        Map<WarehouseVariantKey, InventoryBalanceEntity> result = new LinkedHashMap<>();
        for (WarehouseVariantKey key : sorted) {
            result.put(key, lockAndGetOrCreateBalance(companyId, key.warehouseId(), key.productVariantId()));
        }
        return result;
    }

    List<String> normalizeAndValidateSerials(
            TrackingConfigurationSummary tracking,
            BigDecimal quantity,
            List<String> rawSerials,
            boolean requiredWhenEnabled
    ) {
        List<String> cleaned = rawSerials == null
                ? List.of()
                : rawSerials.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).toList();

        if (!tracking.serialTrackingEnabled()) {
            if (!cleaned.isEmpty()) {
                throw new BusinessRuleException(
                        "SERIAL_TRACKING_NOT_ENABLED",
                        "Serial numbers are not enabled for product variant " + tracking.productVariantId()
                );
            }
            return List.of();
        }

        validateWholeQuantityForSerial(quantity);

        if (cleaned.isEmpty()) {
            if (requiredWhenEnabled) {
                throw new BusinessRuleException(
                        "SERIAL_NUMBERS_REQUIRED",
                        "Serial numbers are required for serial-tracked variant " + tracking.productVariantId()
                );
            }
            return List.of();
        }

        Set<String> unique = new LinkedHashSet<>(cleaned);
        if (unique.size() != cleaned.size()) {
            throw new BusinessRuleException("DUPLICATE_SERIAL_NUMBER", "Duplicate serial numbers in request");
        }
        int expectedCount = quantity.intValueExact();
        if (unique.size() != expectedCount) {
            throw new BusinessRuleException(
                    "SERIAL_COUNT_MISMATCH",
                    "Expected " + expectedCount + " serial numbers, but received " + unique.size()
            );
        }
        return List.copyOf(unique);
    }

    void validateWholeQuantityForSerial(BigDecimal quantity) {
        try {
            quantity.stripTrailingZeros().intValueExact();
        } catch (ArithmeticException ex) {
            throw new BusinessRuleException(
                    "INVALID_SERIAL_QUANTITY",
                    "Quantity for a serial-tracked variant must be a whole number"
            );
        }
    }

    void validateBatchAndExpiryInputs(
            TrackingConfigurationSummary tracking,
            String batchNumber,
            LocalDate expiryDate,
            boolean requireExpiryOnInbound
    ) {
        if (tracking.batchTrackingEnabled() && (batchNumber == null || batchNumber.isBlank())) {
            throw new BusinessRuleException(
                    "BATCH_NUMBER_REQUIRED",
                    "Batch number is required for batch-tracked variant " + tracking.productVariantId()
            );
        }
        if (tracking.expiryTrackingEnabled() && requireExpiryOnInbound && expiryDate == null) {
            throw new BusinessRuleException(
                    "EXPIRY_DATE_REQUIRED",
                    "Expiry date is required for expiry-tracked variant " + tracking.productVariantId()
            );
        }
    }

    BigDecimal computeNonExpiredEligible(
            UUID companyId,
            InventoryBalanceEntity balance,
            boolean batchOrExpiryTracked,
            LocalDate today
    ) {
        BigDecimal balanceNonDamagedNonQuar = balance.nonDamagedNonQuarantinedOnHand();
        if (!batchOrExpiryTracked) {
            return balanceNonDamagedNonQuar;
        }
        List<InventoryBatchEntity> batches = batchRepository.findAllByCompanyIdAndWarehouseIdAndProductVariantId(
                companyId, balance.getWarehouseId(), balance.getProductVariantId());
        if (batches.isEmpty()) {
            return balanceNonDamagedNonQuar;
        }
        BigDecimal batchEligible = batches.stream()
                .map(b -> b.eligibleOnHand(today))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return MoneyConstants.normalizeStorageAmount(batchEligible.min(balanceNonDamagedNonQuar));
    }

    BigDecimal computeExpiredQuantity(
            UUID companyId,
            InventoryBalanceEntity balance,
            boolean expiryTracked,
            LocalDate today
    ) {
        if (!expiryTracked) {
            return MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
        }
        List<InventoryBatchEntity> batches = batchRepository.findAllByCompanyIdAndWarehouseIdAndProductVariantId(
                companyId, balance.getWarehouseId(), balance.getProductVariantId());
        BigDecimal expired = batches.stream()
                .map(b -> b.expiredQuantity(today))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return MoneyConstants.normalizeStorageAmount(expired.min(balance.nonDamagedNonQuarantinedOnHand()));
    }

    InventoryMovementEntity recordMovement(
            UUID companyId,
            UUID warehouseId,
            UUID productVariantId,
            MovementType movementType,
            BigDecimal quantity,
            BigDecimal beforeOnHand,
            BigDecimal afterOnHand,
            BigDecimal beforeReserved,
            BigDecimal afterReserved,
            BigDecimal unitCost,
            BigDecimal totalCost,
            String currency,
            UUID batchId,
            String batchNumber,
            LocalDate expiryDate,
            List<String> serialNumbers,
            String referenceType,
            UUID referenceId,
            String referenceCode,
            String reason,
            UUID actorUserId,
            String actorType,
            Instant occurredAt
    ) {
        return movementRepository.save(new InventoryMovementEntity(
                companyId,
                warehouseId,
                productVariantId,
                movementType,
                quantity,
                beforeOnHand,
                afterOnHand,
                beforeReserved,
                afterReserved,
                unitCost,
                totalCost,
                currency,
                batchId,
                batchNumber,
                expiryDate,
                serializeSerials(serialNumbers),
                referenceType,
                referenceId,
                referenceCode,
                reason,
                actorUserId,
                actorType,
                occurredAt
        ));
    }

    String serializeSerials(List<String> serials) {
        if (serials == null || serials.isEmpty()) {
            return null;
        }
        return objectMapper.writeValueAsString(serials);
    }

    List<String> deserializeSerials(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return objectMapper.readValue(json, STRING_LIST_TYPE);
    }

    InventoryBalanceView toBalanceView(
            InventoryBalanceEntity entity,
            boolean batchOrExpiryTracked,
            boolean expiryTracked,
            LocalDate today
    ) {
        BigDecimal nonExpiredEligible = computeNonExpiredEligible(entity.getCompanyId(), entity, batchOrExpiryTracked, today);
        BigDecimal expired = computeExpiredQuantity(entity.getCompanyId(), entity, expiryTracked, today);
        BigDecimal available = entity.availableFromEligible(nonExpiredEligible);
        return new InventoryBalanceView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getWarehouseId(),
                entity.getProductVariantId(),
                entity.getOnHandQuantity(),
                entity.getReservedQuantity(),
                entity.getDamagedQuantity(),
                entity.getQuarantinedQuantity(),
                expired,
                nonExpiredEligible,
                available,
                entity.getInTransitQuantity(),
                entity.getUpdatedAt()
        );
    }

    AvailabilityView toAvailabilityView(
            UUID companyId,
            UUID warehouseId,
            UUID variantId,
            InventoryBalanceEntity entity,
            boolean batchOrExpiryTracked,
            boolean expiryTracked,
            LocalDate today
    ) {
        if (entity == null) {
            BigDecimal zero = MoneyConstants.normalizeStorageAmount(BigDecimal.ZERO);
            return new AvailabilityView(companyId, warehouseId, variantId, zero, zero, zero, zero, zero, zero, zero, zero);
        }
        InventoryBalanceView bv = toBalanceView(entity, batchOrExpiryTracked, expiryTracked, today);
        return new AvailabilityView(
                companyId,
                warehouseId,
                variantId,
                bv.onHandQuantity(),
                bv.reservedQuantity(),
                bv.damagedQuantity(),
                bv.quarantinedQuantity(),
                bv.expiredQuantity(),
                bv.eligibleOnHandQuantity(),
                bv.availableQuantity(),
                bv.inTransitQuantity()
        );
    }

    InventoryBatchView toBatchView(InventoryBatchEntity entity, LocalDate today) {
        return new InventoryBatchView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getWarehouseId(),
                entity.getProductVariantId(),
                entity.getBatchNumber(),
                entity.getManufactureDate(),
                entity.getExpiryDate(),
                entity.getOnHandQuantity(),
                entity.getReservedQuantity(),
                entity.getDamagedQuantity(),
                entity.getQuarantinedQuantity(),
                entity.eligibleOnHand(today),
                entity.availableQuantity(today),
                entity.getStatus().name()
        );
    }

    InventorySerialItemView toSerialView(InventorySerialItemEntity entity) {
        return new InventorySerialItemView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getWarehouseId(),
                entity.getProductVariantId(),
                entity.getBatchId(),
                entity.getSerialNumber(),
                entity.getStatus().name(),
                entity.getReservationId(),
                entity.getTransferId(),
                entity.getCostLayerId()
        );
    }

    MovementView toMovementView(InventoryMovementEntity entity) {
        return toMovementView(entity, true);
    }

    MovementView toMovementView(InventoryMovementEntity entity, boolean includeCost) {
        return new MovementView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getWarehouseId(),
                entity.getProductVariantId(),
                entity.getMovementType().name(),
                entity.getQuantity(),
                entity.getBalanceBeforeOnHand(),
                entity.getBalanceAfterOnHand(),
                entity.getReservedBefore(),
                entity.getReservedAfter(),
                includeCost ? entity.getUnitCost() : null,
                includeCost ? entity.getTotalCost() : null,
                entity.getCurrency(),
                entity.getBatchId(),
                entity.getBatchNumber(),
                entity.getExpiryDate(),
                deserializeSerials(entity.getSerialNumbersJson()),
                entity.getReferenceType(),
                entity.getReferenceId(),
                entity.getReferenceCode(),
                entity.getReason(),
                entity.getActorUserId(),
                entity.getActorType(),
                entity.getOccurredAt()
        );
    }

    ReservationView toReservationView(StockReservationEntity header, List<StockReservationItemEntity> items) {
        List<ReservationItemView> itemViews = items.stream()
                .map(item -> new ReservationItemView(
                        item.getId(),
                        item.getWarehouseId(),
                        item.getProductVariantId(),
                        item.getBatchId(),
                        item.getRequestedQuantity(),
                        item.getReservedQuantity(),
                        item.getFulfilledQuantity(),
                        item.getReleasedQuantity(),
                        item.remainingReservedQuantity(),
                        deserializeSerials(item.getSerialNumbersJson())
                ))
                .toList();
        return new ReservationView(
                header.getId(),
                header.getCompanyId(),
                header.getReservationReference(),
                header.getReferenceType().name(),
                header.getReferenceId(),
                header.getReservationPolicy(),
                header.getStatus().name(),
                header.getExpiresAt(),
                header.getReleasedAt(),
                header.getReleaseReason(),
                itemViews,
                header.getCreatedAt()
        );
    }

    StockAdjustmentView toAdjustmentView(StockAdjustmentEntity entity) {
        return toAdjustmentView(entity, true);
    }

    StockAdjustmentView toAdjustmentView(StockAdjustmentEntity entity, boolean includeCost) {
        return new StockAdjustmentView(
                entity.getId(),
                entity.getCompanyId(),
                entity.getWarehouseId(),
                entity.getProductVariantId(),
                entity.getBatchId(),
                entity.getAdjustmentType().name(),
                entity.getQuantity(),
                includeCost ? entity.getUnitCost() : null,
                includeCost ? entity.getTotalCost() : null,
                entity.getCurrency(),
                entity.getReasonCode(),
                entity.getReasonNotes(),
                entity.getReferenceCode(),
                entity.getMovementId(),
                entity.getAdjustedByUserId(),
                entity.getAdjustedAt()
        );
    }

    StockCountView toStockCountView(StockCountEntity header, List<StockCountItemEntity> items) {
        List<StockCountItemView> itemViews = items.stream()
                .map(i -> new StockCountItemView(
                        i.getId(),
                        i.getProductVariantId(),
                        i.getBatchId(),
                        i.getExpectedQuantity(),
                        i.getCountedQuantity(),
                        i.getDiscrepancyQuantity(),
                        i.getVarianceReason(),
                        i.isAdjustmentApplied(),
                        i.getMovementId()
                ))
                .toList();
        return new StockCountView(
                header.getId(),
                header.getCompanyId(),
                header.getWarehouseId(),
                header.getCountNumber(),
                header.getStatus().name(),
                header.getNotes(),
                header.getStartedByUserId(),
                header.getCompletedByUserId(),
                header.getCompletedAt(),
                itemViews,
                header.getCreatedAt()
        );
    }

    String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    record WarehouseVariantKey(UUID warehouseId, UUID productVariantId) {
    }
}

