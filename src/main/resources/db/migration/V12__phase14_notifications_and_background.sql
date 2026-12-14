-- Phase 14: Notifications and Background Processing
-- Adds notification records/templates/preferences/delivery tracking, background jobs/executions,
-- outbox worker coordination columns, tenant RLS policies, permissions, and baseline templates.

-- =============================================================================
-- 1. Outbox Worker Coordination Columns
-- =============================================================================
ALTER TABLE outbox_events
    ADD COLUMN IF NOT EXISTS locked_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS locked_by VARCHAR(100);

CREATE INDEX IF NOT EXISTS idx_outbox_events_processing
    ON outbox_events (status, locked_at);

-- =============================================================================
-- 2. Notification Templates
-- =============================================================================
CREATE TABLE IF NOT EXISTS notification_templates (
    id UUID PRIMARY KEY,
    company_id UUID REFERENCES companies (id),
    template_code VARCHAR(80) NOT NULL,
    notification_type VARCHAR(80) NOT NULL,
    channel VARCHAR(20) NOT NULL,
    subject VARCHAR(255),
    body TEXT NOT NULL,
    variables TEXT,
    language VARCHAR(10) NOT NULL DEFAULT 'en',
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    is_mandatory BOOLEAN NOT NULL DEFAULT FALSE,
    template_version INTEGER NOT NULL DEFAULT 1,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_notification_templates_channel CHECK (channel IN ('IN_APP', 'EMAIL')),
    CONSTRAINT chk_notification_templates_language CHECK (CHAR_LENGTH(TRIM(language)) BETWEEN 2 AND 10),
    CONSTRAINT chk_notification_templates_version CHECK (template_version >= 1)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_templates_platform
    ON notification_templates (template_code, channel, language, template_version)
    WHERE company_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_templates_company
    ON notification_templates (company_id, template_code, channel, language, template_version)
    WHERE company_id IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_notification_templates_lookup
    ON notification_templates (notification_type, channel, is_active);

-- =============================================================================
-- 3. Notification Preferences
-- =============================================================================
CREATE TABLE IF NOT EXISTS notification_preferences (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    recipient_type VARCHAR(20) NOT NULL,
    recipient_id UUID NOT NULL,
    notification_type VARCHAR(80) NOT NULL,
    channel VARCHAR(20) NOT NULL,
    is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_notification_preferences_recipient CHECK (recipient_type IN ('INTERNAL_USER', 'CUSTOMER')),
    CONSTRAINT chk_notification_preferences_channel CHECK (channel IN ('IN_APP', 'EMAIL'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_preferences_recipient
    ON notification_preferences (company_id, recipient_type, recipient_id, notification_type, channel);

-- =============================================================================
-- 4. Notifications
-- =============================================================================
CREATE TABLE IF NOT EXISTS notifications (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    recipient_type VARCHAR(20) NOT NULL,
    recipient_id UUID NOT NULL,
    recipient_membership_id UUID,
    recipient_address VARCHAR(255),
    channel VARCHAR(20) NOT NULL,
    notification_type VARCHAR(80) NOT NULL,
    template_code VARCHAR(80),
    subject VARCHAR(255),
    body TEXT NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    read_at TIMESTAMPTZ,
    sent_at TIMESTAMPTZ,
    delivered_at TIMESTAMPTZ,
    source_event_id UUID,
    deduplication_key VARCHAR(300) NOT NULL,
    related_entity_type VARCHAR(80),
    related_entity_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_notifications_recipient CHECK (recipient_type IN ('INTERNAL_USER', 'CUSTOMER')),
    CONSTRAINT chk_notifications_channel CHECK (channel IN ('IN_APP', 'EMAIL')),
    CONSTRAINT chk_notifications_status CHECK (status IN (
        'PENDING', 'PROCESSING', 'SENT', 'DELIVERED', 'FAILED', 'READ', 'CANCELLED'
    )),
    CONSTRAINT uq_notifications_company_id UNIQUE (company_id, id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_notifications_deduplication
    ON notifications (company_id, deduplication_key);

CREATE INDEX IF NOT EXISTS idx_notifications_recipient_inbox
    ON notifications (company_id, recipient_type, recipient_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_notifications_status_created
    ON notifications (company_id, status, created_at DESC);

-- =============================================================================
-- 5. Notification Delivery Attempts
-- =============================================================================
CREATE TABLE IF NOT EXISTS notification_deliveries (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    notification_id UUID NOT NULL,
    channel VARCHAR(20) NOT NULL,
    attempt_number INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    provider_reference VARCHAR(150),
    error_message TEXT,
    attempted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT chk_notification_deliveries_channel CHECK (channel IN ('IN_APP', 'EMAIL')),
    CONSTRAINT chk_notification_deliveries_status CHECK (status IN ('PENDING', 'SENT', 'FAILED')),
    CONSTRAINT chk_notification_deliveries_attempt CHECK (attempt_number >= 1),
    CONSTRAINT fk_notification_deliveries_notification
        FOREIGN KEY (company_id, notification_id) REFERENCES notifications (company_id, id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_notification_deliveries_attempt
    ON notification_deliveries (notification_id, attempt_number);

CREATE INDEX IF NOT EXISTS idx_notification_deliveries_notification
    ON notification_deliveries (company_id, notification_id, attempted_at DESC);

-- =============================================================================
-- 6. Background Jobs and Executions
-- =============================================================================
CREATE TABLE IF NOT EXISTS background_jobs (
    id UUID PRIMARY KEY,
    company_id UUID REFERENCES companies (id),
    job_type VARCHAR(80) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    priority INTEGER NOT NULL DEFAULT 0,
    payload TEXT,
    scheduled_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL DEFAULT 5,
    last_error TEXT,
    idempotency_key VARCHAR(220),
    correlation_id VARCHAR(64),
    locked_at TIMESTAMPTZ,
    locked_by VARCHAR(100),
    started_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_background_jobs_status CHECK (status IN (
        'PENDING', 'SCHEDULED', 'PROCESSING', 'COMPLETED', 'RETRY_PENDING', 'FAILED', 'CANCELLED'
    )),
    CONSTRAINT chk_background_jobs_attempts CHECK (attempt_count >= 0 AND max_attempts >= 1),
    CONSTRAINT chk_background_jobs_priority CHECK (priority >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_background_jobs_idempotency
    ON background_jobs (company_id, idempotency_key)
    WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_background_jobs_dispatch
    ON background_jobs (status, scheduled_at, priority DESC);

CREATE INDEX IF NOT EXISTS idx_background_jobs_company_created
    ON background_jobs (company_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_background_jobs_processing
    ON background_jobs (status, locked_at);

CREATE TABLE IF NOT EXISTS background_job_executions (
    id UUID PRIMARY KEY,
    company_id UUID REFERENCES companies (id),
    job_id UUID NOT NULL REFERENCES background_jobs (id),
    attempt_number INTEGER NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    error_message TEXT,
    worker_id VARCHAR(100),
    started_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ NOT NULL,
    duration_ms BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT chk_background_job_executions_outcome CHECK (outcome IN ('SUCCESS', 'FAILED')),
    CONSTRAINT chk_background_job_executions_attempt CHECK (attempt_number >= 1),
    CONSTRAINT chk_background_job_executions_duration CHECK (duration_ms >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_background_job_executions_attempt
    ON background_job_executions (job_id, attempt_number);

CREATE INDEX IF NOT EXISTS idx_background_job_executions_job
    ON background_job_executions (job_id, started_at ASC);

DROP TRIGGER IF EXISTS trg_background_job_executions_immutable ON background_job_executions;
CREATE TRIGGER trg_background_job_executions_immutable
    BEFORE UPDATE OR DELETE ON background_job_executions
    FOR EACH ROW EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 7. Baseline Notification Templates (Platform, English)
-- =============================================================================
DO $$
DECLARE
    template_row RECORD;
BEGIN
    FOR template_row IN
        SELECT * FROM (VALUES
            ('ORDER_CONFIRMED', 'Order {{orderNumber}} confirmed',
             'Hello {{recipientName}}, your order {{orderNumber}} has been confirmed.', 'orderNumber,recipientName'),
            ('ORDER_CANCELLED', 'Order {{orderNumber}} cancelled',
             'Hello {{recipientName}}, your order {{orderNumber}} has been cancelled.', 'orderNumber,recipientName'),
            ('FULFILLMENT_PACKED', 'Fulfillment {{fulfillmentNumber}} packed',
             'Hello {{recipientName}}, fulfillment {{fulfillmentNumber}} has been packed.', 'fulfillmentNumber,recipientName'),
            ('FULFILLMENT_DISPATCHED', 'Fulfillment {{fulfillmentNumber}} dispatched',
             'Hello {{recipientName}}, fulfillment {{fulfillmentNumber}} has been dispatched.', 'fulfillmentNumber,recipientName'),
            ('DELIVERY_STARTED', 'Delivery {{deliveryNumber}} is out for delivery',
             'Hello {{recipientName}}, delivery {{deliveryNumber}} is out for delivery.', 'deliveryNumber,recipientName'),
            ('DELIVERY_FAILED', 'Delivery {{deliveryNumber}} failed',
             'Hello {{recipientName}}, delivery {{deliveryNumber}} could not be completed. Reason: {{failureReason}}.', 'deliveryNumber,failureReason,recipientName'),
            ('DELIVERY_COMPLETED', 'Delivery {{deliveryNumber}} completed',
             'Hello {{recipientName}}, delivery {{deliveryNumber}} has been completed.', 'deliveryNumber,recipientName'),
            ('PAYMENT_RECORDED', 'Payment {{paymentNumber}} recorded',
             'Hello {{recipientName}}, payment {{paymentNumber}} of {{amount}} has been recorded.', 'paymentNumber,amount,recipientName'),
            ('REFUND_RECORDED', 'Refund {{refundReference}} recorded',
             'Hello {{recipientName}}, refund {{refundReference}} of {{refundAmount}} has been recorded.', 'refundReference,refundAmount,recipientName'),
            ('RETURN_APPROVED', 'Return {{returnNumber}} approved',
             'Hello {{recipientName}}, return {{returnNumber}} has been approved.', 'returnNumber,recipientName'),
            ('RETURN_REJECTED', 'Return {{returnNumber}} rejected',
             'Hello {{recipientName}}, return {{returnNumber}} has been rejected. Reason: {{reason}}.', 'returnNumber,reason,recipientName'),
            ('PROCUREMENT_PO_APPROVED', 'Purchase order {{poNumber}} approved',
             'Purchase order {{poNumber}} has been approved.', 'poNumber'),
            ('PROCUREMENT_GOODS_RECEIVED', 'Goods received for {{poNumber}}',
             'Goods receipt {{receiptNumber}} for purchase order {{poNumber}} has been recorded.', 'receiptNumber,poNumber'),
            ('INVENTORY_STOCK_ADJUSTED', 'Stock adjustment recorded',
             'A stock adjustment of type {{type}} for quantity {{quantity}} has been recorded.', 'type,quantity'),
            ('SYSTEM_JOB_FAILURE', 'Background job failure alert',
             'Background job type {{jobType}} failed after repeated attempts. Reference: {{jobId}}.', 'jobType,jobId')
        ) AS v(code, subject, body, vars)
    LOOP
        INSERT INTO notification_templates (
            id, company_id, template_code, notification_type, channel, subject, body, variables,
            language, is_active, is_mandatory, template_version
        )
        SELECT
            gen_random_uuid(), NULL, template_row.code, template_row.code, channels.channel,
            template_row.subject, template_row.body, template_row.vars, 'en', TRUE,
            CASE WHEN template_row.code = 'SYSTEM_JOB_FAILURE' THEN TRUE ELSE FALSE END, 1
        FROM (VALUES ('IN_APP'), ('EMAIL')) AS channels(channel)
        WHERE NOT (template_row.code = 'SYSTEM_JOB_FAILURE' AND channels.channel = 'EMAIL');
    END LOOP;
END $$;

-- =============================================================================
-- 8. PostgreSQL Row-Level Security
-- =============================================================================
ALTER TABLE notification_templates ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification_templates FORCE ROW LEVEL SECURITY;
CREATE POLICY notification_templates_tenant_isolation ON notification_templates
    USING (company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE notification_preferences ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification_preferences FORCE ROW LEVEL SECURITY;
CREATE POLICY notification_preferences_tenant_isolation ON notification_preferences
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE notifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE notifications FORCE ROW LEVEL SECURITY;
CREATE POLICY notifications_tenant_isolation ON notifications
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE notification_deliveries ENABLE ROW LEVEL SECURITY;
ALTER TABLE notification_deliveries FORCE ROW LEVEL SECURITY;
CREATE POLICY notification_deliveries_tenant_isolation ON notification_deliveries
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE background_jobs ENABLE ROW LEVEL SECURITY;
ALTER TABLE background_jobs FORCE ROW LEVEL SECURITY;
CREATE POLICY background_jobs_tenant_isolation ON background_jobs
    USING (company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE background_job_executions ENABLE ROW LEVEL SECURITY;
ALTER TABLE background_job_executions FORCE ROW LEVEL SECURITY;
CREATE POLICY background_job_executions_tenant_isolation ON background_job_executions
    USING (company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN');

-- =============================================================================
-- 9. Permissions and Baseline Grants
-- =============================================================================
INSERT INTO permissions (id, permission_code, permission_name, description, module_name, permission_scope)
VALUES
    ('00000000-0000-0000-0002-000000000148', 'NOTIFICATION_VIEW', 'View Notifications',
     'View own in-app notifications and manage personal notification preferences', 'notification', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000149', 'NOTIFICATION_MANAGE', 'Manage Notification Delivery',
     'Monitor notification delivery across the company and manage delivery failures', 'notification', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000150', 'BACKGROUND_JOB_VIEW', 'View Background Jobs',
     'Monitor background jobs, executions, and outbox processing', 'background', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000151', 'BACKGROUND_JOB_MANAGE', 'Manage Background Jobs',
     'Retry or cancel eligible background jobs', 'background', 'COMPANY')
ON CONFLICT (permission_code) DO NOTHING;

-- Every internal baseline role has an in-app inbox.
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code = 'NOTIFICATION_VIEW'
WHERE r.role_code IN (
    'BRANCH_WAREHOUSE_MANAGER', 'WAREHOUSE_STAFF', 'SALES_STAFF_CASHIER', 'DELIVERY_PERSONNEL'
)
  AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- Company administrators and owners operate monitoring and recovery.
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code IN (
    'NOTIFICATION_VIEW', 'NOTIFICATION_MANAGE', 'BACKGROUND_JOB_VIEW', 'BACKGROUND_JOB_MANAGE'
)
WHERE r.role_code IN ('COMPANY_OWNER', 'COMPANY_ADMINISTRATOR')
  AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;
