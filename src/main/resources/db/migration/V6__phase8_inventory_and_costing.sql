-- Phase 8: Inventory Management & FIFO Costing Schema
-- Modules: costing (fifo_cost_layers, cost_transactions), inventory (balances, batches, serials, movements, reservations, adjustments, counts, transfers)
-- Enforces tenant-aware composite foreign keys, NUMERIC(19,4) quantity/monetary precision, append-only immutability triggers, and FORCE ROW LEVEL SECURITY.

-- =============================================================================
-- 1. FIFO Costing Module
-- =============================================================================

CREATE TABLE IF NOT EXISTS fifo_cost_layers (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    warehouse_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    batch_id UUID,
    source_type VARCHAR(40) NOT NULL,
    source_reference_id UUID,
    source_reference_code VARCHAR(100),
    origin_cost_layer_id UUID,
    parent_cost_layer_id UUID,
    unit_cost NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    initial_quantity NUMERIC(19, 4) NOT NULL,
    remaining_quantity NUMERIC(19, 4) NOT NULL,
    acquired_at TIMESTAMPTZ NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_fifo_cost_layers_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_fifo_layers_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_fifo_layers_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT chk_fifo_layers_source_type CHECK (
        source_type IN ('OPENING_STOCK', 'GOODS_RECEIPT', 'ADJUSTMENT_INCREASE', 'COUNT_VARIANCE_IN', 'TRANSFER_IN', 'RETURN_RESTOCK')
    ),
    CONSTRAINT chk_fifo_layers_unit_cost CHECK (unit_cost >= 0),
    CONSTRAINT chk_fifo_layers_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3),
    CONSTRAINT chk_fifo_layers_initial_qty CHECK (initial_quantity > 0),
    CONSTRAINT chk_fifo_layers_remaining_qty CHECK (remaining_quantity >= 0 AND remaining_quantity <= initial_quantity),
    CONSTRAINT chk_fifo_layers_status CHECK (status IN ('ACTIVE', 'DEPLETED', 'VOIDED'))
);

CREATE INDEX IF NOT EXISTS idx_fifo_layers_consumption_order
    ON fifo_cost_layers (company_id, warehouse_id, product_variant_id, status, received_at, created_at);

CREATE INDEX IF NOT EXISTS idx_fifo_layers_origin
    ON fifo_cost_layers (company_id, origin_cost_layer_id);

