package com.company.inventory.background.application;

import java.util.UUID;

/**
 * Public application interface for scheduling asynchronous work. Modules enqueue work through
 * this port instead of writing background-job rows directly.
 */
public interface BackgroundJobScheduler {

    UUID enqueue(BackgroundJobRequest request);
}
