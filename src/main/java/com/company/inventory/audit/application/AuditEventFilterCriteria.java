package com.company.inventory.audit.application;

import com.company.inventory.common.api.BaseFilterCriteria;

import java.util.UUID;

/**
 * Query filter criteria for audit event endpoints.
 */
public class AuditEventFilterCriteria extends BaseFilterCriteria {

    private String action;
    private UUID actorUserId;
    private String outcome;

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public UUID getActorUserId() {
        return actorUserId;
    }

    public void setActorUserId(UUID actorUserId) {
        this.actorUserId = actorUserId;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }
}

