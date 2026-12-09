-- Phase 9: Procurement & Purchasing Schema
-- Module: procurement (policies, purchase requests, purchase orders, approval history, goods receipts & inspection)
-- Enforces tenant-aware composite foreign keys, NUMERIC(19,4) quantity/monetary precision,
-- append-only approval history immutability, strict over-receipt DB checks, and FORCE ROW LEVEL SECURITY.

-- =============================================================================
-- 1. Configurable Company Procurement Approval Policy
-- =============================================================================

CREATE TABLE IF NOT EXISTS company_procurement_policies (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    approval_required BOOLEAN NOT NULL DEFAULT TRUE,
    auto_approve_below_amount NUMERIC(19, 4),
    allow_creator_self_approval BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_company_procurement_policies_company UNIQUE (company_id),
    CONSTRAINT chk_procurement_policies_threshold CHECK (
        auto_approve_below_amount IS NULL OR auto_approve_below_amount >= 0
    )
);

-- =============================================================================
-- 2. Purchase Requests
-- =============================================================================

CREATE TABLE IF NOT EXISTS purchase_requests (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    request_number VARCHAR(80) NOT NULL,
    warehouse_id UUID NOT NULL,
    title VARCHAR(200) NOT NULL,
    justification TEXT,
    needed_by_date DATE,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    requested_by_user_id UUID,
    submitted_at TIMESTAMPTZ,
    approved_by_user_id UUID,
    approved_at TIMESTAMPTZ,
    rejected_by_user_id UUID,
    rejected_at TIMESTAMPTZ,
    rejection_reason TEXT,
    cancelled_by_user_id UUID,
    cancelled_at TIMESTAMPTZ,
    cancellation_reason TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_purchase_requests_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_pr_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_purchase_requests_status CHECK (
        status IN (
            'DRAFT',
            'PENDING_APPROVAL',
            'APPROVED',
            'REJECTED',
            'PARTIALLY_CONVERTED',
            'CONVERTED',
            'CANCELLED'
        )
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_purchase_requests_company_number
    ON purchase_requests (company_id, LOWER(request_number));

CREATE INDEX IF NOT EXISTS idx_purchase_requests_company_wh_status
    ON purchase_requests (company_id, warehouse_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS purchase_request_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    purchase_request_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    preferred_supplier_id UUID,
    sku_snapshot VARCHAR(100) NOT NULL,
    product_name_snapshot VARCHAR(255) NOT NULL,
    variant_name_snapshot VARCHAR(255) NOT NULL,
    requested_quantity NUMERIC(19, 4) NOT NULL,
    converted_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    estimated_unit_price NUMERIC(19, 4),
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_pr_items_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_pr_items_company_pr FOREIGN KEY (company_id, purchase_request_id) REFERENCES purchase_requests (company_id, id),
    CONSTRAINT fk_pr_items_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_pr_items_company_supplier FOREIGN KEY (company_id, preferred_supplier_id) REFERENCES suppliers (company_id, id),
    CONSTRAINT chk_pr_items_requested_qty CHECK (requested_quantity > 0),
    CONSTRAINT chk_pr_items_converted_qty CHECK (converted_quantity >= 0 AND converted_quantity <= requested_quantity),
    CONSTRAINT chk_pr_items_est_price CHECK (estimated_unit_price IS NULL OR estimated_unit_price >= 0),
    CONSTRAINT chk_pr_items_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE INDEX IF NOT EXISTS idx_pr_items_company_pr
    ON purchase_request_items (company_id, purchase_request_id);

-- =============================================================================
-- 3. Purchase Orders
-- =============================================================================

CREATE TABLE IF NOT EXISTS purchase_orders (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    po_number VARCHAR(80) NOT NULL,
    supplier_id UUID NOT NULL,
    warehouse_id UUID NOT NULL,
    purchase_request_id UUID,
    supplier_code_snapshot VARCHAR(50),
    supplier_name_snapshot VARCHAR(200) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    subtotal_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    total_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    expected_delivery_date DATE,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    approval_required_snapshot BOOLEAN NOT NULL DEFAULT TRUE,
    created_by_user_id UUID,
    submitted_at TIMESTAMPTZ,
    approved_by_user_id UUID,
    approved_at TIMESTAMPTZ,
    rejected_by_user_id UUID,
    rejected_at TIMESTAMPTZ,
    rejection_reason TEXT,
    cancelled_by_user_id UUID,
    cancelled_at TIMESTAMPTZ,
    cancellation_reason TEXT,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_purchase_orders_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_po_company_supplier FOREIGN KEY (company_id, supplier_id) REFERENCES suppliers (company_id, id),
    CONSTRAINT fk_po_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_po_company_pr FOREIGN KEY (company_id, purchase_request_id) REFERENCES purchase_requests (company_id, id),
    CONSTRAINT chk_po_status CHECK (
        status IN (
            'DRAFT',
            'PENDING_APPROVAL',
            'APPROVED',
            'REJECTED',
            'PARTIALLY_RECEIVED',
            'RECEIVED',
            'CANCELLED'
        )
    ),
    CONSTRAINT chk_po_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3),
    CONSTRAINT chk_po_amounts CHECK (subtotal_amount >= 0 AND total_amount >= 0)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_purchase_orders_company_number
    ON purchase_orders (company_id, LOWER(po_number));

CREATE INDEX IF NOT EXISTS idx_purchase_orders_company_wh_status
    ON purchase_orders (company_id, warehouse_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_purchase_orders_company_supplier
    ON purchase_orders (company_id, supplier_id, created_at DESC);

CREATE TABLE IF NOT EXISTS purchase_order_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    purchase_order_id UUID NOT NULL,
    purchase_request_item_id UUID,
    product_variant_id UUID NOT NULL,
    sku_snapshot VARCHAR(100) NOT NULL,
    supplier_sku_snapshot VARCHAR(100),
    product_name_snapshot VARCHAR(255) NOT NULL,
    variant_name_snapshot VARCHAR(255) NOT NULL,
    ordered_quantity NUMERIC(19, 4) NOT NULL,
    received_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    rejected_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    short_delivered_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    unit_price NUMERIC(19, 4) NOT NULL,
    line_total NUMERIC(19, 4) NOT NULL,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_po_items_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_po_items_company_po FOREIGN KEY (company_id, purchase_order_id) REFERENCES purchase_orders (company_id, id),
    CONSTRAINT fk_po_items_company_pr_item FOREIGN KEY (company_id, purchase_request_item_id) REFERENCES purchase_request_items (company_id, id),
    CONSTRAINT fk_po_items_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT chk_po_items_ordered_qty CHECK (ordered_quantity > 0),
    CONSTRAINT chk_po_items_received_bound CHECK (received_quantity >= 0 AND received_quantity <= ordered_quantity),
    CONSTRAINT chk_po_items_discrepancy_non_negative CHECK (rejected_quantity >= 0 AND short_delivered_quantity >= 0),
    CONSTRAINT chk_po_items_amounts CHECK (unit_price >= 0 AND line_total >= 0)
);

CREATE INDEX IF NOT EXISTS idx_po_items_company_po
    ON purchase_order_items (company_id, purchase_order_id);

-- =============================================================================
-- 4. Append-Only Procurement Approval History
-- =============================================================================

CREATE TABLE IF NOT EXISTS procurement_approval_history (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    document_type VARCHAR(30) NOT NULL,
    document_id UUID NOT NULL,
    action VARCHAR(30) NOT NULL,
    decision_notes TEXT,
    actor_user_id UUID,
    actor_type VARCHAR(30) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT chk_proc_approval_doc_type CHECK (document_type IN ('PURCHASE_REQUEST', 'PURCHASE_ORDER')),
    CONSTRAINT chk_proc_approval_action CHECK (action IN ('SUBMITTED', 'APPROVED', 'AUTO_APPROVED', 'REJECTED', 'CANCELLED'))
);

CREATE INDEX IF NOT EXISTS idx_proc_approval_company_doc
    ON procurement_approval_history (company_id, document_type, document_id, occurred_at ASC);

DROP TRIGGER IF EXISTS trg_procurement_approval_history_immutable ON procurement_approval_history;
CREATE TRIGGER trg_procurement_approval_history_immutable
    BEFORE UPDATE OR DELETE ON procurement_approval_history
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 5. Goods Receipts & Inspection Outcomes
-- =============================================================================

CREATE TABLE IF NOT EXISTS goods_receipts (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    receipt_number VARCHAR(80) NOT NULL,
    purchase_order_id UUID NOT NULL,
    supplier_id UUID NOT NULL,
    warehouse_id UUID NOT NULL,
    supplier_delivery_note VARCHAR(120),
    received_by_user_id UUID,
    inspected_by_user_id UUID,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    inspection_status VARCHAR(30) NOT NULL,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_goods_receipts_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_grn_company_po FOREIGN KEY (company_id, purchase_order_id) REFERENCES purchase_orders (company_id, id),
    CONSTRAINT fk_grn_company_supplier FOREIGN KEY (company_id, supplier_id) REFERENCES suppliers (company_id, id),
    CONSTRAINT fk_grn_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_grn_inspection_status CHECK (inspection_status IN ('ACCEPTED', 'PARTIAL_DISCREPANCY', 'REJECTED'))
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_goods_receipts_company_number
    ON goods_receipts (company_id, LOWER(receipt_number));

CREATE INDEX IF NOT EXISTS idx_goods_receipts_company_po
    ON goods_receipts (company_id, purchase_order_id, received_at DESC);

CREATE INDEX IF NOT EXISTS idx_goods_receipts_company_wh
    ON goods_receipts (company_id, warehouse_id, received_at DESC);

CREATE TABLE IF NOT EXISTS goods_receipt_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    goods_receipt_id UUID NOT NULL,
    purchase_order_item_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    accepted_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    damaged_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    quarantined_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    rejected_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    short_delivered_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    unit_cost NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    batch_number VARCHAR(100),
    manufacture_date DATE,
    expiry_date DATE,
    accepted_serials_json TEXT,
    damaged_serials_json TEXT,
    quarantined_serials_json TEXT,
    inspection_outcome VARCHAR(30) NOT NULL,
    discrepancy_reason TEXT,
    inventory_movement_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_grn_items_company_grn FOREIGN KEY (company_id, goods_receipt_id) REFERENCES goods_receipts (company_id, id),
    CONSTRAINT fk_grn_items_company_po_item FOREIGN KEY (company_id, purchase_order_item_id) REFERENCES purchase_order_items (company_id, id),
    CONSTRAINT fk_grn_items_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT chk_grn_items_non_negative CHECK (
        accepted_quantity >= 0
        AND damaged_quantity >= 0
        AND quarantined_quantity >= 0
        AND rejected_quantity >= 0
        AND short_delivered_quantity >= 0
    ),
    CONSTRAINT chk_grn_items_positive_total CHECK (
        (accepted_quantity + damaged_quantity + quarantined_quantity + rejected_quantity + short_delivered_quantity) > 0
    ),
    CONSTRAINT chk_grn_items_unit_cost CHECK (unit_cost >= 0),
    CONSTRAINT chk_grn_items_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3),
    CONSTRAINT chk_grn_items_outcome CHECK (
        inspection_outcome IN ('ACCEPTED', 'DAMAGED', 'QUARANTINED', 'REJECTED', 'SHORT_DELIVERED', 'MIXED')
    )
);

CREATE INDEX IF NOT EXISTS idx_grn_items_company_grn
    ON goods_receipt_items (company_id, goods_receipt_id);

CREATE INDEX IF NOT EXISTS idx_grn_items_company_po_item
    ON goods_receipt_items (company_id, purchase_order_item_id);

-- =============================================================================
-- 6. PostgreSQL Row-Level Security (FORCE ROW LEVEL SECURITY on all Phase 9 tables)
-- =============================================================================

ALTER TABLE company_procurement_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE company_procurement_policies FORCE ROW LEVEL SECURITY;
CREATE POLICY company_procurement_policies_tenant_isolation ON company_procurement_policies
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE purchase_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE purchase_requests FORCE ROW LEVEL SECURITY;
CREATE POLICY purchase_requests_tenant_isolation ON purchase_requests
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE purchase_request_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE purchase_request_items FORCE ROW LEVEL SECURITY;
CREATE POLICY purchase_request_items_tenant_isolation ON purchase_request_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE purchase_orders ENABLE ROW LEVEL SECURITY;
ALTER TABLE purchase_orders FORCE ROW LEVEL SECURITY;
CREATE POLICY purchase_orders_tenant_isolation ON purchase_orders
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE purchase_order_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE purchase_order_items FORCE ROW LEVEL SECURITY;
CREATE POLICY purchase_order_items_tenant_isolation ON purchase_order_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE procurement_approval_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE procurement_approval_history FORCE ROW LEVEL SECURITY;
CREATE POLICY procurement_approval_history_tenant_isolation ON procurement_approval_history
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE goods_receipts ENABLE ROW LEVEL SECURITY;
ALTER TABLE goods_receipts FORCE ROW LEVEL SECURITY;
CREATE POLICY goods_receipts_tenant_isolation ON goods_receipts
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE goods_receipt_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE goods_receipt_items FORCE ROW LEVEL SECURITY;
CREATE POLICY goods_receipt_items_tenant_isolation ON goods_receipt_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