CREATE TABLE IF NOT EXISTS cost_transactions (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    warehouse_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    cost_layer_id UUID NOT NULL,
    inventory_movement_id UUID,
    transaction_type VARCHAR(40) NOT NULL,
    quantity NUMERIC(19, 4) NOT NULL,
    unit_cost NUMERIC(19, 4) NOT NULL,
    total_cost NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    reference_type VARCHAR(50),
    reference_id UUID,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT fk_cost_tx_company_layer FOREIGN KEY (company_id, cost_layer_id) REFERENCES fifo_cost_layers (company_id, id),
    CONSTRAINT fk_cost_tx_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_cost_tx_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT chk_cost_tx_type CHECK (
        transaction_type IN ('LAYER_CREATED', 'FIFO_CONSUMPTION', 'TRANSFER_OUT', 'TRANSFER_IN', 'ADJUSTMENT_OUT', 'TRANSFER_LOSS')
    ),
    CONSTRAINT chk_cost_tx_qty CHECK (quantity > 0),
    CONSTRAINT chk_cost_tx_unit_cost CHECK (unit_cost >= 0),
    CONSTRAINT chk_cost_tx_total_cost CHECK (total_cost >= 0),
    CONSTRAINT chk_cost_tx_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE INDEX IF NOT EXISTS idx_cost_tx_company_wh_variant
    ON cost_transactions (company_id, warehouse_id, product_variant_id, occurred_at DESC);

CREATE INDEX IF NOT EXISTS idx_cost_tx_company_layer
    ON cost_transactions (company_id, cost_layer_id, occurred_at DESC);

DROP TRIGGER IF EXISTS trg_cost_transactions_immutable ON cost_transactions;
CREATE TRIGGER trg_cost_transactions_immutable
    BEFORE UPDATE OR DELETE ON cost_transactions
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 2. Inventory Balances, Batches, and Serial Numbers
-- =============================================================================

CREATE TABLE IF NOT EXISTS inventory_balances (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    warehouse_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    on_hand_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    reserved_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    damaged_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    quarantined_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    in_transit_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_inventory_balances_company_wh_variant UNIQUE (company_id, warehouse_id, product_variant_id),
    CONSTRAINT fk_inv_balances_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_inv_balances_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT chk_inv_balances_non_negative CHECK (
        on_hand_quantity >= 0
        AND reserved_quantity >= 0
        AND damaged_quantity >= 0
        AND quarantined_quantity >= 0
        AND in_transit_quantity >= 0
    ),
    CONSTRAINT chk_inv_balances_ineligible_bound CHECK (damaged_quantity + quarantined_quantity <= on_hand_quantity),
    CONSTRAINT chk_inv_balances_reserved_bound CHECK (reserved_quantity <= on_hand_quantity - damaged_quantity - quarantined_quantity)
);

CREATE INDEX IF NOT EXISTS idx_inv_balances_company_variant
    ON inventory_balances (company_id, product_variant_id);

CREATE TABLE IF NOT EXISTS inventory_batches (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    warehouse_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    batch_number VARCHAR(100) NOT NULL,
    manufacture_date DATE,
    expiry_date DATE,
    on_hand_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    reserved_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    damaged_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    quarantined_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_inventory_batches_company_id UNIQUE (company_id, id),
    CONSTRAINT uq_inventory_batches_wh_variant_batch UNIQUE (company_id, warehouse_id, product_variant_id, batch_number),
    CONSTRAINT fk_inv_batches_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_inv_batches_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT chk_inv_batches_non_negative CHECK (
        on_hand_quantity >= 0
        AND reserved_quantity >= 0
        AND damaged_quantity >= 0
        AND quarantined_quantity >= 0
    ),
    CONSTRAINT chk_inv_batches_ineligible_bound CHECK (damaged_quantity + quarantined_quantity <= on_hand_quantity),
    CONSTRAINT chk_inv_batches_reserved_bound CHECK (reserved_quantity <= on_hand_quantity - damaged_quantity - quarantined_quantity),
    CONSTRAINT chk_inv_batches_status CHECK (status IN ('ACTIVE', 'QUARANTINED', 'EXPIRED', 'DEPLETED'))
);

CREATE INDEX IF NOT EXISTS idx_inv_batches_company_wh_variant_expiry
    ON inventory_batches (company_id, warehouse_id, product_variant_id, expiry_date);

CREATE TABLE IF NOT EXISTS inventory_serial_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    warehouse_id UUID,
    product_variant_id UUID NOT NULL,
    batch_id UUID,
    serial_number VARCHAR(150) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'AVAILABLE',
    reservation_id UUID,
    transfer_id UUID,
    cost_layer_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_inv_serials_company_variant_sn UNIQUE (company_id, product_variant_id, serial_number),
    CONSTRAINT fk_inv_serials_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_inv_serials_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_inv_serials_company_batch FOREIGN KEY (company_id, batch_id) REFERENCES inventory_batches (company_id, id),
    CONSTRAINT chk_inv_serials_status CHECK (
        status IN ('AVAILABLE', 'RESERVED', 'IN_TRANSIT', 'DAMAGED', 'QUARANTINED', 'EXPIRED', 'DISPATCHED', 'ADJUSTED_OUT')
    )
);

CREATE INDEX IF NOT EXISTS idx_inv_serials_company_wh_variant_status
    ON inventory_serial_items (company_id, warehouse_id, product_variant_id, status);

