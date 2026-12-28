-- Read-Only Inspection Script for Legacy Procurement & Supplier Data
-- Execute manually against target environments BEFORE applying V17__remove_procurement_and_add_stock_in.sql.
-- This script performs NO modifications and NO destructive operations.

BEGIN;
SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true);

SELECT table_name, row_count
FROM (
    SELECT 'suppliers' AS table_name, COUNT(*) AS row_count FROM suppliers
    UNION ALL SELECT 'supplier_contacts', COUNT(*) FROM supplier_contacts
    UNION ALL SELECT 'supplier_products', COUNT(*) FROM supplier_products
    UNION ALL SELECT 'company_procurement_policies', COUNT(*) FROM company_procurement_policies
    UNION ALL SELECT 'purchase_requests', COUNT(*) FROM purchase_requests
    UNION ALL SELECT 'purchase_request_items', COUNT(*) FROM purchase_request_items
    UNION ALL SELECT 'purchase_orders', COUNT(*) FROM purchase_orders
    UNION ALL SELECT 'purchase_order_items', COUNT(*) FROM purchase_order_items
    UNION ALL SELECT 'procurement_approval_history', COUNT(*) FROM procurement_approval_history
    UNION ALL SELECT 'goods_receipts', COUNT(*) FROM goods_receipts
    UNION ALL SELECT 'goods_receipt_items', COUNT(*) FROM goods_receipt_items
    UNION ALL SELECT 'fifo_cost_layers (GOODS_RECEIPT)', COUNT(*) FROM fifo_cost_layers WHERE source_type = 'GOODS_RECEIPT'
    UNION ALL SELECT 'inventory_movements (GOODS_RECEIPT/MANUAL_RECEIPT)', COUNT(*) FROM inventory_movements WHERE reference_type IN ('GOODS_RECEIPT', 'MANUAL_RECEIPT')
    UNION ALL SELECT 'notifications (PROCUREMENT_*)', COUNT(*) FROM notifications WHERE notification_type LIKE 'PROCUREMENT_%'
) counts
ORDER BY table_name;

COMMIT;

