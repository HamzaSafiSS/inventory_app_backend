-- Remove Procurement & Supplier Modules and Introduce Direct Stock-In
-- Preserves all historical fifo_cost_layers (including source_type = 'GOODS_RECEIPT'),
-- inventory_movements (including reference_type = 'GOODS_RECEIPT' and 'MANUAL_RECEIPT'),
-- inventory_balances, orders, returns, and audit_events.

SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true);

-- 1. Allow STOCK_IN as a FIFO cost layer source type while preserving GOODS_RECEIPT for historical continuity
ALTER TABLE fifo_cost_layers
    DROP CONSTRAINT IF EXISTS chk_fifo_layers_source_type;

ALTER TABLE fifo_cost_layers
    ADD CONSTRAINT chk_fifo_layers_source_type CHECK (
        source_type IN (
            'OPENING_STOCK',
            'GOODS_RECEIPT',
            'STOCK_IN',
            'ADJUSTMENT_INCREASE',
            'COUNT_VARIANCE_IN',
            'TRANSFER_IN',
            'RETURN_RESTOCK'
        )
    );

-- 2. Seed INVENTORY_STOCK_IN permission and assign to authorized system roles
--    (WAREHOUSE_STAFF receives INVENTORY_STOCK_IN without INVENTORY_COST_VIEW per GAP-11)
INSERT INTO permissions (id, permission_code, permission_name, description, module_name, permission_scope)
VALUES (
    '00000000-0000-0000-0002-000000000153',
    'INVENTORY_STOCK_IN',
    'Direct Stock-In',
    'Add stock directly into authorized warehouses',
    'inventory',
    'COMPANY'
)
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code = 'INVENTORY_STOCK_IN'
WHERE r.role_code IN (
    'COMPANY_OWNER',
    'COMPANY_ADMINISTRATOR',
    'BRANCH_WAREHOUSE_MANAGER',
    'WAREHOUSE_STAFF'
)
  AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- 3. Remove procurement & supplier permissions and role mappings
DELETE FROM role_permissions
WHERE permission_id IN (
    SELECT id
    FROM permissions
    WHERE permission_code IN (
        'SUPPLIER_VIEW',
        'SUPPLIER_MANAGE',
        'PURCHASE_ORDER_VIEW',
        'PURCHASE_ORDER_CREATE',
        'PURCHASE_ORDER_APPROVE',
        'GOODS_RECEIPT_CREATE'
    )
);

DELETE FROM permissions
WHERE permission_code IN (
    'SUPPLIER_VIEW',
    'SUPPLIER_MANAGE',
    'PURCHASE_ORDER_VIEW',
    'PURCHASE_ORDER_CREATE',
    'PURCHASE_ORDER_APPROVE',
    'GOODS_RECEIPT_CREATE'
);

-- 4. Remove obsolete procurement notification templates
DELETE FROM notification_templates
WHERE notification_type IN ('PROCUREMENT_PO_APPROVED', 'PROCUREMENT_GOODS_RECEIVED');

-- 5. Drop procurement & supplier tables in dependency order (triggers, policies, indexes drop with tables)
DROP TRIGGER IF EXISTS trg_procurement_approval_history_immutable ON procurement_approval_history;

DROP TABLE IF EXISTS goods_receipt_items;
DROP TABLE IF EXISTS goods_receipts;
DROP TABLE IF EXISTS procurement_approval_history;
DROP TABLE IF EXISTS purchase_order_items;
DROP TABLE IF EXISTS purchase_orders;
DROP TABLE IF EXISTS purchase_request_items;
DROP TABLE IF EXISTS purchase_requests;
DROP TABLE IF EXISTS company_procurement_policies;
DROP TABLE IF EXISTS supplier_products;
DROP TABLE IF EXISTS supplier_contacts;
DROP TABLE IF EXISTS suppliers;

SELECT set_config('app.rls_scope', '', true);

