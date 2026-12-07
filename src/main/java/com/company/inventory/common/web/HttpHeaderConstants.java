package com.company.inventory.common.web;

/**
 * Standard HTTP header and request-attribute constants across the REST API.
 */
public final class HttpHeaderConstants {

    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
    public static final String COMPANY_ID_HEADER = "X-Company-Id";
    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String IDEMPOTENCY_REPLAYED_HEADER = "Idempotency-Replayed";
    public static final String CSRF_HEADER = "X-XSRF-TOKEN";

    /**
     * Request attribute holding a syntactically valid UUID parsed from {@code X-Company-Id}.
     * This is strictly unverified request context, never proof of authorization.
     */
    public static final String REQUESTED_COMPANY_ID_ATTRIBUTE = "com.company.inventory.requestedCompanyId";

    private HttpHeaderConstants() {
    }
}

