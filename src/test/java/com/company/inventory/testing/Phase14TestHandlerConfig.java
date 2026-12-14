package com.company.inventory.testing;

import com.company.inventory.background.application.BackgroundJobContext;
import com.company.inventory.background.application.BackgroundJobHandler;
import com.company.inventory.background.application.OutboxEventMessage;
import com.company.inventory.background.application.OutboxEventHandler;
import com.company.inventory.background.application.PermanentBackgroundJobException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Test-only asynchronous handlers used to verify retry, permanent-failure, and recovery behavior
 * without depending on external systems.
 */
@TestConfiguration(proxyBeanMethods = false)
public class Phase14TestHandlerConfig {

    public static final String FLAKY_JOB_TYPE = "TEST_FLAKY_JOB";
    public static final String FLAKY_OUTBOX_TYPE = "TEST_FLAKY_OUTBOX";
    public static final String PERMANENT_OUTBOX_TYPE = "TEST_PERMANENT_OUTBOX";

    @Bean
    FlakyBackgroundJobHandler flakyBackgroundJobHandler() {
        return new FlakyBackgroundJobHandler();
    }

    @Bean
    FlakyOutboxEventHandler flakyOutboxEventHandler() {
        return new FlakyOutboxEventHandler();
    }

    @Bean
    PermanentFailureOutboxEventHandler permanentFailureOutboxEventHandler() {
        return new PermanentFailureOutboxEventHandler();
    }

    public static class FlakyBackgroundJobHandler implements BackgroundJobHandler {

        private final AtomicInteger failuresRemaining = new AtomicInteger();

        public void failNext(int attempts) {
            failuresRemaining.set(Math.max(0, attempts));
        }

        public void reset() {
            failuresRemaining.set(0);
        }

        @Override
        public String jobType() {
            return FLAKY_JOB_TYPE;
        }

        @Override
        public void execute(BackgroundJobContext context) {
            if (failuresRemaining.getAndUpdate(value -> Math.max(0, value - 1)) > 0) {
                throw new IllegalStateException("Simulated retryable background failure");
            }
        }
    }

    public static class FlakyOutboxEventHandler implements OutboxEventHandler {

        private final AtomicInteger failuresRemaining = new AtomicInteger();

        public void failNext(int attempts) {
            failuresRemaining.set(Math.max(0, attempts));
        }

        public void reset() {
            failuresRemaining.set(0);
        }

        @Override
        public boolean supports(String eventType) {
            return FLAKY_OUTBOX_TYPE.equals(eventType);
        }

        @Override
        public void handle(OutboxEventMessage event) {
            if (failuresRemaining.getAndUpdate(value -> Math.max(0, value - 1)) > 0) {
                throw new IllegalStateException("Simulated retryable outbox failure");
            }
        }
    }

    public static class PermanentFailureOutboxEventHandler implements OutboxEventHandler {

        @Override
        public boolean supports(String eventType) {
            return PERMANENT_OUTBOX_TYPE.equals(eventType);
        }

        @Override
        public void handle(OutboxEventMessage event) {
            throw new PermanentBackgroundJobException("Simulated permanent outbox failure");
        }
    }
}
