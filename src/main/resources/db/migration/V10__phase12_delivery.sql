-- Phase 12: Delivery & Shipment Management Schema
-- Module: delivery (deliveries, delivery_assignments, delivery_attempts, proof_of_deliveries, delivery_status_history)
-- Also adds DELIVERED status and delivered_quantity tracking to Phase 10 order tables.
-- Enforces tenant-aware composite FKs, unique active delivery per fulfillment, append-only history trigger, and FORCE ROW LEVEL SECURITY.

-- =============================================================================
-- 1. Extend SalesOrder Statuses & Item Delivered Quantity Tracking
-- =============================================================================

ALTER TABLE sales_orders
    DROP CONSTRAINT IF EXISTS chk_sales_orders_status;

ALTER TABLE sales_orders
    ADD CONSTRAINT chk_sales_orders_status CHECK (
        status IN (
            'DRAFT',
            'PENDING_CONFIRMATION',
            'CONFIRMED',
            'PROCESSING',
            'PARTIALLY_DISPATCHED',
            'DISPATCHED',
            'DELIVERED',
            'CANCELLED',
            'EXPIRED'
        )
    );

ALTER TABLE sales_order_items
    ADD COLUMN IF NOT EXISTS delivered_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0;

ALTER TABLE sales_order_items
    DROP CONSTRAINT IF EXISTS chk_order_items_delivered_bound;

ALTER TABLE sales_order_items
    ADD CONSTRAINT chk_order_items_delivered_bound CHECK (
        delivered_quantity >= 0 AND delivered_quantity <= dispatched_quantity
    );

-- =============================================================================
-- 2. Deliveries & Shipments
-- =============================================================================

