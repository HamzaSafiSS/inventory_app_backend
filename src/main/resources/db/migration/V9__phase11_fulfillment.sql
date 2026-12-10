-- Phase 11: Order Fulfillment (Picking, Packing, Dispatch Preparation, Dispatch) Schema
-- Module: fulfillment (fulfillments, picking_tasks, picking_task_items, packing_records, dispatch_records, fulfillment_status_history)
-- Also adds PROCESSING / PARTIALLY_DISPATCHED states and dispatched_quantity tracking to Phase 10 order tables.
-- Enforces tenant-aware composite FKs, NUMERIC(19,4) bounds, append-only history trigger, and FORCE ROW LEVEL SECURITY.

-- =============================================================================
-- 1. Extend SalesOrder Statuses & Item Dispatched Quantity Tracking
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
            'CANCELLED',
            'EXPIRED'
        )
    );

ALTER TABLE sales_order_items
    ADD COLUMN IF NOT EXISTS dispatched_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0;

ALTER TABLE sales_order_items
    DROP CONSTRAINT IF EXISTS chk_order_items_dispatched_bound;

ALTER TABLE sales_order_items
    ADD CONSTRAINT chk_order_items_dispatched_bound CHECK (
        dispatched_quantity >= 0 AND dispatched_quantity <= ordered_quantity
    );

-- =============================================================================
-- 2. Fulfillments & Picking Tasks
-- =============================================================================

