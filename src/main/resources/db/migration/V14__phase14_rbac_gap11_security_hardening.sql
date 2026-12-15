-- Phase 14 Security Hardening (GAP-11):
-- Separate FIFO/acquisition costing visibility (INVENTORY_COST_VIEW) from ordinary
-- inventory balance visibility (INVENTORY_VIEW) so operational/sales roles
-- (SALES_STAFF_CASHIER, WAREHOUSE_STAFF, DELIVERY_PERSONNEL) cannot query
-- acquisition costs, FIFO cost layers, or COGS transactions.

SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true);

INSERT INTO permissions (id, permission_code, permission_name, description, module_name, permission_scope)
VALUES (
    '00000000-0000-0000-0002-000000000152',
    'INVENTORY_COST_VIEW',
    'View Inventory Costing',
    'View FIFO cost layers, unit acquisition costs, and COGS transactions',
    'costing',
    'COMPANY'
)
ON CONFLICT (permission_code) DO NOTHING;

-- Grant costing visibility strictly to supervisory/financial oversight roles
-- (COMPANY_OWNER, COMPANY_ADMINISTRATOR, BRANCH_WAREHOUSE_MANAGER).
-- WAREHOUSE_STAFF, SALES_STAFF_CASHIER, DELIVERY_PERSONNEL, CUSTOMER, and SUPER_ADMINISTRATOR are excluded.
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code = 'INVENTORY_COST_VIEW'
WHERE r.role_code IN (
    'COMPANY_OWNER',
    'COMPANY_ADMINISTRATOR',
    'BRANCH_WAREHOUSE_MANAGER'
)
  AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

SELECT set_config('app.rls_scope', '', true);

