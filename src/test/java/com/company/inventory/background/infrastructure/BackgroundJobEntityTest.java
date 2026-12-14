package com.company.inventory.background.infrastructure;

import com.company.inventory.background.domain.BackgroundJobStatus;
import com.company.inventory.background.domain.OutboxEventStatus;
import com.company.inventory.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BackgroundJobEntityTest {

    private static final Instant NOW = Instant.parse("2026-01-01T10:00:00Z");

    @Test
    void retriesWithBackoffThenCompletes() {
        BackgroundJobEntity job = job();
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.PENDING);

        job.beginProcessing("worker-1", NOW);
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.PROCESSING);
        assertThat(job.getAttemptCount()).isEqualTo(1);

        job.recordFailure("transient", false, NOW.plusSeconds(30), NOW);
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.RETRY_PENDING);
        assertThat(job.getScheduledAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(job.getLastError()).isEqualTo("transient");

        job.beginProcessing("worker-2", NOW.plusSeconds(30));
        assertThat(job.getAttemptCount()).isEqualTo(2);
        job.complete(NOW.plusSeconds(31));
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.COMPLETED);
        assertThat(job.getCompletedAt()).isEqualTo(NOW.plusSeconds(31));
    }

    @Test
    void exhaustedJobCanBeRetriedOnlyAfterPermanentFailure() {
        BackgroundJobEntity job = job();
        assertThatThrownBy(() -> job.retry(NOW))
                .isInstanceOf(BusinessRuleException.class);

        job.beginProcessing("worker", NOW);
        job.recordFailure("permanent", true, NOW, NOW);
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.FAILED);

        job.retry(NOW.plusSeconds(60));
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.PENDING);
        assertThat(job.getAttemptCount()).isZero();
        assertThat(job.getLastError()).isNull();
    }

    @Test
    void onlyPendingOrScheduledJobsCanBeCancelled() {
        BackgroundJobEntity job = job();
        job.cancel(NOW);
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.CANCELLED);

        assertThatThrownBy(() -> job.cancel(NOW))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void interruptedWorkerLocksAreRecoveredWithoutExceedingAttempts() {
        BackgroundJobEntity job = new BackgroundJobEntity(
                UUID.randomUUID(),
                "TEST",
                "{}",
                0,
                NOW.minusSeconds(60),
                2,
                null,
                null,
                NOW.minusSeconds(60)
        );
        job.beginProcessing("worker-1", NOW.minusSeconds(10));
        job.recoverAbandoned(NOW);
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.RETRY_PENDING);
        assertThat(job.getScheduledAt()).isEqualTo(NOW);
        assertThat(job.getLockedAt()).isNull();

        job.beginProcessing("worker-2", NOW);
        job.recoverAbandoned(NOW.plusSeconds(1));
        assertThat(job.getStatus()).isEqualTo(BackgroundJobStatus.FAILED);
    }

    @Test
    void futureScheduledJobsStartAsScheduledAndCanBeClaimed() {
        BackgroundJobEntity scheduledJob = new BackgroundJobEntity(
                UUID.randomUUID(),
                "SCHEDULED_TEST",
                "{}",
                1,
                NOW.plusSeconds(300),
                3,
                null,
                null,
                NOW
        );
        assertThat(scheduledJob.getStatus()).isEqualTo(BackgroundJobStatus.SCHEDULED);

        scheduledJob.beginProcessing("worker-1", NOW.plusSeconds(300));
        assertThat(scheduledJob.getStatus()).isEqualTo(BackgroundJobStatus.PROCESSING);
        assertThat(scheduledJob.getAttemptCount()).isEqualTo(1);
    }

    @Test
    void outboxEntityTransitionsThroughProcessingRetryAndFailure() {
        OutboxEventEntity event = new OutboxEventEntity(
                UUID.randomUUID(),
                "SalesOrder",
                UUID.randomUUID(),
                "ORDER_CONFIRMED",
                "{}",
                "corr-1",
                NOW
        );
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);

        event.beginProcessing("outbox-1", NOW);
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PROCESSING);
        assertThat(event.getAttemptCount()).isEqualTo(1);

        event.recordFailure("temporary outage", false, NOW.plusSeconds(30), NOW);
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(event.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(30));

        event.beginProcessing("outbox-2", NOW.plusSeconds(30));
        event.recordFailure("permanent failure", true, NOW.plusSeconds(31), NOW.plusSeconds(31));
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.FAILED);
        assertThat(event.getProcessedAt()).isEqualTo(NOW.plusSeconds(31));
    }

    private BackgroundJobEntity job() {
        return new BackgroundJobEntity(
                UUID.randomUUID(),
                "TEST",
                "{}",
                0,
                NOW,
                3,
                null,
                null,
                NOW
        );
    }
}
