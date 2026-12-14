package com.company.inventory.background.infrastructure;

import com.company.inventory.background.application.BackgroundProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Enables in-process asynchronous worker scheduling without Docker, external brokers, or a
 * separate runtime. Multiple application instances remain safe because work is claimed with
 * PostgreSQL {@code FOR UPDATE SKIP LOCKED}.
 */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
class BackgroundSchedulingConfig {

    @Bean(name = "taskScheduler")
    ThreadPoolTaskScheduler backgroundTaskScheduler(BackgroundProperties properties) {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(properties.schedulingEnabled() ? 4 : 1);
        scheduler.setThreadNamePrefix("background-worker-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(20);
        return scheduler;
    }
}