CREATE TABLE IF NOT EXISTS fulfillments (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    fulfillment_number VARCHAR(80) NOT NULL,
    sales_order_id UUID NOT NULL,
    warehouse_id UUID NOT NULL,
    reservation_id UUID,
    status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    assigned_to_user_id UUID,
    created_by_user_id UUID,
    ready_for_dispatch_by_user_id UUID,
    ready_for_dispatch_at TIMESTAMPTZ,
    dispatched_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    failure_reason TEXT,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_fulfillments_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_fulfillments_company_order FOREIGN KEY (company_id, sales_order_id) REFERENCES sales_orders (company_id, id),
    CONSTRAINT fk_fulfillments_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_fulfillments_status CHECK (
        status IN (
            'PENDING',
            'PICKING',
            'PICKED',
            'PACKING',
            'PACKED',
            'READY_FOR_DISPATCH',
            'DISPATCHED',
            'FAILED',
            'CANCELLED'
        )
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_fulfillments_company_number
    ON fulfillments (company_id, LOWER(fulfillment_number));

CREATE INDEX IF NOT EXISTS idx_fulfillments_company_order
    ON fulfillments (company_id, sales_order_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_fulfillments_company_wh_status
    ON fulfillments (company_id, warehouse_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS picking_tasks (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    fulfillment_id UUID NOT NULL,
    assigned_to_user_id UUID,
    picking_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    started_by_user_id UUID,
    started_at TIMESTAMPTZ,
    completed_by_user_id UUID,
    completed_at TIMESTAMPTZ,
    verified_by_user_id UUID,
    verified_at TIMESTAMPTZ,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_picking_tasks_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_picking_tasks_company_fulfillment FOREIGN KEY (company_id, fulfillment_id) REFERENCES fulfillments (company_id, id),
    CONSTRAINT chk_picking_tasks_status CHECK (
        picking_status IN ('PENDING', 'IN_PROGRESS', 'COMPLETED', 'PARTIAL_SHORTAGE', 'FAILED', 'CANCELLED')
    )
);

CREATE INDEX IF NOT EXISTS idx_picking_tasks_company_fulfillment
    ON picking_tasks (company_id, fulfillment_id);

CREATE TABLE IF NOT EXISTS picking_task_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    picking_task_id UUID NOT NULL,
    fulfillment_id UUID NOT NULL,
    order_item_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    sku_snapshot VARCHAR(100) NOT NULL,
    bin_location VARCHAR(100),
    requested_quantity NUMERIC(19, 4) NOT NULL,
    picked_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    packed_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    shortage_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    dispatched_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    picking_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    picked_batch_id UUID,
    picked_batch_number VARCHAR(100),
    picked_serials_json TEXT,
    discrepancy_reason TEXT,
    inventory_movement_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_picking_task_items_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_pti_company_task FOREIGN KEY (company_id, picking_task_id) REFERENCES picking_tasks (company_id, id),
    CONSTRAINT fk_pti_company_fulfillment FOREIGN KEY (company_id, fulfillment_id) REFERENCES fulfillments (company_id, id),
    CONSTRAINT fk_pti_company_order_item FOREIGN KEY (company_id, order_item_id) REFERENCES sales_order_items (company_id, id),
    CONSTRAINT fk_pti_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT chk_pti_requested_qty CHECK (requested_quantity > 0),
    CONSTRAINT chk_pti_picked_bound CHECK (picked_quantity >= 0 AND picked_quantity <= requested_quantity),
    CONSTRAINT chk_pti_shortage_bound CHECK (shortage_quantity >= 0 AND picked_quantity + shortage_quantity <= requested_quantity),
    CONSTRAINT chk_pti_packed_bound CHECK (packed_quantity >= 0 AND packed_quantity <= picked_quantity),
    CONSTRAINT chk_pti_dispatched_bound CHECK (dispatched_quantity >= 0 AND dispatched_quantity <= packed_quantity),
    CONSTRAINT chk_pti_status CHECK (picking_status IN ('PENDING', 'PICKED', 'SHORTAGE', 'FAILED', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_picking_task_items_company_fulfillment
    ON picking_task_items (company_id, fulfillment_id);

CREATE INDEX IF NOT EXISTS idx_picking_task_items_company_order_item
    ON picking_task_items (company_id, order_item_id);

-- =============================================================================
-- 3. Packing Records & Dispatch Records
-- =============================================================================

CREATE TABLE IF NOT EXISTS packing_records (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    fulfillment_id UUID NOT NULL,
    package_reference VARCHAR(100) NOT NULL,
    package_description TEXT,
    package_weight NUMERIC(19, 4),
    weight_unit VARCHAR(20),
    packing_status VARCHAR(30) NOT NULL DEFAULT 'PACKED',
    packed_by_user_id UUID,
    verified_by_user_id UUID,
    packed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    discrepancy_notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_packing_records_company_fulfillment FOREIGN KEY (company_id, fulfillment_id) REFERENCES fulfillments (company_id, id),
    CONSTRAINT chk_packing_records_weight CHECK (package_weight IS NULL OR package_weight >= 0),
    CONSTRAINT chk_packing_records_status CHECK (packing_status IN ('PACKING', 'PACKED', 'DISCREPANCY'))
);

CREATE INDEX IF NOT EXISTS idx_packing_records_company_fulfillment
    ON packing_records (company_id, fulfillment_id, packed_at ASC);

CREATE TABLE IF NOT EXISTS dispatch_records (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    fulfillment_id UUID NOT NULL,
    dispatch_number VARCHAR(80) NOT NULL,
    dispatch_status VARCHAR(30) NOT NULL DEFAULT 'DISPATCHED',
    dispatched_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    dispatched_by_user_id UUID,
    total_dispatched_quantity NUMERIC(19, 4) NOT NULL,
    carrier_reference VARCHAR(120),
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_dispatch_records_company_id UNIQUE (company_id, id),
    CONSTRAINT uq_dispatch_records_fulfillment UNIQUE (fulfillment_id),
    CONSTRAINT fk_dispatch_records_company_fulfillment FOREIGN KEY (company_id, fulfillment_id) REFERENCES fulfillments (company_id, id),
    CONSTRAINT chk_dispatch_records_qty CHECK (total_dispatched_quantity > 0),
    CONSTRAINT chk_dispatch_records_status CHECK (dispatch_status IN ('DISPATCHED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_dispatch_records_company_number
    ON dispatch_records (company_id, LOWER(dispatch_number));

-- =============================================================================
-- 4. Append-Only Fulfillment Status History
-- =============================================================================

CREATE TABLE IF NOT EXISTS fulfillment_status_history (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    fulfillment_id UUID NOT NULL,
    from_status VARCHAR(30),
    to_status VARCHAR(30) NOT NULL,
    reason TEXT,
    actor_user_id UUID,
    actor_type VARCHAR(30) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT fk_fulfillment_history_company_fulfillment FOREIGN KEY (company_id, fulfillment_id) REFERENCES fulfillments (company_id, id)
);

CREATE INDEX IF NOT EXISTS idx_fulfillment_history_company_fulfillment
    ON fulfillment_status_history (company_id, fulfillment_id, occurred_at ASC);

DROP TRIGGER IF EXISTS trg_fulfillment_status_history_immutable ON fulfillment_status_history;
CREATE TRIGGER trg_fulfillment_status_history_immutable
    BEFORE UPDATE OR DELETE ON fulfillment_status_history
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 5. PostgreSQL Row-Level Security (FORCE ROW LEVEL SECURITY on all Phase 11 tables)
-- =============================================================================

ALTER TABLE fulfillments ENABLE ROW LEVEL SECURITY;
ALTER TABLE fulfillments FORCE ROW LEVEL SECURITY;
CREATE POLICY fulfillments_tenant_isolation ON fulfillments
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE picking_tasks ENABLE ROW LEVEL SECURITY;
ALTER TABLE picking_tasks FORCE ROW LEVEL SECURITY;
CREATE POLICY picking_tasks_tenant_isolation ON picking_tasks
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE picking_task_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE picking_task_items FORCE ROW LEVEL SECURITY;
CREATE POLICY picking_task_items_tenant_isolation ON picking_task_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE packing_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE packing_records FORCE ROW LEVEL SECURITY;
CREATE POLICY packing_records_tenant_isolation ON packing_records
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE dispatch_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE dispatch_records FORCE ROW LEVEL SECURITY;
CREATE POLICY dispatch_records_tenant_isolation ON dispatch_records
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE fulfillment_status_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE fulfillment_status_history FORCE ROW LEVEL SECURITY;
CREATE POLICY fulfillment_status_history_tenant_isolation ON fulfillment_status_history
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

