-- Phase 14 continuation: RLS policy tightening, platform job idempotency,
-- coordinated recurring-job lock table, Super Admin monitoring permission,
-- and operational alert baseline template.

SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true);

-- =============================================================================
-- 1. Tighten Row-Level Security Policies on Phase 14 Tables
-- =============================================================================
DROP POLICY IF EXISTS notification_templates_tenant_isolation ON notification_templates;
CREATE POLICY notification_templates_tenant_isolation ON notification_templates
    USING (company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK ((company_id IS NULL AND app_current_rls_scope() = 'PLATFORM_ADMIN')
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN');

DROP POLICY IF EXISTS background_jobs_tenant_isolation ON background_jobs;
CREATE POLICY background_jobs_tenant_isolation ON background_jobs
    USING (company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN');

DROP POLICY IF EXISTS background_job_executions_tenant_isolation ON background_job_executions;
CREATE POLICY background_job_executions_tenant_isolation ON background_job_executions
    USING (company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN');

-- =============================================================================
-- 2. Platform-Level Job Idempotency & Recurring Job Coordination
-- =============================================================================
CREATE UNIQUE INDEX IF NOT EXISTS uq_background_jobs_platform_idempotency
    ON background_jobs (idempotency_key)
    WHERE company_id IS NULL AND idempotency_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS scheduler_locks (
    lock_name VARCHAR(100) PRIMARY KEY,
    locked_until TIMESTAMPTZ NOT NULL,
    locked_by VARCHAR(100) NOT NULL,
    last_executed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- =============================================================================
-- 3. Super Administrator Background Monitoring Permission
-- =============================================================================
INSERT INTO permissions (id, permission_code, permission_name, description, module_name, permission_scope)
VALUES
    ('00000000-0000-0000-0002-000000000009', 'PLATFORM_BACKGROUND_JOB_VIEW', 'View Platform Background Jobs',
     'Monitor background jobs, outbox events, and operational health across the platform', 'background', 'PLATFORM')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code = 'PLATFORM_BACKGROUND_JOB_VIEW'
WHERE r.role_code = 'SUPER_ADMINISTRATOR'
  AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- =============================================================================
-- 4. Operational Alert Baseline Template (Platform, English, Mandatory)
-- =============================================================================
INSERT INTO notification_templates (
    id, company_id, template_code, notification_type, channel, subject, body, variables,
    language, is_active, is_mandatory, template_version
)
SELECT
    gen_random_uuid(),
    NULL,
    'SYSTEM_OPERATIONAL_ALERT',
    'SYSTEM_OPERATIONAL_ALERT',
    'IN_APP',
    'Operational alert: {{alertType}}',
    'Operational alert ({{alertType}}): {{summary}}.',
    'alertType,summary',
    'en',
    TRUE,
    TRUE,
    1
WHERE NOT EXISTS (
    SELECT 1
    FROM notification_templates
    WHERE company_id IS NULL
      AND template_code = 'SYSTEM_OPERATIONAL_ALERT'
      AND channel = 'IN_APP'
      AND language = 'en'
      AND template_version = 1
);