CREATE INDEX IF NOT EXISTS idx_inv_serials_reservation
    ON inventory_serial_items (company_id, reservation_id);

CREATE INDEX IF NOT EXISTS idx_inv_serials_transfer
    ON inventory_serial_items (company_id, transfer_id);

-- =============================================================================
-- 3. Append-Only Inventory Movement Ledger
-- =============================================================================

CREATE TABLE IF NOT EXISTS inventory_movements (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    warehouse_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    movement_type VARCHAR(40) NOT NULL,
    quantity NUMERIC(19, 4) NOT NULL,
    balance_before_on_hand NUMERIC(19, 4) NOT NULL,
    balance_after_on_hand NUMERIC(19, 4) NOT NULL,
    reserved_before NUMERIC(19, 4) NOT NULL,
    reserved_after NUMERIC(19, 4) NOT NULL,
    unit_cost NUMERIC(19, 4),
    total_cost NUMERIC(19, 4),
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    batch_id UUID,
    batch_number VARCHAR(100),
    expiry_date DATE,
    serial_numbers_json TEXT,
    reference_type VARCHAR(50) NOT NULL,
    reference_id UUID,
    reference_code VARCHAR(100),
    reason TEXT,
    actor_user_id UUID,
    actor_type VARCHAR(30),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    CONSTRAINT fk_inv_movements_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_inv_movements_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT chk_inv_movements_type CHECK (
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
            'TRANSFER_LOSS'
        )
    ),
    CONSTRAINT chk_inv_movements_qty CHECK (quantity > 0),
    CONSTRAINT chk_inv_movements_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE INDEX IF NOT EXISTS idx_inv_movements_company_wh_variant_occurred
    ON inventory_movements (company_id, warehouse_id, product_variant_id, occurred_at DESC);

CREATE INDEX IF NOT EXISTS idx_inv_movements_company_reference
    ON inventory_movements (company_id, reference_type, reference_id);

DROP TRIGGER IF EXISTS trg_inventory_movements_immutable ON inventory_movements;
CREATE TRIGGER trg_inventory_movements_immutable
    BEFORE UPDATE OR DELETE ON inventory_movements
    FOR EACH ROW
    EXECUTE FUNCTION prevent_append_only_mutation();

-- =============================================================================
-- 4. Stock Reservations (Atomic All-or-Nothing)
-- =============================================================================

