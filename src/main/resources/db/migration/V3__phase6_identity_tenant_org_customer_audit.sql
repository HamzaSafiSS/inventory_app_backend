-- Phase 6: Authentication, Authorization, Tenant Membership, Organization Scope,
-- Customer Portal Isolation, and Immutable Audit Schema

CREATE OR REPLACE FUNCTION app_current_user_id()
RETURNS UUID
LANGUAGE sql
STABLE
AS $$
    SELECT NULLIF(current_setting('app.current_user_id', true), '')::uuid;
$$;

CREATE OR REPLACE FUNCTION app_current_customer_account_id()
RETURNS UUID
LANGUAGE sql
STABLE
AS $$
    SELECT NULLIF(current_setting('app.current_customer_account_id', true), '')::uuid;
$$;

CREATE OR REPLACE FUNCTION app_current_rls_scope()
RETURNS VARCHAR
LANGUAGE sql
STABLE
AS $$
    SELECT NULLIF(current_setting('app.rls_scope', true), '');
$$;

-- 1. Global Internal Users
CREATE TABLE IF NOT EXISTS users (
    id UUID PRIMARY KEY,
    full_name VARCHAR(150) NOT NULL,
    email VARCHAR(255) NOT NULL,
    phone_number VARCHAR(32),
    password_hash VARCHAR(255),
    account_status VARCHAR(30) NOT NULL,
    is_email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    is_phone_verified BOOLEAN NOT NULL DEFAULT FALSE,
    failed_login_attempts INTEGER NOT NULL DEFAULT 0,
    locked_until TIMESTAMPTZ,
    last_login_at TIMESTAMPTZ,
    password_changed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_users_account_status CHECK (account_status IN ('PENDING_ACTIVATION', 'ACTIVE', 'DISABLED', 'SUSPENDED')),
    CONSTRAINT chk_users_failed_login_attempts CHECK (failed_login_attempts >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_users_email_lower ON users (LOWER(email));

-- 2. Tenant Companies
CREATE TABLE IF NOT EXISTS companies (
    id UUID PRIMARY KEY,
    company_code VARCHAR(50) NOT NULL,
    company_name VARCHAR(200) NOT NULL,
    legal_name VARCHAR(200),
    business_registration_number VARCHAR(100),
    tax_identification_number VARCHAR(100),
    email VARCHAR(255),
    phone_number VARCHAR(32),
    address TEXT,
    default_currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    default_language VARCHAR(10) NOT NULL DEFAULT 'en',
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_companies_code UNIQUE (company_code),
    CONSTRAINT chk_companies_status CHECK (status IN ('ACTIVE', 'SUSPENDED', 'INACTIVE'))
);

-- 3. Global Permission Definitions
CREATE TABLE IF NOT EXISTS permissions (
    id UUID PRIMARY KEY,
    permission_code VARCHAR(100) NOT NULL,
    permission_name VARCHAR(150) NOT NULL,
    description TEXT,
    module_name VARCHAR(60) NOT NULL,
    permission_scope VARCHAR(30) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_permissions_code UNIQUE (permission_code),
    CONSTRAINT chk_permissions_scope CHECK (permission_scope IN ('PLATFORM', 'COMPANY'))
);

-- 4. Roles (platform, system-defined company templates, custom company roles, customer portal)
CREATE TABLE IF NOT EXISTS roles (
    id UUID PRIMARY KEY,
    company_id UUID REFERENCES companies (id),
    role_code VARCHAR(80) NOT NULL,
    role_name VARCHAR(120) NOT NULL,
    description TEXT,
    role_scope VARCHAR(30) NOT NULL,
    is_system_defined BOOLEAN NOT NULL DEFAULT FALSE,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_roles_scope CHECK (role_scope IN ('PLATFORM', 'COMPANY', 'CUSTOMER_PORTAL')),
    CONSTRAINT chk_roles_status CHECK (status IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT chk_roles_system_scope CHECK (
        (company_id IS NULL AND is_system_defined = TRUE)
        OR (company_id IS NOT NULL AND role_scope = 'COMPANY' AND is_system_defined = FALSE)
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_roles_system_code
    ON roles (role_code) WHERE company_id IS NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_roles_company_code
    ON roles (company_id, role_code) WHERE company_id IS NOT NULL;

-- 5. Role-Permission Mapping
CREATE TABLE IF NOT EXISTS role_permissions (
    id UUID PRIMARY KEY,
    role_id UUID NOT NULL REFERENCES roles (id) ON DELETE CASCADE,
    permission_id UUID NOT NULL REFERENCES permissions (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_role_permissions_pair UNIQUE (role_id, permission_id)
);

-- 6. Platform-Level Role Assignments (Super Administrator isolated from ordinary company memberships)
CREATE TABLE IF NOT EXISTS platform_role_assignments (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users (id),
    role_id UUID NOT NULL REFERENCES roles (id),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    assigned_by_user_id UUID REFERENCES users (id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_platform_role_assignments_user_role UNIQUE (user_id, role_id),
    CONSTRAINT chk_platform_role_assignments_status CHECK (status IN ('ACTIVE', 'REVOKED'))
);

-- 7. User-to-Company Memberships
CREATE TABLE IF NOT EXISTS memberships (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    user_id UUID NOT NULL REFERENCES users (id),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    joined_at TIMESTAMPTZ,
    invited_by_user_id UUID REFERENCES users (id),
    deactivated_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_memberships_user_company UNIQUE (user_id, company_id),
    CONSTRAINT uq_memberships_company_id UNIQUE (company_id, id),
    CONSTRAINT chk_memberships_status CHECK (status IN ('INVITED', 'ACTIVE', 'INACTIVE', 'SUSPENDED'))
);

CREATE INDEX IF NOT EXISTS idx_memberships_company_status ON memberships (company_id, status);

-- 8. Membership-Role Assignments (Tenant-aware FK to memberships)
CREATE TABLE IF NOT EXISTS membership_roles (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL,
    membership_id UUID NOT NULL,
    role_id UUID NOT NULL REFERENCES roles (id),
    assigned_by_user_id UUID REFERENCES users (id),
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_membership_roles_membership
        FOREIGN KEY (company_id, membership_id) REFERENCES memberships (company_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_membership_roles_pair UNIQUE (membership_id, role_id)
);

CREATE INDEX IF NOT EXISTS idx_membership_roles_company_membership ON membership_roles (company_id, membership_id);

-- 9. Organization: Branches
CREATE TABLE IF NOT EXISTS branches (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    branch_code VARCHAR(50) NOT NULL,
    branch_name VARCHAR(150) NOT NULL,
    address TEXT,
    phone_number VARCHAR(32),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_branches_company_code UNIQUE (company_id, branch_code),
    CONSTRAINT uq_branches_company_id UNIQUE (company_id, id),
    CONSTRAINT chk_branches_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

-- 10. Organization: Warehouses (every warehouse belongs to exactly one branch in the same company)
CREATE TABLE IF NOT EXISTS warehouses (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL,
    branch_id UUID NOT NULL,
    warehouse_code VARCHAR(50) NOT NULL,
    warehouse_name VARCHAR(150) NOT NULL,
    address TEXT,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_warehouses_company_branch
        FOREIGN KEY (company_id, branch_id) REFERENCES branches (company_id, id),
    CONSTRAINT uq_warehouses_company_code UNIQUE (company_id, warehouse_code),
    CONSTRAINT uq_warehouses_company_id UNIQUE (company_id, id),
    CONSTRAINT uq_warehouses_company_branch_id UNIQUE (company_id, branch_id, id),
    CONSTRAINT chk_warehouses_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE INDEX IF NOT EXISTS idx_warehouses_company_branch ON warehouses (company_id, branch_id);

-- 11. Organization: Membership Location Scope Assignments
CREATE TABLE IF NOT EXISTS location_assignments (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL,
    membership_id UUID NOT NULL,
    branch_id UUID,
    warehouse_id UUID,
    assignment_type VARCHAR(30) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_location_assignments_membership
        FOREIGN KEY (company_id, membership_id) REFERENCES memberships (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_location_assignments_branch
        FOREIGN KEY (company_id, branch_id) REFERENCES branches (company_id, id),
    CONSTRAINT fk_location_assignments_warehouse
        FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_location_assignments_branch_warehouse
        FOREIGN KEY (company_id, branch_id, warehouse_id) REFERENCES warehouses (company_id, branch_id, id),
    CONSTRAINT chk_location_assignment_type CHECK (
        (assignment_type = 'BRANCH' AND branch_id IS NOT NULL AND warehouse_id IS NULL)
        OR (assignment_type = 'WAREHOUSE' AND warehouse_id IS NOT NULL)
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_location_assignments_branch
    ON location_assignments (membership_id, branch_id)
    WHERE assignment_type = 'BRANCH';

CREATE UNIQUE INDEX IF NOT EXISTS uq_location_assignments_warehouse
    ON location_assignments (membership_id, warehouse_id)
    WHERE assignment_type = 'WAREHOUSE';

CREATE INDEX IF NOT EXISTS idx_location_assignments_company_membership
    ON location_assignments (company_id, membership_id);

-- 12. Company Customers (tenant-owned)
CREATE TABLE IF NOT EXISTS customers (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    customer_type VARCHAR(30) NOT NULL DEFAULT 'INDIVIDUAL',
    customer_name VARCHAR(200) NOT NULL,
    email VARCHAR(255),
    phone_number VARCHAR(32),
    tax_identification_number VARCHAR(100),
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_customers_company_id UNIQUE (company_id, id),
    CONSTRAINT chk_customers_type CHECK (customer_type IN ('INDIVIDUAL', 'BUSINESS')),
    CONSTRAINT chk_customers_status CHECK (status IN ('ACTIVE', 'INACTIVE', 'SUSPENDED'))
);

CREATE INDEX IF NOT EXISTS idx_customers_company_email ON customers (company_id, LOWER(email));

-- 13. Customer Portal Accounts (isolated from internal users & memberships)
CREATE TABLE IF NOT EXISTS customer_accounts (
    id UUID PRIMARY KEY,
    full_name VARCHAR(150) NOT NULL,
    email VARCHAR(255) NOT NULL,
    phone_number VARCHAR(32),
    password_hash VARCHAR(255) NOT NULL,
    account_status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    is_email_verified BOOLEAN NOT NULL DEFAULT FALSE,
    is_phone_verified BOOLEAN NOT NULL DEFAULT FALSE,
    failed_login_attempts INTEGER NOT NULL DEFAULT 0,
    locked_until TIMESTAMPTZ,
    last_login_at TIMESTAMPTZ,
    password_changed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_customer_accounts_status CHECK (account_status IN ('PENDING_ACTIVATION', 'ACTIVE', 'DISABLED', 'SUSPENDED')),
    CONSTRAINT chk_customer_accounts_failed_attempts CHECK (failed_login_attempts >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_customer_accounts_email_lower ON customer_accounts (LOWER(email));

-- 14. Customer Account Links (connects portal identity to company-specific customer)
CREATE TABLE IF NOT EXISTS customer_account_links (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL,
    customer_account_id UUID NOT NULL REFERENCES customer_accounts (id) ON DELETE CASCADE,
    customer_id UUID NOT NULL,
    linked_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    link_status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_customer_account_links_customer
        FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CONSTRAINT uq_customer_account_links_account_customer UNIQUE (customer_account_id, customer_id),
    CONSTRAINT chk_customer_account_links_status CHECK (link_status IN ('ACTIVE', 'SUSPENDED', 'REVOKED'))
);

CREATE INDEX IF NOT EXISTS idx_customer_account_links_account_status
    ON customer_account_links (customer_account_id, link_status);

-- 15. Refresh Sessions (rotating, SHA-256 hashed tokens, reuse detection)
CREATE TABLE IF NOT EXISTS refresh_sessions (
    id UUID PRIMARY KEY,
    principal_type VARCHAR(30) NOT NULL,
    principal_id UUID NOT NULL,
    family_id UUID NOT NULL,
    parent_session_id UUID,
    replaced_by_session_id UUID,
    token_hash VARCHAR(64) NOT NULL,
    active_company_id UUID REFERENCES companies (id),
    status VARCHAR(30) NOT NULL,
    revocation_reason VARCHAR(80),
    expires_at TIMESTAMPTZ NOT NULL,
    last_used_at TIMESTAMPTZ,
    rotated_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    ip_address VARCHAR(64),
    user_agent VARCHAR(512),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_refresh_sessions_token_hash UNIQUE (token_hash),
    CONSTRAINT chk_refresh_sessions_principal_type CHECK (principal_type IN ('INTERNAL_USER', 'SUPER_ADMIN', 'CUSTOMER_PORTAL')),
    CONSTRAINT chk_refresh_sessions_status CHECK (status IN ('ACTIVE', 'ROTATED', 'REVOKED', 'EXPIRED'))
);

CREATE INDEX IF NOT EXISTS idx_refresh_sessions_principal_status
    ON refresh_sessions (principal_type, principal_id, status);
CREATE INDEX IF NOT EXISTS idx_refresh_sessions_family
    ON refresh_sessions (family_id);
CREATE INDEX IF NOT EXISTS idx_refresh_sessions_expires
    ON refresh_sessions (expires_at);

-- 16. Password Reset Tokens (SHA-256 hashed, single-use, time-limited)
CREATE TABLE IF NOT EXISTS password_reset_tokens (
    id UUID PRIMARY KEY,
    principal_type VARCHAR(30) NOT NULL,
    principal_id UUID NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    requested_ip VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_password_reset_tokens_hash UNIQUE (token_hash),
    CONSTRAINT chk_password_reset_principal_type CHECK (principal_type IN ('INTERNAL_USER', 'CUSTOMER_PORTAL'))
);

CREATE INDEX IF NOT EXISTS idx_password_reset_principal
    ON password_reset_tokens (principal_type, principal_id);

-- 17. Account Activation Tokens (SHA-256 hashed, single-use, time-limited)
CREATE TABLE IF NOT EXISTS account_activation_tokens (
    id UUID PRIMARY KEY,
    principal_type VARCHAR(30) NOT NULL,
    principal_id UUID NOT NULL,
    token_hash VARCHAR(64) NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    used_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_account_activation_tokens_hash UNIQUE (token_hash),
    CONSTRAINT chk_account_activation_principal_type CHECK (principal_type IN ('INTERNAL_USER', 'CUSTOMER_PORTAL'))
);

CREATE INDEX IF NOT EXISTS idx_account_activation_principal
    ON account_activation_tokens (principal_type, principal_id);

-- 18. Employee Invitations & Intended Roles / Location Scopes
CREATE TABLE IF NOT EXISTS employee_invitations (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    invited_email VARCHAR(255) NOT NULL,
    invited_full_name VARCHAR(150),
    invited_by_user_id UUID NOT NULL REFERENCES users (id),
    target_user_id UUID REFERENCES users (id),
    token_hash VARCHAR(64) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    expires_at TIMESTAMPTZ NOT NULL,
    accepted_at TIMESTAMPTZ,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_employee_invitations_hash UNIQUE (token_hash),
    CONSTRAINT uq_employee_invitations_company_id UNIQUE (company_id, id),
    CONSTRAINT chk_employee_invitations_status CHECK (status IN ('PENDING', 'ACCEPTED', 'REVOKED', 'EXPIRED'))
);

CREATE INDEX IF NOT EXISTS idx_employee_invitations_company_email
    ON employee_invitations (company_id, LOWER(invited_email), status);

CREATE TABLE IF NOT EXISTS employee_invitation_roles (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL,
    invitation_id UUID NOT NULL,
    role_id UUID NOT NULL REFERENCES roles (id),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_emp_inv_roles_invitation
        FOREIGN KEY (company_id, invitation_id) REFERENCES employee_invitations (company_id, id) ON DELETE CASCADE,
    CONSTRAINT uq_emp_inv_roles_pair UNIQUE (invitation_id, role_id)
);

CREATE TABLE IF NOT EXISTS employee_invitation_locations (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL,
    invitation_id UUID NOT NULL,
    branch_id UUID,
    warehouse_id UUID,
    assignment_type VARCHAR(30) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_emp_inv_locs_invitation
        FOREIGN KEY (company_id, invitation_id) REFERENCES employee_invitations (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_emp_inv_locs_branch
        FOREIGN KEY (company_id, branch_id) REFERENCES branches (company_id, id),
    CONSTRAINT fk_emp_inv_locs_warehouse
        FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_emp_inv_locs_type CHECK (
        (assignment_type = 'BRANCH' AND branch_id IS NOT NULL AND warehouse_id IS NULL)
        OR (assignment_type = 'WAREHOUSE' AND warehouse_id IS NOT NULL)
    )
);

-- 19. Authentication Rate-Limit Windows
CREATE TABLE IF NOT EXISTS auth_rate_limits (
    id UUID PRIMARY KEY,
    rate_key VARCHAR(200) NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    window_started_at TIMESTAMPTZ NOT NULL,
    blocked_until TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_auth_rate_limits_key UNIQUE (rate_key),
    CONSTRAINT chk_auth_rate_limits_attempts CHECK (attempt_count >= 0)
);

-- 20. Explicit Justified Super Admin Company Support Grants
CREATE TABLE IF NOT EXISTS super_admin_support_grants (
    id UUID PRIMARY KEY,
    super_admin_user_id UUID NOT NULL REFERENCES users (id),
    company_id UUID NOT NULL REFERENCES companies (id),
    justification TEXT NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    granted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    revoked_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT chk_support_grants_status CHECK (status IN ('ACTIVE', 'REVOKED', 'EXPIRED'))
);

CREATE INDEX IF NOT EXISTS idx_support_grants_admin_company
    ON super_admin_support_grants (super_admin_user_id, company_id, status, expires_at);

-- 21. Immutable Security & Business Audit Events (AppendOnlyEntity)
CREATE TABLE IF NOT EXISTS audit_events (
    id UUID PRIMARY KEY,
    company_id UUID,
    actor_user_id UUID,
    actor_type VARCHAR(30) NOT NULL,
    action VARCHAR(100) NOT NULL,
    entity_type VARCHAR(100) NOT NULL,
    entity_id UUID,
    old_values TEXT,
    new_values TEXT,
    ip_address VARCHAR(64),
    correlation_id VARCHAR(64),
    outcome VARCHAR(30) NOT NULL,
    reason TEXT,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT chk_audit_events_actor_type CHECK (actor_type IN ('INTERNAL_USER', 'SUPER_ADMIN', 'CUSTOMER_PORTAL', 'SYSTEM', 'ANONYMOUS')),
    CONSTRAINT chk_audit_events_outcome CHECK (outcome IN ('SUCCESS', 'DENIED', 'FAILURE'))
);

CREATE INDEX IF NOT EXISTS idx_audit_events_company_occurred
    ON audit_events (company_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_events_actor_occurred
    ON audit_events (actor_user_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_audit_events_action_occurred
    ON audit_events (action, occurred_at DESC);

DROP TRIGGER IF EXISTS trg_audit_events_immutable ON audit_events;
CREATE TRIGGER trg_audit_events_immutable
    BEFORE UPDATE OR DELETE ON audit_events
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =========================================================================
-- PostgreSQL Row-Level Security (Defense in Depth)
-- FORCE ROW LEVEL SECURITY ensures even the table owner (inventory_app)
-- cannot bypass tenant policies.
-- =========================================================================

ALTER TABLE roles ENABLE ROW LEVEL SECURITY;
ALTER TABLE roles FORCE ROW LEVEL SECURITY;
CREATE POLICY roles_tenant_isolation ON roles
    USING (
        company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        (company_id IS NULL AND app_current_rls_scope() = 'PLATFORM_ADMIN')
        OR company_id = app_current_company_id()
    );

ALTER TABLE memberships ENABLE ROW LEVEL SECURITY;
ALTER TABLE memberships FORCE ROW LEVEL SECURITY;
CREATE POLICY memberships_tenant_isolation ON memberships
    USING (
        company_id = app_current_company_id()
        OR user_id = app_current_user_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE membership_roles ENABLE ROW LEVEL SECURITY;
ALTER TABLE membership_roles FORCE ROW LEVEL SECURITY;
CREATE POLICY membership_roles_tenant_isolation ON membership_roles
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'AUTH_MEMBERSHIP_DISCOVERY')
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE branches ENABLE ROW LEVEL SECURITY;
ALTER TABLE branches FORCE ROW LEVEL SECURITY;
CREATE POLICY branches_tenant_isolation ON branches
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE warehouses ENABLE ROW LEVEL SECURITY;
ALTER TABLE warehouses FORCE ROW LEVEL SECURITY;
CREATE POLICY warehouses_tenant_isolation ON warehouses
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE location_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE location_assignments FORCE ROW LEVEL SECURITY;
CREATE POLICY location_assignments_tenant_isolation ON location_assignments
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'AUTH_MEMBERSHIP_DISCOVERY')
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE customers ENABLE ROW LEVEL SECURITY;
ALTER TABLE customers FORCE ROW LEVEL SECURITY;
CREATE POLICY customers_tenant_isolation ON customers
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'CUSTOMER_PORTAL')
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE customer_account_links ENABLE ROW LEVEL SECURITY;
ALTER TABLE customer_account_links FORCE ROW LEVEL SECURITY;
CREATE POLICY customer_account_links_isolation ON customer_account_links
    USING (
        company_id = app_current_company_id()
        OR customer_account_id = app_current_customer_account_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE employee_invitations ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_invitations FORCE ROW LEVEL SECURITY;
CREATE POLICY employee_invitations_tenant_isolation ON employee_invitations
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'INVITATION_ACCEPT')
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'INVITATION_ACCEPT')
    );

ALTER TABLE employee_invitation_roles ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_invitation_roles FORCE ROW LEVEL SECURITY;
CREATE POLICY employee_invitation_roles_tenant_isolation ON employee_invitation_roles
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'INVITATION_ACCEPT')
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE employee_invitation_locations ENABLE ROW LEVEL SECURITY;
ALTER TABLE employee_invitation_locations FORCE ROW LEVEL SECURITY;
CREATE POLICY employee_invitation_locations_tenant_isolation ON employee_invitation_locations
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'INVITATION_ACCEPT')
    )
    WITH CHECK (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );

ALTER TABLE audit_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit_events FORCE ROW LEVEL SECURITY;
CREATE POLICY audit_events_select_isolation ON audit_events
    FOR SELECT
    USING (
        company_id = app_current_company_id()
        OR app_current_rls_scope() = 'PLATFORM_ADMIN'
    );
CREATE POLICY audit_events_insert_policy ON audit_events
    FOR INSERT
    WITH CHECK (
        company_id IS NULL
        OR company_id = app_current_company_id()
        OR app_current_rls_scope() IN ('PLATFORM_ADMIN', 'AUTH_FLOW', 'INVITATION_ACCEPT', 'CUSTOMER_PORTAL')
    );

