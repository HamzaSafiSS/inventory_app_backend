-- Phase 6: Seed Approved Roles, Canonical Permissions, and Role-Permission Baseline Matrix

SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true);

-- 1. Seed 8 Approved Roles
INSERT INTO roles (id, company_id, role_code, role_name, description, role_scope, is_system_defined, status)
VALUES
    ('00000000-0000-0000-0001-000000000001', NULL, 'SUPER_ADMINISTRATOR', 'Super Administrator', 'Platform-wide SaaS administrator (isolated from ordinary company memberships)', 'PLATFORM', TRUE, 'ACTIVE'),
    ('00000000-0000-0000-0001-000000000002', NULL, 'COMPANY_OWNER', 'Company Owner', 'Overall company authority and business oversight', 'COMPANY', TRUE, 'ACTIVE'),
    ('00000000-0000-0000-0001-000000000003', NULL, 'COMPANY_ADMINISTRATOR', 'Company Administrator', 'Manage company users, roles, settings, and operational configuration', 'COMPANY', TRUE, 'ACTIVE'),
    ('00000000-0000-0000-0001-000000000004', NULL, 'BRANCH_WAREHOUSE_MANAGER', 'Branch/Warehouse Manager', 'Supervise assigned branches and warehouses', 'COMPANY', TRUE, 'ACTIVE'),
    ('00000000-0000-0000-0001-000000000005', NULL, 'WAREHOUSE_STAFF', 'Warehouse Staff', 'Perform authorized inventory and warehouse operations in assigned warehouses', 'COMPANY', TRUE, 'ACTIVE'),
    ('00000000-0000-0000-0001-000000000006', NULL, 'SALES_STAFF_CASHIER', 'Sales Staff/Cashier', 'Manage sales orders, customers, and record payments', 'COMPANY', TRUE, 'ACTIVE'),
    ('00000000-0000-0000-0001-000000000007', NULL, 'DELIVERY_PERSONNEL', 'Delivery Personnel', 'Handle assigned delivery activities', 'COMPANY', TRUE, 'ACTIVE'),
    ('00000000-0000-0000-0001-000000000008', NULL, 'CUSTOMER', 'Customer', 'External customer portal identity with zero internal company permissions', 'CUSTOMER_PORTAL', TRUE, 'ACTIVE')
ON CONFLICT (role_code) WHERE company_id IS NULL DO NOTHING;