CREATE TABLE IF NOT EXISTS deliveries (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    delivery_number VARCHAR(80) NOT NULL,
    tracking_number VARCHAR(80) NOT NULL,
    sales_order_id UUID NOT NULL,
    fulfillment_id UUID NOT NULL,
    warehouse_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    customer_name_snapshot VARCHAR(200) NOT NULL,
    customer_phone_snapshot VARCHAR(50),
    delivery_address_snapshot TEXT,
    delivery_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    assigned_personnel_membership_id UUID,
    scheduled_at TIMESTAMPTZ,
    started_at TIMESTAMPTZ,
    delivered_at TIMESTAMPTZ,
    failed_at TIMESTAMPTZ,
    failure_reason TEXT,
    notes TEXT,
    created_by_user_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_deliveries_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_deliveries_company_order FOREIGN KEY (company_id, sales_order_id) REFERENCES sales_orders (company_id, id),
    CONSTRAINT fk_deliveries_company_fulfillment FOREIGN KEY (company_id, fulfillment_id) REFERENCES fulfillments (company_id, id),
    CONSTRAINT fk_deliveries_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_deliveries_company_customer FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CONSTRAINT fk_deliveries_company_personnel FOREIGN KEY (company_id, assigned_personnel_membership_id) REFERENCES memberships (company_id, id),
    CONSTRAINT chk_deliveries_status CHECK (
        delivery_status IN (
            'PENDING',
            'ASSIGNED',
            'READY_FOR_DELIVERY',
            'IN_TRANSIT',
            'OUT_FOR_DELIVERY',
            'ATTEMPTED',
            'DELIVERED',
            'FAILED',
            'RETURNED_TO_SENDER'
        )
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_deliveries_company_number
    ON deliveries (company_id, LOWER(delivery_number));

CREATE UNIQUE INDEX IF NOT EXISTS uq_deliveries_company_tracking
    ON deliveries (company_id, LOWER(tracking_number));

CREATE UNIQUE INDEX IF NOT EXISTS uq_deliveries_active_fulfillment
    ON deliveries (company_id, fulfillment_id)
    WHERE delivery_status NOT IN ('FAILED', 'RETURNED_TO_SENDER');

CREATE INDEX IF NOT EXISTS idx_deliveries_company_order
    ON deliveries (company_id, sales_order_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_deliveries_company_personnel_status
    ON deliveries (company_id, assigned_personnel_membership_id, delivery_status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_deliveries_company_warehouse_status
    ON deliveries (company_id, warehouse_id, delivery_status, created_at DESC);

-- =============================================================================
-- 3. Delivery Assignments & Reassignment History
-- =============================================================================

CREATE TABLE IF NOT EXISTS delivery_assignments (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    delivery_id UUID NOT NULL,
    delivery_personnel_membership_id UUID NOT NULL,
    assignment_status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    assigned_by_user_id UUID,
    assigned_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ended_at TIMESTAMPTZ,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_delivery_assignments_company_delivery FOREIGN KEY (company_id, delivery_id) REFERENCES deliveries (company_id, id),
    CONSTRAINT fk_delivery_assignments_company_membership FOREIGN KEY (company_id, delivery_personnel_membership_id) REFERENCES memberships (company_id, id),
    CONSTRAINT chk_delivery_assignments_status CHECK (
        assignment_status IN ('ACTIVE', 'REASSIGNED', 'CANCELLED', 'COMPLETED')
    )
);

CREATE INDEX IF NOT EXISTS idx_delivery_assignments_company_delivery
    ON delivery_assignments (company_id, delivery_id, assigned_at ASC);

CREATE INDEX IF NOT EXISTS idx_delivery_assignments_company_personnel
    ON delivery_assignments (company_id, delivery_personnel_membership_id, assignment_status);

-- =============================================================================
-- 4. Delivery Attempts
-- =============================================================================

CREATE TABLE IF NOT EXISTS delivery_attempts (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    delivery_id UUID NOT NULL,
    attempt_number INTEGER NOT NULL,
    attempt_status VARCHAR(30) NOT NULL,
    attempted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    personnel_membership_id UUID,
    failure_reason TEXT,
    notes TEXT,
    next_attempt_at TIMESTAMPTZ,
    recorded_by_user_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_delivery_attempts_number UNIQUE (company_id, delivery_id, attempt_number),
    CONSTRAINT fk_delivery_attempts_company_delivery FOREIGN KEY (company_id, delivery_id) REFERENCES deliveries (company_id, id),
    CONSTRAINT fk_delivery_attempts_company_membership FOREIGN KEY (company_id, personnel_membership_id) REFERENCES memberships (company_id, id),
    CONSTRAINT chk_delivery_attempts_number CHECK (attempt_number > 0),
    CONSTRAINT chk_delivery_attempts_status CHECK (
        attempt_status IN ('SUCCEEDED', 'FAILED', 'CUSTOMER_UNAVAILABLE', 'ADDRESS_NOT_FOUND', 'REFUSED', 'RESCHEDULED')
    )
);

CREATE INDEX IF NOT EXISTS idx_delivery_attempts_company_delivery
    ON delivery_attempts (company_id, delivery_id, attempt_number ASC);

-- =============================================================================
-- 5. Proof of Delivery
-- =============================================================================

CREATE TABLE IF NOT EXISTS proof_of_deliveries (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    delivery_id UUID NOT NULL,
    received_by_name VARCHAR(200) NOT NULL,
    signature_reference VARCHAR(255),
    photo_reference VARCHAR(255),
    confirmation_notes TEXT,
    confirmed_by_user_id UUID,
    confirmed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_pod_delivery UNIQUE (delivery_id),
    CONSTRAINT fk_pod_company_delivery FOREIGN KEY (company_id, delivery_id) REFERENCES deliveries (company_id, id)
);

-- =============================================================================
-- 6. Append-Only Delivery Status History
-- =============================================================================

CREATE TABLE IF NOT EXISTS delivery_status_history (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    delivery_id UUID NOT NULL,
    from_status VARCHAR(30),
    to_status VARCHAR(30) NOT NULL,
    reason TEXT,
    notes TEXT,
    actor_user_id UUID,
    actor_type VARCHAR(30) NOT NULL,
    personnel_membership_id UUID,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT fk_delivery_history_company_delivery FOREIGN KEY (company_id, delivery_id) REFERENCES deliveries (company_id, id)
);

CREATE INDEX IF NOT EXISTS idx_delivery_history_company_delivery
    ON delivery_status_history (company_id, delivery_id, occurred_at ASC);

DROP TRIGGER IF EXISTS trg_delivery_status_history_immutable ON delivery_status_history;
CREATE TRIGGER trg_delivery_status_history_immutable
    BEFORE UPDATE OR DELETE ON delivery_status_history
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 7. PostgreSQL Row-Level Security (FORCE ROW LEVEL SECURITY on all Phase 12 tables)
-- =============================================================================

ALTER TABLE deliveries ENABLE ROW LEVEL SECURITY;
ALTER TABLE deliveries FORCE ROW LEVEL SECURITY;
CREATE POLICY deliveries_tenant_isolation ON deliveries
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE delivery_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE delivery_assignments FORCE ROW LEVEL SECURITY;
CREATE POLICY delivery_assignments_tenant_isolation ON delivery_assignments
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE delivery_attempts ENABLE ROW LEVEL SECURITY;
ALTER TABLE delivery_attempts FORCE ROW LEVEL SECURITY;
CREATE POLICY delivery_attempts_tenant_isolation ON delivery_attempts
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE proof_of_deliveries ENABLE ROW LEVEL SECURITY;
ALTER TABLE proof_of_deliveries FORCE ROW LEVEL SECURITY;
CREATE POLICY proof_of_deliveries_tenant_isolation ON proof_of_deliveries
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE delivery_status_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE delivery_status_history FORCE ROW LEVEL SECURITY;
CREATE POLICY delivery_status_history_tenant_isolation ON delivery_status_history
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

