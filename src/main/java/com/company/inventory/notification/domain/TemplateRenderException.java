package com.company.inventory.notification.domain;

/**
 * Raised when a template cannot be rendered safely, for example because a required variable is
 * missing. Callers treat this as a permanent condition and do not retry the business event.
 */
public class TemplateRenderException extends RuntimeException {

    public TemplateRenderException(String message) {
        super(message);
    }
}