CREATE TABLE IF NOT EXISTS stock_reservations (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    reservation_reference VARCHAR(120) NOT NULL,
    reference_type VARCHAR(40) NOT NULL,
    reference_id UUID,
    reservation_policy VARCHAR(60) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',
    expires_at TIMESTAMPTZ,
    released_at TIMESTAMPTZ,
    release_reason TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_stock_reservations_company_id UNIQUE (company_id, id),
    CONSTRAINT chk_stock_reservations_ref_type CHECK (reference_type IN ('SALES_ORDER', 'MANUAL', 'TRANSFER')),
    CONSTRAINT chk_stock_reservations_policy CHECK (
        reservation_policy IN ('FULL_QUANTITY_REQUIRED', 'STAFF_NO_AUTO_EXPIRY', 'ONLINE_TIMED_EXPIRY')
    ),
    CONSTRAINT chk_stock_reservations_status CHECK (
        status IN ('ACTIVE', 'PARTIALLY_FULFILLED', 'FULFILLED', 'RELEASED', 'EXPIRED')
    )
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_stock_reservations_active_ref
    ON stock_reservations (company_id, reference_type, reservation_reference)
    WHERE status IN ('ACTIVE', 'PARTIALLY_FULFILLED');

CREATE INDEX IF NOT EXISTS idx_stock_reservations_company_status_expires
    ON stock_reservations (company_id, status, expires_at);

CREATE TABLE IF NOT EXISTS stock_reservation_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    reservation_id UUID NOT NULL,
    warehouse_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    batch_id UUID,
    requested_quantity NUMERIC(19, 4) NOT NULL,
    reserved_quantity NUMERIC(19, 4) NOT NULL,
    fulfilled_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    released_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    serial_numbers_json TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_res_items_company_reservation FOREIGN KEY (company_id, reservation_id) REFERENCES stock_reservations (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_res_items_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_res_items_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_res_items_company_batch FOREIGN KEY (company_id, batch_id) REFERENCES inventory_batches (company_id, id),
    CONSTRAINT chk_res_items_quantities CHECK (
        requested_quantity > 0
        AND reserved_quantity >= 0
        AND fulfilled_quantity >= 0
        AND released_quantity >= 0
        AND fulfilled_quantity + released_quantity <= reserved_quantity
    )
);

CREATE INDEX IF NOT EXISTS idx_res_items_company_reservation
    ON stock_reservation_items (company_id, reservation_id);

-- =============================================================================
-- 5. Stock Adjustments and Physical Stock Counts
-- =============================================================================

CREATE TABLE IF NOT EXISTS stock_adjustments (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    warehouse_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    batch_id UUID,
    adjustment_type VARCHAR(40) NOT NULL,
    quantity NUMERIC(19, 4) NOT NULL,
    unit_cost NUMERIC(19, 4),
    total_cost NUMERIC(19, 4),
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    reason_code VARCHAR(60) NOT NULL,
    reason_notes TEXT,
    reference_code VARCHAR(100),
    movement_id UUID,
    adjusted_by_user_id UUID,
    adjusted_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_stock_adj_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_stock_adj_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_stock_adj_company_batch FOREIGN KEY (company_id, batch_id) REFERENCES inventory_batches (company_id, id),
    CONSTRAINT chk_stock_adj_type CHECK (
        adjustment_type IN ('INCREASE', 'DECREASE', 'MARK_DAMAGED', 'MARK_QUARANTINED', 'RESTORE_AVAILABLE')
    ),
    CONSTRAINT chk_stock_adj_qty CHECK (quantity > 0),
    CONSTRAINT chk_stock_adj_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE INDEX IF NOT EXISTS idx_stock_adjustments_company_wh_at
    ON stock_adjustments (company_id, warehouse_id, adjusted_at DESC);

CREATE TABLE IF NOT EXISTS stock_counts (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    warehouse_id UUID NOT NULL,
    count_number VARCHAR(80) NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'OPEN',
    notes TEXT,
    started_by_user_id UUID,
    completed_by_user_id UUID,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_stock_counts_company_id UNIQUE (company_id, id),
    CONSTRAINT uq_stock_counts_company_number UNIQUE (company_id, count_number),
    CONSTRAINT fk_stock_counts_company_warehouse FOREIGN KEY (company_id, warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_stock_counts_status CHECK (status IN ('OPEN', 'COMPLETED', 'CANCELLED'))
);

CREATE TABLE IF NOT EXISTS stock_count_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    stock_count_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    batch_id UUID,
    expected_quantity NUMERIC(19, 4) NOT NULL,
    counted_quantity NUMERIC(19, 4),
    discrepancy_quantity NUMERIC(19, 4),
    variance_reason TEXT,
    adjustment_applied BOOLEAN NOT NULL DEFAULT FALSE,
    movement_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_stock_count_items_count FOREIGN KEY (company_id, stock_count_id) REFERENCES stock_counts (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_stock_count_items_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_stock_count_items_batch FOREIGN KEY (company_id, batch_id) REFERENCES inventory_batches (company_id, id),
    CONSTRAINT chk_stock_count_items_expected CHECK (expected_quantity >= 0),
    CONSTRAINT chk_stock_count_items_counted CHECK (counted_quantity IS NULL OR counted_quantity >= 0)
);

CREATE INDEX IF NOT EXISTS idx_stock_count_items_company_count
    ON stock_count_items (company_id, stock_count_id);

-- =============================================================================
-- 6. Warehouse Transfers and FIFO Cost-Lineage Slices
-- =============================================================================

CREATE TABLE IF NOT EXISTS stock_transfers (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    transfer_number VARCHAR(80) NOT NULL,
    source_warehouse_id UUID NOT NULL,
    destination_warehouse_id UUID NOT NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'DRAFT',
    notes TEXT,
    created_by_user_id UUID,
    dispatched_by_user_id UUID,
    dispatched_at TIMESTAMPTZ,
    received_by_user_id UUID,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_stock_transfers_company_id UNIQUE (company_id, id),
    CONSTRAINT uq_stock_transfers_company_number UNIQUE (company_id, transfer_number),
    CONSTRAINT fk_stock_transfers_company_src FOREIGN KEY (company_id, source_warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT fk_stock_transfers_company_dst FOREIGN KEY (company_id, destination_warehouse_id) REFERENCES warehouses (company_id, id),
    CONSTRAINT chk_stock_transfers_distinct_wh CHECK (source_warehouse_id <> destination_warehouse_id),
    CONSTRAINT chk_stock_transfers_status CHECK (
        status IN ('DRAFT', 'IN_TRANSIT', 'PARTIALLY_RECEIVED', 'RECEIVED', 'RECEIVED_WITH_DISCREPANCY', 'CANCELLED')
    )
);

CREATE INDEX IF NOT EXISTS idx_stock_transfers_company_status
    ON stock_transfers (company_id, status, created_at DESC);

CREATE TABLE IF NOT EXISTS stock_transfer_items (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    transfer_id UUID NOT NULL,
    product_variant_id UUID NOT NULL,
    source_batch_id UUID,
    batch_number VARCHAR(100),
    manufacture_date DATE,
    expiry_date DATE,
    requested_quantity NUMERIC(19, 4) NOT NULL,
    dispatched_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    received_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    damaged_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    lost_quantity NUMERIC(19, 4) NOT NULL DEFAULT 0,
    discrepancy_notes TEXT,
    serial_numbers_json TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_stock_transfer_items_company_id UNIQUE (company_id, id),
    CONSTRAINT fk_transfer_items_company_transfer FOREIGN KEY (company_id, transfer_id) REFERENCES stock_transfers (company_id, id) ON DELETE CASCADE,
    CONSTRAINT fk_transfer_items_company_variant FOREIGN KEY (company_id, product_variant_id) REFERENCES product_variants (company_id, id),
    CONSTRAINT fk_transfer_items_company_batch FOREIGN KEY (company_id, source_batch_id) REFERENCES inventory_batches (company_id, id),
    CONSTRAINT chk_transfer_items_quantities CHECK (
        requested_quantity > 0
        AND dispatched_quantity >= 0
        AND received_quantity >= 0
        AND damaged_quantity >= 0
        AND lost_quantity >= 0
        AND received_quantity + damaged_quantity + lost_quantity <= dispatched_quantity
    )
);

CREATE INDEX IF NOT EXISTS idx_stock_transfer_items_company_transfer
    ON stock_transfer_items (company_id, transfer_id);

CREATE TABLE IF NOT EXISTS stock_transfer_cost_slices (
    id UUID PRIMARY KEY,
    company_id UUID NOT NULL REFERENCES companies (id),
    transfer_item_id UUID NOT NULL,
    source_cost_layer_id UUID NOT NULL,
    origin_cost_layer_id UUID NOT NULL,
    unit_cost NUMERIC(19, 4) NOT NULL,
    currency VARCHAR(3) NOT NULL DEFAULT 'ETB',
    dispatched_quantity NUMERIC(19, 4) NOT NULL,
    remaining_in_transit_quantity NUMERIC(19, 4) NOT NULL,
    acquired_at TIMESTAMPTZ NOT NULL,
    sequence_order INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT fk_transfer_slices_company_item FOREIGN KEY (company_id, transfer_item_id) REFERENCES stock_transfer_items (company_id, id) ON DELETE CASCADE,
    CONSTRAINT chk_transfer_slices_qty CHECK (
        dispatched_quantity > 0
        AND remaining_in_transit_quantity >= 0
        AND remaining_in_transit_quantity <= dispatched_quantity
    ),
    CONSTRAINT chk_transfer_slices_cost CHECK (unit_cost >= 0),
    CONSTRAINT chk_transfer_slices_currency CHECK (CHAR_LENGTH(TRIM(currency)) = 3)
);

CREATE INDEX IF NOT EXISTS idx_transfer_slices_item_seq
    ON stock_transfer_cost_slices (company_id, transfer_item_id, sequence_order);

-- =============================================================================
-- 7. PostgreSQL Row-Level Security (FORCE ROW LEVEL SECURITY on all Phase 8 tables)
-- =============================================================================

ALTER TABLE fifo_cost_layers ENABLE ROW LEVEL SECURITY;
ALTER TABLE fifo_cost_layers FORCE ROW LEVEL SECURITY;
CREATE POLICY fifo_cost_layers_tenant_isolation ON fifo_cost_layers
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE cost_transactions ENABLE ROW LEVEL SECURITY;
ALTER TABLE cost_transactions FORCE ROW LEVEL SECURITY;
CREATE POLICY cost_transactions_tenant_isolation ON cost_transactions
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE inventory_balances ENABLE ROW LEVEL SECURITY;
ALTER TABLE inventory_balances FORCE ROW LEVEL SECURITY;
CREATE POLICY inventory_balances_tenant_isolation ON inventory_balances
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE inventory_batches ENABLE ROW LEVEL SECURITY;
ALTER TABLE inventory_batches FORCE ROW LEVEL SECURITY;
CREATE POLICY inventory_batches_tenant_isolation ON inventory_batches
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE inventory_serial_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE inventory_serial_items FORCE ROW LEVEL SECURITY;
CREATE POLICY inventory_serial_items_tenant_isolation ON inventory_serial_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE inventory_movements ENABLE ROW LEVEL SECURITY;
ALTER TABLE inventory_movements FORCE ROW LEVEL SECURITY;
CREATE POLICY inventory_movements_tenant_isolation ON inventory_movements
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE stock_reservations ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_reservations FORCE ROW LEVEL SECURITY;
CREATE POLICY stock_reservations_tenant_isolation ON stock_reservations
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE stock_reservation_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_reservation_items FORCE ROW LEVEL SECURITY;
CREATE POLICY stock_reservation_items_tenant_isolation ON stock_reservation_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE stock_adjustments ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_adjustments FORCE ROW LEVEL SECURITY;
CREATE POLICY stock_adjustments_tenant_isolation ON stock_adjustments
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE stock_counts ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_counts FORCE ROW LEVEL SECURITY;
CREATE POLICY stock_counts_tenant_isolation ON stock_counts
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE stock_count_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_count_items FORCE ROW LEVEL SECURITY;
CREATE POLICY stock_count_items_tenant_isolation ON stock_count_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE stock_transfers ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_transfers FORCE ROW LEVEL SECURITY;
CREATE POLICY stock_transfers_tenant_isolation ON stock_transfers
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE stock_transfer_items ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_transfer_items FORCE ROW LEVEL SECURITY;
CREATE POLICY stock_transfer_items_tenant_isolation ON stock_transfer_items
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

ALTER TABLE stock_transfer_cost_slices ENABLE ROW LEVEL SECURITY;
ALTER TABLE stock_transfer_cost_slices FORCE ROW LEVEL SECURITY;
CREATE POLICY stock_transfer_cost_slices_tenant_isolation ON stock_transfer_cost_slices
    USING (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN')
    WITH CHECK (company_id = app_current_company_id() OR app_current_rls_scope() = 'PLATFORM_ADMIN');

