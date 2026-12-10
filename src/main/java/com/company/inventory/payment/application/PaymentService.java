package com.company.inventory.payment.application;

import com.company.inventory.common.api.PagedResponse;
import com.company.inventory.common.application.security.AuthenticatedPrincipal;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PaymentService {

    PagedResponse<PaymentView> listPayments(
            AuthenticatedPrincipal principal,
            UUID customerId,
            String paymentMethod,
            String search,
            Pageable pageable
    );

    PaymentDetailView getPayment(AuthenticatedPrincipal principal, UUID paymentId);

    PaymentDetailView recordPayment(
            AuthenticatedPrincipal principal,
            RecordPaymentCommand command,
            String ipAddress
    );

    PaymentDetailView allocatePayment(
            AuthenticatedPrincipal principal,
            UUID paymentId,
            AllocatePaymentCommand command,
            String ipAddress
    );

    List<PaymentAllocationView> listOrderAllocations(AuthenticatedPrincipal principal, UUID orderId);

    record AllocationLineInput(
            @NotNull(message = "salesOrderId is required") UUID salesOrderId,
            @NotNull(message = "allocatedAmount is required")
            @DecimalMin(value = "0.0001", message = "allocatedAmount must be greater than zero")
            BigDecimal allocatedAmount,
            @Size(max = 1000) String notes
    ) {
    }

    record RecordPaymentCommand(
            @NotBlank(message = "paymentNumber is required") @Size(max = 80) String paymentNumber,
            UUID customerId,
            @NotBlank(message = "paymentMethod is required") String paymentMethod,
            @Size(max = 120) String paymentReference,
            @Pattern(regexp = "^$|^[A-Za-z]{3}$", message = "Currency code must be a 3-letter ISO code")
            String currency,
            @NotNull(message = "amount is required")
            @DecimalMin(value = "0.0001", message = "amount must be greater than zero")
            BigDecimal amount,
            Instant receivedAt,
            @Size(max = 2000) String notes,
            @Valid List<AllocationLineInput> allocations
    ) {
    }

    record AllocatePaymentCommand(
            @NotEmpty(message = "At least one allocation is required")
            @Valid List<AllocationLineInput> allocations
    ) {
    }

    record PaymentView(
            UUID id,
            UUID companyId,
            String paymentNumber,
            UUID customerId,
            String paymentMethod,
            String paymentReference,
            String currency,
            BigDecimal amount,
            BigDecimal allocatedAmount,
            BigDecimal unallocatedAmount,
            Instant receivedAt,
            UUID recordedByUserId,
            Instant createdAt
    ) {
    }

    record PaymentAllocationView(
            UUID id,
            UUID paymentId,
            UUID salesOrderId,
            BigDecimal allocatedAmount,
            String currency,
            UUID allocatedByUserId,
            Instant allocatedAt,
            String notes
    ) {
    }

    record PaymentDetailView(
            UUID id,
            UUID companyId,
            String paymentNumber,
            UUID customerId,
            String paymentMethod,
            String paymentReference,
            String currency,
            BigDecimal amount,
            BigDecimal allocatedAmount,
            BigDecimal unallocatedAmount,
            Instant receivedAt,
            UUID recordedByUserId,
            String notes,
            List<PaymentAllocationView> allocations,
            Instant createdAt
    ) {
    }
}

