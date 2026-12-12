-- Phase 13: Returns and Refund Management Schema
-- Module: returns (return_requests, return_items, return_inspections, refunds, refund_items)
-- Also adds returned_quantity tracking to Phase 10 order items and the RETURN_RECEIPT
-- inventory movement type used when resaleable returned goods are restocked.
-- Enforces tenant-aware composite FKs, quantity and amount bounds, append-only inspection
-- records, and FORCE ROW LEVEL SECURITY on every Phase 13 table.

-- =============================================================================
-- 1. Extend SalesOrder Item Returned Quantity Tracking
-- =============================================================================

ALTER TABLE sales_order_items
    ADD COLUMN IF NOT EXISTS returned_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0;

ALTER TABLE sales_order_items
    DROP CONSTRAINT IF EXISTS chk_order_items_returned_bound;

ALTER TABLE sales_order_items
    ADD CONSTRAINT chk_order_items_returned_bound CHECK (
        returned_quantity >= 0 AND returned_quantity <= dispatched_quantity
    );

-- =============================================================================
-- 2. Extend Inventory Movement Types with Return Receipt
-- =============================================================================

ALTER TABLE inventory_movements
    DROP CONSTRAINT IF EXISTS chk_inv_movements_type;

ALTER TABLE inventory_movements
    ADD CONSTRAINT chk_inv_movements_type CHECK (
        movement_type IN (
            'RECEIPT',
            'DISPATCH',
            'RESERVATION',
            'RESERVATION_RELEASE',
            'ADJUSTMENT_INCREASE',
            'ADJUSTMENT_DECREASE',
            'MARK_DAMAGED',
            'MARK_QUARANTINED',
            'RESTORE_AVAILABLE',
            'COUNT_VARIANCE_IN',
            'COUNT_VARIANCE_OUT',
            'TRANSFER_OUT',
            'TRANSFER_IN',
            'TRANSFER_LOSS',
            'RETURN_RECEIPT'
        )
    );

-- =============================================================================
-- 3. Return Requests
-- =============================================================================

