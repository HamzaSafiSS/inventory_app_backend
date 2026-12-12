package com.company.inventory.returns.infrastructure;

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
class Phase13RlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesRlsCompositeFksQuantityAndAmountBoundsUniqueReferencesAndAppendOnlyInspections() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();
        UUID userA = UUID.randomUUID();
        UUID membershipA = UUID.randomUUID();
        UUID branchA = UUID.randomUUID();
        UUID branchB = UUID.randomUUID();
        UUID warehouseA = UUID.randomUUID();
        UUID warehouseB = UUID.randomUUID();
        UUID categoryA = UUID.randomUUID();
        UUID uomA = UUID.randomUUID();
        UUID productA = UUID.randomUUID();
        UUID variantA = UUID.randomUUID();
        UUID customerA = UUID.randomUUID();
        UUID customerB = UUID.randomUUID();
        UUID orderA = UUID.randomUUID();
        UUID orderB = UUID.randomUUID();
        UUID orderItemA = UUID.randomUUID();
        UUID returnRequestA = UUID.randomUUID();
        UUID returnItemA = UUID.randomUUID();
        UUID inspectionA = UUID.randomUUID();
        UUID refundA = UUID.randomUUID();
        UUID refundItemA = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P13 Co A', 'ETB', 'en', 'ACTIVE')",
                        companyA, "P13A-" + shortId(companyA)
                );
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P13 Co B', 'ETB', 'en', 'ACTIVE')",
                        companyB, "P13B-" + shortId(companyB)
                );
                jdbcTemplate.update(
                        "INSERT INTO users (id, full_name, email, password_hash, account_status, is_email_verified, is_phone_verified, failed_login_attempts) VALUES (?, 'Returns Staff A', ?, 'hash', 'ACTIVE', true, false, 0)",
                        userA, "p13-rls-" + shortId(userA) + "@test.et"
                );
                jdbcTemplate.update(
                        "INSERT INTO memberships (id, company_id, user_id, status, joined_at) VALUES (?, ?, ?, 'ACTIVE', CURRENT_TIMESTAMP)",
                        membershipA, companyA, userA
                );
                jdbcTemplate.update(
                        "INSERT INTO branches (id, company_id, branch_code, branch_name, status) VALUES (?, ?, 'BR-A', 'Branch A', 'ACTIVE')",
                        branchA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO branches (id, company_id, branch_code, branch_name, status) VALUES (?, ?, 'BR-B', 'Branch B', 'ACTIVE')",
                        branchB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO warehouses (id, company_id, branch_id, warehouse_code, warehouse_name, status) VALUES (?, ?, ?, 'WH-A', 'Warehouse A', 'ACTIVE')",
                        warehouseA, companyA, branchA
                );
                jdbcTemplate.update(
                        "INSERT INTO warehouses (id, company_id, branch_id, warehouse_code, warehouse_name, status) VALUES (?, ?, ?, 'WH-B', 'Warehouse B', 'ACTIVE')",
                        warehouseB, companyB, branchB
                );
                jdbcTemplate.update(
                        "INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'P13 Cat A', 'ACTIVE')",
                        categoryA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'pcs', 'ACTIVE')",
                        uomA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'P13 Product', 'ACTIVE')",
                        productA, companyA, categoryA
                );
                jdbcTemplate.update(
                        "INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, unit_of_measure_id, status) VALUES (?, ?, ?, ?, 'Default', 100.0000, ?, 'ACTIVE')",
                        variantA, companyA, productA, "SKU-P13-" + shortId(variantA), uomA
                );
                jdbcTemplate.update(
                        "INSERT INTO customers (id, company_id, customer_type, customer_name, status) VALUES (?, ?, 'INDIVIDUAL', 'Cust A', 'ACTIVE')",
                        customerA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO customers (id, company_id, customer_type, customer_name, status) VALUES (?, ?, 'INDIVIDUAL', 'Cust B', 'ACTIVE')",
                        customerB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, customer_name_snapshot, total_payable_amount, outstanding_balance, status) VALUES (?, ?, 'SO-P13-A', 'INTERNAL_STAFF', ?, 'Cust A', 500.0000, 200.0000, 'DELIVERED')",
                        orderA, companyA, customerA
                );
                jdbcTemplate.update(
                        "INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, customer_name_snapshot, total_payable_amount, outstanding_balance, status) VALUES (?, ?, 'SO-P13-B', 'INTERNAL_STAFF', ?, 'Cust B', 500.0000, 500.0000, 'DISPATCHED')",
                        orderB, companyB, customerB
                );
                jdbcTemplate.update(
                        "INSERT INTO sales_order_items (id, company_id, sales_order_id, product_variant_id, warehouse_id, sku_snapshot, product_name_snapshot, variant_name_snapshot, ordered_quantity, dispatched_quantity, delivered_quantity, returned_quantity, unit_price, discount_type, line_subtotal, line_net_amount) VALUES (?, ?, ?, ?, ?, 'SKU-P13', 'P13 Product', 'Default', 5.0000, 5.0000, 5.0000, 0.0000, 100.0000, 'NONE', 500.0000, 500.0000)",
                        orderItemA, companyA, orderA, variantA, warehouseA
                );
                jdbcTemplate.update(
                        "INSERT INTO return_requests (id, company_id, sales_order_id, customer_id, return_number, order_number_snapshot, customer_name_snapshot, return_reason) VALUES (?, ?, ?, ?, 'RET-P13-A', 'SO-P13-A', 'Cust A', 'Damaged on arrival')",
                        returnRequestA, companyA, orderA, customerA
                );
                jdbcTemplate.update(
                        "INSERT INTO return_items (id, company_id, return_request_id, sales_order_item_id, product_variant_id, receiving_warehouse_id, sku_snapshot, product_name_snapshot, variant_name_snapshot, requested_quantity, approved_quantity) VALUES (?, ?, ?, ?, ?, ?, 'SKU-P13', 'P13 Product', 'Default', 2.0000, 2.0000)",
                        returnItemA, companyA, returnRequestA, orderItemA, variantA, warehouseA
                );
                jdbcTemplate.update(
                        "INSERT INTO return_inspections (id, company_id, return_item_id, disposition, accepted_quantity, inspected_at) VALUES (?, ?, ?, 'RESTOCK', 2.0000, CURRENT_TIMESTAMP)",
                        inspectionA, companyA, returnItemA
                );
                jdbcTemplate.update(
                        "INSERT INTO refunds (id, company_id, return_request_id, sales_order_id, refund_reference, refund_amount) VALUES (?, ?, ?, ?, 'RFD-P13-A', 200.0000)",
                        refundA, companyA, returnRequestA, orderA
                );
                jdbcTemplate.update(
                        "INSERT INTO refund_items (id, company_id, refund_id, return_item_id, quantity, product_amount, refund_amount) VALUES (?, ?, ?, ?, 2.0000, 200.0000, 200.0000)",
                        refundItemA, companyA, refundA, returnItemA
                );
            });

            // Composite FK blocks Company A's return from referencing Company B's order
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO return_requests (id, company_id, sales_order_id, customer_id, return_number, order_number_snapshot, customer_name_snapshot, return_reason) VALUES (?, ?, ?, ?, 'RET-XCOMP', 'SO-P13-B', 'Cust B', 'Cross company')",
                        UUID.randomUUID(), companyA, orderB, customerB
                );
            })).isInstanceOf(DataAccessException.class);

            // Unique return number within a company
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO return_requests (id, company_id, sales_order_id, customer_id, return_number, order_number_snapshot, customer_name_snapshot, return_reason) VALUES (?, ?, ?, ?, 'RET-P13-A', 'SO-P13-A', 'Cust A', 'Duplicate')",
                        UUID.randomUUID(), companyA, orderA, customerA
                );
            })).isInstanceOf(DataAccessException.class);

            // Unique refund reference within a company
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO refunds (id, company_id, return_request_id, sales_order_id, refund_reference, refund_amount) VALUES (?, ?, ?, ?, 'RFD-P13-A', 50.0000)",
                        UUID.randomUUID(), companyA, returnRequestA, orderA
                );
            })).isInstanceOf(DataAccessException.class);

            // Returned quantity ceil at dispatched quantity
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("UPDATE sales_order_items SET returned_quantity = 6.0000 WHERE id = ?", orderItemA);
            })).isInstanceOf(DataAccessException.class);

            // Disposition totals must equal received quantity
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "UPDATE return_items SET received_quantity = 2.0000, restocked_quantity = 1.0000 WHERE id = ?",
                        returnItemA
                );
            })).isInstanceOf(DataAccessException.class);

            // Refund amounts must be positive and non-negative by line
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO refunds (id, company_id, return_request_id, sales_order_id, refund_reference, refund_amount) VALUES (?, ?, ?, ?, 'RFD-NEGATIVE', 0.0000)",
                        UUID.randomUUID(), companyA, returnRequestA, orderA
                );
            })).isInstanceOf(DataAccessException.class);

            // Append-only trigger blocks UPDATE and DELETE on return_inspections
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("UPDATE return_inspections SET inspection_notes = 'tampered' WHERE id = ?", inspectionA);
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("DELETE FROM return_inspections WHERE id = ?", inspectionA);
            })).isInstanceOf(DataAccessException.class);

            // FORCE RLS isolates all 5 Phase 13 tables from Company B
            Integer visibleToB = transactionTemplate.execute(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
                int rr = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM return_requests WHERE id = ?", Integer.class, returnRequestA);
                int ri = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM return_items WHERE id = ?", Integer.class, returnItemA);
                int ins = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM return_inspections WHERE id = ?", Integer.class, inspectionA);
                int ref = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM refunds WHERE id = ?", Integer.class, refundA);
                int refItem = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM refund_items WHERE id = ?", Integer.class, refundItemA);
                return rr + ri + ins + ref + refItem;
            });
            assertThat(visibleToB).isZero();
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.execute("ALTER TABLE return_inspections DISABLE TRIGGER trg_return_inspections_immutable");
                jdbcTemplate.update("DELETE FROM return_inspections WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.execute("ALTER TABLE return_inspections ENABLE TRIGGER trg_return_inspections_immutable");

                jdbcTemplate.update("DELETE FROM refund_items WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM refunds WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM return_items WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM return_requests WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM sales_order_items WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM sales_orders WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM customers WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM product_variants WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM products WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM categories WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM units_of_measure WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM warehouses WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM branches WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM memberships WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM users WHERE id = ?", userA);
                jdbcTemplate.update("DELETE FROM companies WHERE id IN (?, ?)", companyA, companyB);
            });
        }
    }

    private String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}
