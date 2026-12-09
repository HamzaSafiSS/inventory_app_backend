package com.company.inventory.procurement.infrastructure;

import com.company.inventory.testing.PostgresRepositoryTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@PostgresRepositoryTest
class Phase9RlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesRlsAppendOnlyTriggerOverReceiptConstraintAndTenantForeignKeysAcrossPhase9Tables() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();
        UUID branchA = UUID.randomUUID();
        UUID branchB = UUID.randomUUID();
        UUID warehouseA = UUID.randomUUID();
        UUID warehouseB = UUID.randomUUID();
        UUID supplierA = UUID.randomUUID();
        UUID supplierB = UUID.randomUUID();
        UUID categoryA = UUID.randomUUID();
        UUID categoryB = UUID.randomUUID();
        UUID uomA = UUID.randomUUID();
        UUID uomB = UUID.randomUUID();
        UUID productA = UUID.randomUUID();
        UUID productB = UUID.randomUUID();
        UUID variantA = UUID.randomUUID();
        UUID variantB = UUID.randomUUID();
        UUID poA = UUID.randomUUID();
        UUID poB = UUID.randomUUID();
        UUID poItemA = UUID.randomUUID();
        UUID grnA = UUID.randomUUID();
        UUID approvalHistoryA = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P9 Co A', 'ETB', 'en', 'ACTIVE')",
                        companyA, "P9A-" + shortId(companyA));
                jdbcTemplate.update("INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P9 Co B', 'ETB', 'en', 'ACTIVE')",
                        companyB, "P9B-" + shortId(companyB));
                jdbcTemplate.update("INSERT INTO branches (id, company_id, branch_code, branch_name, status) VALUES (?, ?, 'BR-A', 'Branch A', 'ACTIVE')", branchA, companyA);
                jdbcTemplate.update("INSERT INTO branches (id, company_id, branch_code, branch_name, status) VALUES (?, ?, 'BR-B', 'Branch B', 'ACTIVE')", branchB, companyB);
                jdbcTemplate.update("INSERT INTO warehouses (id, company_id, branch_id, warehouse_code, warehouse_name, status) VALUES (?, ?, ?, 'WH-A', 'Wh A', 'ACTIVE')", warehouseA, companyA, branchA);
                jdbcTemplate.update("INSERT INTO warehouses (id, company_id, branch_id, warehouse_code, warehouse_name, status) VALUES (?, ?, ?, 'WH-B', 'Wh B', 'ACTIVE')", warehouseB, companyB, branchB);
                jdbcTemplate.update("INSERT INTO suppliers (id, company_id, supplier_code, supplier_name, status) VALUES (?, ?, 'SUP-A', 'Supplier A', 'ACTIVE')", supplierA, companyA);
                jdbcTemplate.update("INSERT INTO suppliers (id, company_id, supplier_code, supplier_name, status) VALUES (?, ?, 'SUP-B', 'Supplier B', 'ACTIVE')", supplierB, companyB);
                jdbcTemplate.update("INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'Cat A', 'ACTIVE')", categoryA, companyA);
                jdbcTemplate.update("INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'Cat B', 'ACTIVE')", categoryB, companyB);
                jdbcTemplate.update("INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'PCS', 'ACTIVE')", uomA, companyA);
                jdbcTemplate.update("INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'PCS', 'ACTIVE')", uomB, companyB);
                jdbcTemplate.update("INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'Prod A', 'ACTIVE')", productA, companyA, categoryA);
                jdbcTemplate.update("INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'Prod B', 'ACTIVE')", productB, companyB, categoryB);
                jdbcTemplate.update("INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, currency, unit_of_measure_id, status) VALUES (?, ?, ?, 'SKU-P9A', 'Var A', 100.0000, 'ETB', ?, 'ACTIVE')", variantA, companyA, productA, uomA);
                jdbcTemplate.update("INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, currency, unit_of_measure_id, status) VALUES (?, ?, ?, 'SKU-P9B', 'Var B', 100.0000, 'ETB', ?, 'ACTIVE')", variantB, companyB, productB, uomB);

                jdbcTemplate.update("INSERT INTO purchase_orders (id, company_id, po_number, supplier_id, warehouse_id, supplier_name_snapshot, currency, subtotal_amount, total_amount, status) VALUES (?, ?, 'PO-P9-A', ?, ?, 'Supplier A', 'ETB', 1000.0000, 1000.0000, 'APPROVED')",
                        poA, companyA, supplierA, warehouseA);
                jdbcTemplate.update("INSERT INTO purchase_orders (id, company_id, po_number, supplier_id, warehouse_id, supplier_name_snapshot, currency, subtotal_amount, total_amount, status) VALUES (?, ?, 'PO-P9-B', ?, ?, 'Supplier B', 'ETB', 500.0000, 500.0000, 'APPROVED')",
                        poB, companyB, supplierB, warehouseB);
                jdbcTemplate.update("INSERT INTO purchase_order_items (id, company_id, purchase_order_id, product_variant_id, sku_snapshot, product_name_snapshot, variant_name_snapshot, ordered_quantity, received_quantity, unit_price, line_total) VALUES (?, ?, ?, ?, 'SKU-P9A', 'Prod A', 'Var A', 10.0000, 4.0000, 100.0000, 1000.0000)",
                        poItemA, companyA, poA, variantA);
                jdbcTemplate.update("INSERT INTO goods_receipts (id, company_id, receipt_number, purchase_order_id, supplier_id, warehouse_id, inspection_status) VALUES (?, ?, 'GRN-P9-A', ?, ?, ?, 'ACCEPTED')",
                        grnA, companyA, poA, supplierA, warehouseA);
                jdbcTemplate.update("INSERT INTO procurement_approval_history (id, company_id, document_type, document_id, action, actor_type) VALUES (?, ?, 'PURCHASE_ORDER', ?, 'APPROVED', 'INTERNAL_USER')",
                        approvalHistoryA, companyA, poA);
            });

            // Tenant-aware composite FK rejects referencing Company B's supplier on Company A's PO
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("INSERT INTO purchase_orders (id, company_id, po_number, supplier_id, warehouse_id, supplier_name_snapshot) VALUES (?, ?, 'PO-CROSS', ?, ?, 'Cross')",
                        UUID.randomUUID(), companyA, supplierB, warehouseA);
            })).isInstanceOf(DataAccessException.class);

            // DB check constraint prevents received_quantity > ordered_quantity
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("UPDATE purchase_order_items SET received_quantity = 12 WHERE id = ?", poItemA);
            })).isInstanceOf(DataAccessException.class);

            // Append-only trigger rejects UPDATE and DELETE on procurement_approval_history
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("UPDATE procurement_approval_history SET decision_notes = 'tampered' WHERE id = ?", approvalHistoryA);
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("DELETE FROM procurement_approval_history WHERE id = ?", approvalHistoryA);
            })).isInstanceOf(DataAccessException.class);

            // PostgreSQL RLS isolates Company A and Company B procurement rows
            Integer visibleOrdersToB = transactionTemplate.execute(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
                return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM purchase_orders WHERE po_number = 'PO-P9-A'", Integer.class);
            });
            assertThat(visibleOrdersToB).isZero();

            Integer visibleReceiptsToB = transactionTemplate.execute(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
                return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM goods_receipts WHERE receipt_number = 'GRN-P9-A'", Integer.class);
            });
            assertThat(visibleReceiptsToB).isZero();
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.execute("ALTER TABLE procurement_approval_history DISABLE TRIGGER trg_procurement_approval_history_immutable");
                jdbcTemplate.update("DELETE FROM procurement_approval_history WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.execute("ALTER TABLE procurement_approval_history ENABLE TRIGGER trg_procurement_approval_history_immutable");
                jdbcTemplate.update("DELETE FROM goods_receipt_items WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM goods_receipts WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM purchase_order_items WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM purchase_orders WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM product_variants WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM products WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM units_of_measure WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM categories WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM suppliers WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM warehouses WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM branches WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM companies WHERE id IN (?, ?)", companyA, companyB);
            });
        }
    }

    private String shortId(UUID id) {
        return id.toString().substring(0, 6);
    }
}

