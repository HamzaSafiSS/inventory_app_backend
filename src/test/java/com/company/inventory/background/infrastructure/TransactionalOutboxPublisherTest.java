package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.OutboxEventRequest;
import com.company.inventory.background.domain.OutboxEventStatus;
import com.company.inventory.common.web.CorrelationIdFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.MDC;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Method;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TransactionalOutboxPublisherTest {

    @Mock
    private OutboxEventRepository repository;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void persistsPendingOutboxEventWithSerializedPayloadAndCorrelationId() {
        MDC.put(CorrelationIdFilter.CORRELATION_ID_MDC_KEY, "corr-outbox-1");
        TransactionalOutboxPublisher publisher = new TransactionalOutboxPublisher(repository, jsonMapper);
        when(repository.save(any(OutboxEventEntity.class))).thenAnswer(inv -> inv.getArgument(0));

        UUID companyId = UUID.randomUUID();
        UUID aggregateId = UUID.randomUUID();
        publisher.publish(new OutboxEventRequest(
                companyId,
                "SalesOrder",
                aggregateId,
                "SalesOrderConfirmed",
                Map.of("orderNumber", "SO-1001")
        ));

        ArgumentCaptor<OutboxEventEntity> captor = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(captor.capture());

        OutboxEventEntity saved = captor.getValue();
        assertThat(saved.getCompanyId()).isEqualTo(companyId);
        assertThat(saved.getAggregateType()).isEqualTo("SalesOrder");
        assertThat(saved.getAggregateId()).isEqualTo(aggregateId);
        assertThat(saved.getEventType()).isEqualTo("SalesOrderConfirmed");
        assertThat(saved.getPayload()).contains("SO-1001");
        assertThat(saved.getCorrelationId()).isEqualTo("corr-outbox-1");
        assertThat(saved.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(saved.getAttemptCount()).isZero();
    }

    @Test
    void enforcesMandatoryTransactionPropagation() throws Exception {
        Method publishMethod = TransactionalOutboxPublisher.class.getDeclaredMethod("publish", OutboxEventRequest.class);
        Transactional transactional = publishMethod.getAnnotation(Transactional.class);

        assertThat(transactional).isNotNull();
        assertThat(transactional.propagation()).isEqualTo(Propagation.MANDATORY);
    }
}