-- 2. Seed Canonical Permission Catalog
INSERT INTO permissions (id, permission_code, permission_name, description, module_name, permission_scope)
VALUES
    -- Platform permissions
    ('00000000-0000-0000-0002-000000000001', 'PLATFORM_COMPANY_VIEW', 'View Platform Companies', 'List and view companies across the platform', 'tenant', 'PLATFORM'),
    ('00000000-0000-0000-0002-000000000002', 'PLATFORM_COMPANY_CREATE', 'Create Platform Companies', 'Onboard new tenant companies on the platform', 'tenant', 'PLATFORM'),
    ('00000000-0000-0000-0002-000000000003', 'PLATFORM_COMPANY_UPDATE', 'Update Platform Companies', 'Update company status and platform-level profile fields', 'tenant', 'PLATFORM'),
    ('00000000-0000-0000-0002-000000000004', 'PLATFORM_USER_VIEW', 'View Platform Users', 'Inspect platform user accounts', 'identity', 'PLATFORM'),
    ('00000000-0000-0000-0002-000000000005', 'PLATFORM_USER_MANAGE', 'Manage Platform Users', 'Activate, suspend, or manage global user accounts', 'identity', 'PLATFORM'),
    ('00000000-0000-0000-0002-000000000006', 'PLATFORM_AUDIT_VIEW', 'View Platform Audit Logs', 'Read platform-wide and cross-tenant audit records', 'audit', 'PLATFORM'),
    ('00000000-0000-0000-0002-000000000007', 'PLATFORM_SUPPORT_ACCESS', 'Platform Support Access', 'Request and use justified, time-limited support inspection of company data', 'tenant', 'PLATFORM'),
    ('00000000-0000-0000-0002-000000000008', 'PLATFORM_CONFIG_MANAGE', 'Manage Platform Configuration', 'Configure platform-level operational settings', 'tenant', 'PLATFORM'),

    -- Company, Organization, Identity & Governance permissions
    ('00000000-0000-0000-0002-000000000101', 'COMPANY_VIEW', 'View Company Overview', 'View company profile and operational overview', 'tenant', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000102', 'COMPANY_SETTINGS_MANAGE', 'Manage Company Settings', 'Update company settings and policies', 'tenant', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000103', 'BRANCH_VIEW', 'View Branches', 'View authorized company branches', 'organization', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000104', 'BRANCH_MANAGE', 'Manage Branches', 'Create and update company branches', 'organization', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000105', 'WAREHOUSE_VIEW', 'View Warehouses', 'View authorized company warehouses', 'organization', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000106', 'WAREHOUSE_MANAGE', 'Manage Warehouses', 'Create and update company warehouses', 'organization', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000107', 'LOCATION_ASSIGNMENT_VIEW', 'View Location Assignments', 'View branch and warehouse scope assignments', 'organization', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000108', 'LOCATION_ASSIGNMENT_MANAGE', 'Manage Location Assignments', 'Assign and remove branch and warehouse scopes for memberships', 'organization', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000109', 'USER_VIEW', 'View Company Users', 'List and inspect company users and memberships', 'identity', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000110', 'USER_INVITE', 'Invite Employees', 'Invite and revoke employee invitations for the company', 'identity', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000111', 'USER_MANAGE', 'Manage Company Users', 'Create, update, activate, and deactivate company users and memberships', 'identity', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000112', 'ROLE_VIEW', 'View Roles', 'View system and custom company roles', 'tenant', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000113', 'ROLE_MANAGE', 'Manage Roles', 'Create custom company roles and assign company roles to memberships', 'tenant', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000114', 'PERMISSION_VIEW', 'View Permissions', 'View company-level permission catalog', 'tenant', 'COMPANY'),

    -- Catalog, Suppliers & Procurement
    ('00000000-0000-0000-0002-000000000115', 'PRODUCT_VIEW', 'View Products', 'View products and variants', 'catalog', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000116', 'PRODUCT_CREATE', 'Create Products', 'Create products and variants', 'catalog', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000117', 'PRODUCT_UPDATE', 'Update Products', 'Update products and variants', 'catalog', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000118', 'SUPPLIER_VIEW', 'View Suppliers', 'View supplier profiles', 'supplier', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000119', 'SUPPLIER_MANAGE', 'Manage Suppliers', 'Create and update suppliers', 'supplier', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000120', 'PURCHASE_ORDER_VIEW', 'View Purchase Orders', 'View purchase orders', 'procurement', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000121', 'PURCHASE_ORDER_CREATE', 'Create Purchase Orders', 'Create and submit purchase orders', 'procurement', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000122', 'PURCHASE_ORDER_APPROVE', 'Approve Purchase Orders', 'Approve purchase orders', 'procurement', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000123', 'GOODS_RECEIPT_CREATE', 'Create Goods Receipts', 'Receive purchased goods into assigned warehouses', 'procurement', 'COMPANY'),

    -- Inventory
    ('00000000-0000-0000-0002-000000000124', 'INVENTORY_VIEW', 'View Inventory', 'View inventory balances and movements', 'inventory', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000125', 'INVENTORY_ADJUST', 'Adjust Inventory', 'Create and approve stock adjustments', 'inventory', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000126', 'INVENTORY_COUNT', 'Perform Stock Counts', 'Create and execute warehouse stock counts', 'inventory', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000127', 'STOCK_TRANSFER_CREATE', 'Create Stock Transfers', 'Initiate stock transfers between warehouses', 'inventory', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000128', 'STOCK_TRANSFER_DISPATCH', 'Dispatch Stock Transfers', 'Dispatch transfers from assigned source warehouses', 'inventory', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000129', 'STOCK_TRANSFER_RECEIVE', 'Receive Stock Transfers', 'Receive transfers at assigned destination warehouses', 'inventory', 'COMPANY'),

    -- Customers, Sales Orders, Fulfillment & Delivery
    ('00000000-0000-0000-0002-000000000130', 'CUSTOMER_VIEW', 'View Customers', 'View company customer records', 'customer', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000131', 'CUSTOMER_MANAGE', 'Manage Customers', 'Create and update company customer records', 'customer', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000132', 'ORDER_VIEW', 'View Sales Orders', 'View sales orders within authorized scope', 'order', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000133', 'ORDER_CREATE', 'Create Sales Orders', 'Create staff sales orders', 'order', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000134', 'ORDER_CONFIRM', 'Confirm Sales Orders', 'Reserve stock and confirm sales orders', 'order', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000135', 'ORDER_CANCEL', 'Cancel Sales Orders', 'Cancel eligible sales orders', 'order', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000136', 'FULFILLMENT_MANAGE', 'Manage Fulfillment', 'Pick, pack, and dispatch orders', 'fulfillment', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000137', 'DELIVERY_VIEW', 'View Deliveries', 'View delivery records within scope', 'delivery', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000138', 'DELIVERY_MANAGE', 'Manage Deliveries', 'Create and assign deliveries', 'delivery', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000139', 'DELIVERY_ASSIGNED_UPDATE', 'Update Assigned Deliveries', 'Update status and record outcomes for assigned deliveries', 'delivery', 'COMPANY'),

    -- Payments, Refunds, Reporting & Audit
    ('00000000-0000-0000-0002-000000000140', 'PAYMENT_VIEW', 'View Payments', 'View payment records and order balances', 'payment', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000141', 'PAYMENT_RECORD', 'Record Payments', 'Record externally received customer payments', 'payment', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000142', 'PAYMENT_ALLOCATE', 'Allocate Payments', 'Allocate payments to company orders', 'payment', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000143', 'REFUND_VIEW', 'View Refunds', 'View return and refund records', 'returns', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000144', 'REFUND_CREATE', 'Create Refund Requests', 'Record return and refund requests', 'returns', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000145', 'REFUND_APPROVE', 'Approve Refunds', 'Approve and record refund settlements', 'returns', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000146', 'REPORT_VIEW', 'View Reports', 'View reports within authorized company and location scope', 'reporting', 'COMPANY'),
    ('00000000-0000-0000-0002-000000000147', 'AUDIT_VIEW', 'View Company Audit Events', 'Read company audit logs', 'audit', 'COMPANY')
ON CONFLICT (permission_code) DO NOTHING;

-- 3. Seed Role-Permission Baseline Mappings

-- SUPER_ADMINISTRATOR: platform-only permissions
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_scope = 'PLATFORM'
WHERE r.role_code = 'SUPER_ADMINISTRATOR' AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- COMPANY_OWNER: all company-scoped permissions
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_scope = 'COMPANY'
WHERE r.role_code = 'COMPANY_OWNER' AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- COMPANY_ADMINISTRATOR: all company-scoped permissions
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_scope = 'COMPANY'
WHERE r.role_code = 'COMPANY_ADMINISTRATOR' AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- BRANCH_WAREHOUSE_MANAGER: assigned location supervision & operational oversight
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code IN (
    'COMPANY_VIEW',
    'BRANCH_VIEW',
    'WAREHOUSE_VIEW',
    'LOCATION_ASSIGNMENT_VIEW',
    'PRODUCT_VIEW',
    'SUPPLIER_VIEW',
    'PURCHASE_ORDER_VIEW',
    'PURCHASE_ORDER_CREATE',
    'GOODS_RECEIPT_CREATE',
    'INVENTORY_VIEW',
    'INVENTORY_ADJUST',
    'INVENTORY_COUNT',
    'STOCK_TRANSFER_CREATE',
    'STOCK_TRANSFER_DISPATCH',
    'STOCK_TRANSFER_RECEIVE',
    'ORDER_VIEW',
    'ORDER_CONFIRM',
    'FULFILLMENT_MANAGE',
    'DELIVERY_VIEW',
    'REPORT_VIEW',
    'AUDIT_VIEW'
)
WHERE r.role_code = 'BRANCH_WAREHOUSE_MANAGER' AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- WAREHOUSE_STAFF: warehouse & stock operations in assigned warehouses
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code IN (
    'WAREHOUSE_VIEW',
    'PRODUCT_VIEW',
    'GOODS_RECEIPT_CREATE',
    'INVENTORY_VIEW',
    'INVENTORY_ADJUST',
    'INVENTORY_COUNT',
    'STOCK_TRANSFER_CREATE',
    'STOCK_TRANSFER_DISPATCH',
    'STOCK_TRANSFER_RECEIVE',
    'FULFILLMENT_MANAGE',
    'REPORT_VIEW'
)
WHERE r.role_code = 'WAREHOUSE_STAFF' AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- SALES_STAFF_CASHIER: sales orders, customers, and payment recording
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code IN (
    'PRODUCT_VIEW',
    'INVENTORY_VIEW',
    'CUSTOMER_VIEW',
    'CUSTOMER_MANAGE',
    'ORDER_VIEW',
    'ORDER_CREATE',
    'ORDER_CONFIRM',
    'ORDER_CANCEL',
    'DELIVERY_VIEW',
    'PAYMENT_VIEW',
    'PAYMENT_RECORD',
    'PAYMENT_ALLOCATE',
    'REFUND_VIEW',
    'REFUND_CREATE',
    'REPORT_VIEW'
)
WHERE r.role_code = 'SALES_STAFF_CASHIER' AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- DELIVERY_PERSONNEL: assigned delivery operations only
INSERT INTO role_permissions (id, role_id, permission_id)
SELECT gen_random_uuid(), r.id, p.id
FROM roles r
JOIN permissions p ON p.permission_code IN (
    'ORDER_VIEW',
    'DELIVERY_VIEW',
    'DELIVERY_ASSIGNED_UPDATE'
)
WHERE r.role_code = 'DELIVERY_PERSONNEL' AND r.company_id IS NULL
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- CUSTOMER receives zero internal company or platform permissions (portal isolated).

SELECT set_config('app.rls_scope', '', true);