CREATE TABLE IF NOT EXISTS return_requests (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    sales_order_id UUID NOT NULL,
    customer_id UUID NOT NULL,
    return_number VARCHAR(80) NOT NULL,
    order_number_snapshot VARCHAR(80) NOT NULL,
    customer_name_snapshot VARCHAR(200) NOT NULL,
    return_reason TEXT NOT NULL,
    return_status VARCHAR(30) NOT NULL DEFAULT 'REQUESTED',
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    requested_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    requested_by UUID,
    approved_by_user_id UUID,
    approved_at TIMESTAMPTZ,
    rejected_by_user_id UUID,
    rejected_at TIMESTAMPTZ,
    rejection_reason TEXT,
    completed_at TIMESTAMPTZ,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_return_requests_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_return_requests_company_order FOREIGN KEY (company_id, sales_order_id) REFERENCES sales_orders (company_id, id),
    CONSTRAINT fk_return_requests_company_customer FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CONSTRAINT chk_return_requests_status CHECK (
        return_status IN ('REQUESTED', 'APPROVED', 'REJECTED', 'RECEIVED', 'INSPECTED', 'COMPLETED')
    ),
    CONSTRAINT chk_return_requests_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_return_requests_company_number
    ON return_requests (company_id, LOWER(return_number));

CREATE INDEX IF NOT EXISTS idx_return_requests_company_order
    ON return_requests (company_id, sales_order_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_return_requests_company_status
    ON return_requests (company_id, return_status, created_at DESC);

-- =============================================================================
-- 4. Return Items
-- =============================================================================

CREATE TABLE IF NOT EXISTS return_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    return_request_id UUID NOT NULL,
    sales_order_item_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    receiving_warehouse_id UUID NOT NULL,
    sku_snapshot VARCHAR(100) NOT NULL,
    product_name_snapshot VARCHAR(255) NOT NULL,
    variant_name_snapshot VARCHAR(255) NOT NULL,
    requested_quantity NUMERIC(19, 4) NOT NULL,
    approved_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    received_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    restocked_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    damaged_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    quarantined_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    rejected_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    return_condition VARCHAR(30),
    original_unit_cost NUMERIC(19, 4),
    original_cost_layer_id UUID,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_return_items_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_return_items_company_request FOREIGN KEY (company_id, return_request_id) REFERENCES return_requests (company_id, id),
    CONSTRAINT fk_return_items_company_order_item FOREIGN KEY (company_id, sales_order_item_id) REFERENCES sales_order_items (company_id, id),
    CONSTRAINT fk_return_items_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_return_items_company_warehouse FOREIGN KEY (company_id, receiving_warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_return_items_requested_qty CHECK (requested_quantity > 0),
    CONSTRAINT chk_return_items_approved_qty CHECK (
        approved_quantity >= 0 AND approved_quantity <= requested_quantity
    ),
    CONSTRAINT chk_return_items_received_qty CHECK (
        received_quantity >= 0 AND received_quantity <= approved_quantity
    ),
    CONSTRAINT chk_return_items_disposition_qty CHECK (
        restocked_quantity >= 0
        AND damaged_quantity >= 0
        AND quarantined_quantity >= 0
        AND rejected_quantity >= 0
        AND restocked_quantity + damaged_quantity + quarantined_quantity + rejected_quantity = received_quantity
    ),
    CONSTRAINT chk_return_items_condition CHECK (
        return_condition IS NULL
        OR return_condition IN ('UNOPENED', 'OPENED', 'DAMAGED', 'DEFECTIVE', 'USED', 'OTHER')
    ),
    CONSTRAINT chk_return_items_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE INDEX IF NOT EXISTS idx_return_items_company_request
    ON return_items (company_id, return_request_id, created_at ASC);

CREATE INDEX IF NOT EXISTS idx_return_items_company_order_item
    ON return_items (company_id, sales_order_item_id);

-- =============================================================================
-- 5. Return Inspections (append-only physical inspection and disposition record)
-- =============================================================================

CREATE TABLE IF NOT EXISTS return_inspections (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    return_item_id UUID NOT NULL,
    inspected_by_user_id UUID,
    inspection_status VARCHAR(30) NOT NULL DEFAULT 'COMPLETED',
    disposition VARCHAR(30) NOT NULL,
    accepted_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    damaged_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    quarantined_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    rejected_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    inspection_notes TEXT,
    inspected_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT fk_return_inspections_company_item FOREIGN KEY (company_id, return_item_id) REFERENCES return_items (company_id, id),
    CONSTRAINT chk_return_inspections_status CHECK (
        inspection_status IN ('PENDING', 'COMPLETED')
    ),
    CONSTRAINT chk_return_inspections_disposition CHECK (
        disposition IN ('RESTOCK', 'DAMAGED', 'QUARANTINED', 'REJECTED', 'MIXED')
    ),
    CONSTRAINT chk_return_inspections_quantities CHECK (
        accepted_quantity >= 0
        AND damaged_quantity >= 0
        AND quarantined_quantity >= 0
        AND rejected_quantity >= 0
        AND accepted_quantity + damaged_quantity + quarantined_quantity + rejected_quantity > 0
    )
);

CREATE INDEX IF NOT EXISTS idx_return_inspections_company_item
    ON return_inspections (company_id, return_item_id, inspected_at ASC);

DROP TRIGGER IF EXISTS trg_return_inspections_immutable ON return_inspections;
CREATE TRIGGER trg_return_inspections_immutable
    BEFORE UPDATE OR DELETE ON return_inspections
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 6. Refunds
-- =============================================================================

CREATE TABLE IF NOT EXISTS refunds (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    return_request_id UUID NOT NULL,
    sales_order_id UUID NOT NULL,
    refund_reference VARCHAR(80) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    refund_amount NUMERIC(19, 4) NOT NULL,
    refund_status VARCHAR(30) NOT NULL DEFAULT 'PENDING',
    payment_reference VARCHAR(120),
    approved_by_user_id UUID,
    approved_at TIMESTAMPTZ,
    settled_at TIMESTAMPTZ,
    recorded_by_user_id UUID,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_refunds_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_refunds_company_request FOREIGN KEY (company_id, return_request_id) REFERENCES return_requests (company_id, id),
    CONSTRAINT fk_refunds_company_order FOREIGN KEY (company_id, sales_order_id) REFERENCES sales_orders (company_id, id),
    CONSTRAINT chk_refunds_status CHECK (
        refund_status IN ('PENDING', 'APPROVED', 'RECORDED', 'REJECTED')
    ),
    CONSTRAINT chk_refunds_amount CHECK (refund_amount > 0),
    CONSTRAINT chk_refunds_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_refunds_company_reference
    ON refunds (company_id, LOWER(refund_reference));

CREATE INDEX IF NOT EXISTS idx_refunds_company_order
    ON refunds (company_id, sales_order_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_refunds_company_request
    ON refunds (company_id, return_request_id, created_at DESC);

-- =============================================================================
-- 7. Refund Items
-- =============================================================================

CREATE TABLE IF NOT EXISTS refund_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    refund_id UUID NOT NULL,
    return_item_id UUID NOT NULL,
    quantity NUMERIC(19, 4) NOT NULL,
    product_amount NUMERIC(19, 4) NOT NULL,
    discount_adjustment NUMERIC(19, 4) NOT NULL DEFAULT 0,
    tax_adjustment NUMERIC(19, 4) NOT NULL DEFAULT 0,
    shipping_adjustment NUMERIC(19, 4) NOT NULL DEFAULT 0,
    refund_amount NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT fk_refund_items_company_refund FOREIGN KEY (company_id, refund_id) REFERENCES refunds (company_id, id),
    CONSTRAINT fk_refund_items_company_return_item FOREIGN KEY (company_id, return_item_id) REFERENCES return_items (company_id, id),
    CONSTRAINT chk_refund_items_quantity CHECK (quantity > 0),
    CONSTRAINT chk_refund_items_amounts CHECK (
        product_amount >= 0
        AND discount_adjustment >= 0
        AND tax_adjustment >= 0
        AND shipping_adjustment >= 0
        AND refund_amount >= 0
    ),
    CONSTRAINT chk_refund_items_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE INDEX IF NOT EXISTS idx_refund_items_company_refund
    ON refund_items (company_id, refund_id, created_at ASC);

CREATE INDEX IF NOT EXISTS idx_refund_items_company_return_item
    ON refund_items (company_id, return_item_id);

-- =============================================================================
-- 8. PostgreSQL Row-Level Security (FORCE ROW LEVEL SECURITY on all Phase 13 tables)
-- =============================================================================

ALTER TABLE return_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE return_requests FORCE ROW LEVEL SECURITY;
CREATE POLICY return_requests_tenant_isolation ON return_requests
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE return_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE return_items FORCE ROW LEVEL SECURITY;
CREATE POLICY return_items_tenant_isolation ON return_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE return_inspections ENABLE ROW LEVEL SECURITY;
ALTER TABLE return_inspections FORCE ROW LEVEL SECURITY;
CREATE POLICY return_inspections_tenant_isolation ON return_inspections
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE refunds ENABLE ROW LEVEL SECURITY;
ALTER TABLE refunds FORCE ROW LEVEL SECURITY;
CREATE POLICY refunds_tenant_isolation ON refunds
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE refund_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE refund_items FORCE ROW LEVEL SECURITY;
CREATE POLICY refund_items_tenant_isolation ON refund_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

-- =============================================================================
-- 9. Baseline Role Grants for Return Inspection Workflow
-- =============================================================================
-- Phase 13 reuses the existing REFUND_* permission family (module 'returns').
-- Warehouse actors perform receiving/inspection, so grant the existing view/create
-- permissions to warehouse-facing baseline roles without inventing new permission codes.

INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code IN ('REFUND_VIEW', 'REFUND_CREATE')
WHERE r.role_code IN ('BRANCH_WAREHOUSE_MANAGER', 'WAREHOUSE_STAFF')
  AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;
