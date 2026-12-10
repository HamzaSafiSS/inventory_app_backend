-- Phase 10: Order Management & Payment Recording Schema
-- Modules: order (company_order_tax_policies, sales_orders, sales_order_items, sales_order_status_history),
--          payment (payments, payment_allocations)
-- Enforces tenant-aware composite foreign keys, NUMERIC(19,4) monetary precision,
-- append-only status & allocation history triggers, and FORCE ROW LEVEL SECURITY.

-- =============================================================================
-- 1. Configurable Company Tax Policy
-- =============================================================================

CREATE TABLE IF NOT EXISTS company_order_tax_policies (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    tax_label VARCHAR(60) NOT NULL DEFAULT 'VAT',
    default_tax_rate_percent NUMERIC(7, 4) NOT NULL DEFAULT 0,
    shipping_taxable BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_company_order_tax_policies_company UNIQUE (company_id),
    CONSTRAINT chk_order_tax_rate_range CHECK (
        default_tax_rate_percent >= 0 AND default_tax_rate_percent <= 100
    )
);

-- =============================================================================
-- 2. Sales Orders & Items
-- =============================================================================

CREATE TABLE IF NOT EXISTS sales_orders (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    order_number VARCHAR(80) NOT NULL,
    order_source VARCHAR(30) NOT NULL,
    external_source_name VARCHAR(80),
    external_order_reference VARCHAR(120),
    customer_id UUID NOT NULL,
    customer_account_id UUID,
    customer_name_snapshot VARCHAR(200) NOT NULL,
    delivery_address_id UUID,
    delivery_address_snapshot TEXT,
    primary_warehouse_id UUID,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    subtotal_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    item_discount_total NUMERIC(19, 4) NOT NULL DEFAULT 0,
    order_discount_type VARCHAR(20) NOT NULL DEFAULT 'NONE',
    order_discount_value NUMERIC(19, 4) NOT NULL DEFAULT 0,
    order_discount_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    shipping_charge NUMERIC(19, 4) NOT NULL DEFAULT 0,
    tax_exempt BOOLEAN NOT NULL DEFAULT FALSE,
    tax_label_snapshot VARCHAR(60),
    tax_rate_percent_snapshot NUMERIC(7, 4) NOT NULL DEFAULT 0,
    taxable_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    tax_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    total_payable_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    paid_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    outstanding_balance NUMERIC(19, 4) NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    reservation_id UUID,
    reservation_policy_snapshot VARCHAR(60),
    reservation_expires_at TIMESTAMPTZ,
    created_by_user_id UUID,
    submitted_at TIMESTAMPTZ,
    confirmed_by_user_id UUID,
    confirmed_at TIMESTAMPTZ,
    cancelled_by_user_id UUID,
    cancelled_at TIMESTAMPTZ,
    cancellation_reason TEXT,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_sales_orders_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_sales_orders_company_customer FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CONSTRAINT fk_sales_orders_company_warehouse FOREIGN KEY (company_id, primary_warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_sales_orders_source CHECK (
        order_source IN ('INTERNAL_STAFF', 'CASHIER', 'CUSTOMER_PORTAL', 'EXTERNAL_INTEGRATION')
    ),
    CONSTRAINT chk_sales_orders_discount_type CHECK (
        order_discount_type IN ('NONE', 'PERCENTAGE', 'FIXED')
    ),
    CONSTRAINT chk_sales_orders_status CHECK (
        status IN ('DRAFT', 'PENDING_CONFIRMATION', 'CONFIRMED', 'DISPATCHED', 'CANCELLED', 'EXPIRED')
    ),
    CONSTRAINT chk_sales_orders_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3),
    CONSTRAINT chk_sales_orders_amounts_non_negative CHECK (
        subtotal_amount >= 0
        AND item_discount_total >= 0
        AND order_discount_value >= 0
        AND order_discount_amount >= 0
        AND shipping_charge >= 0
        AND tax_rate_percent_snapshot >= 0
        AND taxable_amount >= 0
        AND tax_amount >= 0
        AND total_payable_amount >= 0
        AND paid_amount >= 0
        AND outstanding_balance >= 0
    ),
    CONSTRAINT chk_sales_orders_payment_bound CHECK (paid_amount <= total_payable_amount)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_sales_orders_company_number
    ON sales_orders (company_id, LOWER(order_number));

CREATE UNIQUE INDEX IF NOT EXISTS uq_sales_orders_company_external_ref
    ON sales_orders (company_id, LOWER(external_source_name), LOWER(external_order_reference))
    WHERE external_source_name IS NOT NULL AND external_order_reference IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_sales_orders_company_customer
    ON sales_orders (company_id, customer_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_sales_orders_company_status
    ON sales_orders (company_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS sales_order_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    sales_order_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    warehouse_id UUID NOT NULL,
    sku_snapshot VARCHAR(100) NOT NULL,
    product_name_snapshot VARCHAR(255) NOT NULL,
    variant_name_snapshot VARCHAR(255) NOT NULL,
    ordered_quantity NUMERIC(19, 4) NOT NULL,
    unit_price NUMERIC(19, 4) NOT NULL,
    discount_type VARCHAR(20) NOT NULL DEFAULT 'NONE',
    discount_value NUMERIC(19, 4) NOT NULL DEFAULT 0,
    discount_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    line_subtotal NUMERIC(19, 4) NOT NULL,
    line_net_amount NUMERIC(19, 4) NOT NULL,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_sales_order_items_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_order_items_company_order FOREIGN KEY (company_id, sales_order_id) REFERENCES sales_orders (company_id, id),
    CONSTRAINT fk_order_items_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_order_items_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_order_items_qty CHECK (ordered_quantity > 0),
    CONSTRAINT chk_order_items_discount_type CHECK (discount_type IN ('NONE', 'PERCENTAGE', 'FIXED')),
    CONSTRAINT chk_order_items_amounts CHECK (
        unit_price >= 0
        AND discount_value >= 0
        AND discount_amount >= 0
        AND line_subtotal >= 0
        AND line_net_amount >= 0
    )
);

CREATE INDEX IF NOT EXISTS idx_sales_order_items_company_order
    ON sales_order_items (company_id, sales_order_id);

CREATE INDEX IF NOT EXISTS idx_sales_order_items_company_wh
    ON sales_order_items (company_id, warehouse_id);

-- =============================================================================
-- 3. Append-Only Order Status History
-- =============================================================================

CREATE TABLE IF NOT EXISTS sales_order_status_history (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    sales_order_id UUID NOT NULL,
    from_status VARCHAR(30),
    to_status VARCHAR(30) NOT NULL,
    reason TEXT,
    actor_user_id UUID,
    actor_type VARCHAR(30) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT fk_order_history_company_order FOREIGN KEY (company_id, sales_order_id) REFERENCES sales_orders (company_id, id)
);

CREATE INDEX IF NOT EXISTS idx_sales_order_history_company_order
    ON sales_order_status_history (company_id, sales_order_id, occurred_at ASC);

DROP TRIGGER IF EXISTS trg_sales_order_status_history_immutable ON sales_order_status_history;
CREATE TRIGGER trg_sales_order_status_history_immutable
    BEFORE UPDATE OR DELETE ON sales_order_status_history
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 4. Payments & Cross-Order Allocations (Company-Isolated)
-- =============================================================================

CREATE TABLE IF NOT EXISTS payments (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    payment_number VARCHAR(80) NOT NULL,
    customer_id UUID,
    payment_method VARCHAR(30) NOT NULL,
    payment_reference VARCHAR(120),
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    amount NUMERIC(19, 4) NOT NULL,
    allocated_amount NUMERIC(19, 4) NOT NULL DEFAULT 0,
    unallocated_amount NUMERIC(19, 4) NOT NULL,
    received_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    recorded_by_user_id UUID,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_payments_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_payments_company_customer FOREIGN KEY (company_id, customer_id) REFERENCES customers (company_id, id),
    CONSTRAINT chk_payments_method CHECK (payment_method IN ('CASH', 'BANK_TRANSFER', 'MOBILE_MONEY')),
    CONSTRAINT chk_payments_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3),
    CONSTRAINT chk_payments_amounts CHECK (
        amount > 0
        AND allocated_amount >= 0
        AND allocated_amount <= amount
        AND unallocated_amount >= 0
        AND unallocated_amount <= amount
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_payments_company_number
    ON payments (company_id, LOWER(payment_number));

CREATE INDEX IF NOT EXISTS idx_payments_company_received
    ON payments (company_id, received_at DESC);

CREATE TABLE IF NOT EXISTS payment_allocations (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    payment_id UUID NOT NULL,
    sales_order_id UUID NOT NULL,
    allocated_amount NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    allocated_by_user_id UUID,
    allocated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    notes TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT fk_payment_alloc_company_payment FOREIGN KEY (company_id, payment_id) REFERENCES payments (company_id, id),
    CONSTRAINT fk_payment_alloc_company_order FOREIGN KEY (company_id, sales_order_id) REFERENCES sales_orders (company_id, id),
    CONSTRAINT chk_payment_alloc_amount CHECK (allocated_amount > 0),
    CONSTRAINT chk_payment_alloc_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE INDEX IF NOT EXISTS idx_payment_allocations_company_payment
    ON payment_allocations (company_id, payment_id, allocated_at ASC);

CREATE INDEX IF NOT EXISTS idx_payment_allocations_company_order
    ON payment_allocations (company_id, sales_order_id, allocated_at ASC);

DROP TRIGGER IF EXISTS trg_payment_allocations_immutable ON payment_allocations;
CREATE TRIGGER trg_payment_allocations_immutable
    BEFORE UPDATE OR DELETE ON payment_allocations
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 5. PostgreSQL Row-Level Security (FORCE ROW LEVEL SECURITY on all Phase 10 tables)
-- =============================================================================

ALTER TABLE company_order_tax_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE company_order_tax_policies FORCE ROW LEVEL SECURITY;
CREATE POLICY company_order_tax_policies_tenant_isolation ON company_order_tax_policies
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE sales_orders ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_orders FORCE ROW LEVEL SECURITY;
CREATE POLICY sales_orders_tenant_isolation ON sales_orders
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE sales_order_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_order_items FORCE ROW LEVEL SECURITY;
CREATE POLICY sales_order_items_tenant_isolation ON sales_order_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE sales_order_status_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE sales_order_status_history FORCE ROW LEVEL SECURITY;
CREATE POLICY sales_order_status_history_tenant_isolation ON sales_order_status_history
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE payments ENABLE ROW LEVEL SECURITY;
ALTER TABLE payments FORCE ROW LEVEL SECURITY;
CREATE POLICY payments_tenant_isolation ON payments
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE payment_allocations ENABLE ROW LEVEL SECURITY;
ALTER TABLE payment_allocations FORCE ROW LEVEL SECURITY;
CREATE POLICY payment_allocations_tenant_isolation ON payment_allocations
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

