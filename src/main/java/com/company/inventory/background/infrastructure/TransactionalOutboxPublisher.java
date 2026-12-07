package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.OutboxEventPublisher;
import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.common.web.CorrelationIdFilter;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.UUID;

/**
 * Persists outbox events strictly within an active caller transaction
 * ({@link Propagation#MANDATORY}), ensuring atomic business state + event durability.
 */
@Service
class TransactionalOutboxPublisher implements OutboxEventPublisher {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;

    TransactionalOutboxPublisher(
            OutboxEventRepository outboxEventRepository,
            ObjectMapper objectMapper
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public UUID publish(OutboxEventRequest request) {
        String serializedPayload = request.payload() instanceof String rawJson
                ? rawJson
                : objectMapper.writeValueAsString(request.payload());

        String correlationId = MDC.get(CorrelationIdFilter.CORRELATION_ID_MDC_KEY);
        OutboxEventEntity entity = new OutboxEventEntity(
                request.companyId(),
                request.aggregateType(),
                request.aggregateId(),
                request.eventType(),
                serializedPayload,
                correlationId,
                Instant.now()
        );

        return outboxEventRepository.save(entity).getId();
    }
}

