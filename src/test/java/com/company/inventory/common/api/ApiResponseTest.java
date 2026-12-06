package com.company.inventory.common.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.assertj.core.api.Assertions.assertThat;

class ApiResponseTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void okResponseIncludesDataAndCorrelationId() {
        MDC.put(ApiResponse.CORRELATION_ID_MDC_KEY, "corr-123");

        ApiResponse<String> response = ApiResponse.ok("Loaded", "payload");

        assertThat(response.success()).isTrue();
        assertThat(response.message()).isEqualTo("Loaded");
        assertThat(response.data()).isEqualTo("payload");
        assertThat(response.error()).isNull();
        assertThat(response.correlationId()).isEqualTo("corr-123");
        assertThat(response.timestamp()).isNotNull();
    }

    @Test
    void errorResponseIncludesErrorAndNoData() {
        MDC.put(ApiResponse.CORRELATION_ID_MDC_KEY, "corr-err");
        ApiError apiError = ApiError.of("NOT_FOUND", "Missing item", 404, "/api/v1/items/1");

        ApiResponse<Void> response = ApiResponse.error(apiError);

        assertThat(response.success()).isFalse();
        assertThat(response.message()).isEqualTo("Missing item");
        assertThat(response.data()).isNull();
        assertThat(response.error()).isEqualTo(apiError);
        assertThat(response.correlationId()).isEqualTo("corr-err");
    }
}

