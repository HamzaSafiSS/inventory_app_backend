package com.company.inventory.fulfillment.infrastructure;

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
class Phase11RlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesRlsCompositeFksBoundsAndAppendOnlyTriggerAcrossPhase11Tables() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();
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
        UUID fulfillmentA = UUID.randomUUID();
        UUID pickingTaskA = UUID.randomUUID();
        UUID pickingTaskItemA = UUID.randomUUID();
        UUID packingRecordA = UUID.randomUUID();
        UUID dispatchRecordA = UUID.randomUUID();
        UUID historyA = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P11 Co A', 'ETB', 'en', 'ACTIVE')",
                        companyA, "P11A-" + shortId(companyA)
                );
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P11 Co B', 'ETB', 'en', 'ACTIVE')",
                        companyB, "P11B-" + shortId(companyB)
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
                        "INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'P11 Cat A', 'ACTIVE')",
                        categoryA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'pcs', 'ACTIVE')",
                        uomA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'P11 Product', 'ACTIVE')",
                        productA, companyA, categoryA
                );
                jdbcTemplate.update(
                        "INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, unit_of_measure_id, status) VALUES (?, ?, ?, ?, 'Default', 100.0000, ?, 'ACTIVE')",
                        variantA, companyA, productA, "SKU-P11-" + shortId(variantA), uomA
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
                        "INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, customer_name_snapshot, total_payable_amount, outstanding_balance, status) VALUES (?, ?, 'SO-P11-A', 'INTERNAL_STAFF', ?, 'Cust A', 500.0000, 500.0000, 'PROCESSING')",
                        orderA, companyA, customerA
                );
                jdbcTemplate.update(
                        "INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, customer_name_snapshot, total_payable_amount, outstanding_balance, status) VALUES (?, ?, 'SO-P11-B', 'INTERNAL_STAFF', ?, 'Cust B', 500.0000, 500.0000, 'CONFIRMED')",
                        orderB, companyB, customerB
                );
                jdbcTemplate.update(
                        "INSERT INTO sales_order_items (id, company_id, sales_order_id, product_variant_id, warehouse_id, sku_snapshot, product_name_snapshot, variant_name_snapshot, ordered_quantity, unit_price, discount_type, line_subtotal, line_net_amount) VALUES (?, ?, ?, ?, ?, 'SKU-P11', 'P11 Product', 'Default', 5.0000, 100.0000, 'NONE', 500.0000, 500.0000)",
                        orderItemA, companyA, orderA, variantA, warehouseA
                );

                jdbcTemplate.update(
                        "INSERT INTO fulfillments (id, company_id, fulfillment_number, sales_order_id, warehouse_id, status) VALUES (?, ?, 'FUL-P11-A', ?, ?, 'DISPATCHED')",
                        fulfillmentA, companyA, orderA, warehouseA
                );
                jdbcTemplate.update(
                        "INSERT INTO picking_tasks (id, company_id, fulfillment_id, picking_status) VALUES (?, ?, ?, 'COMPLETED')",
                        pickingTaskA, companyA, fulfillmentA
                );
                jdbcTemplate.update(
                        "INSERT INTO picking_task_items (id, company_id, picking_task_id, fulfillment_id, order_item_id, product_variant_id, sku_snapshot, requested_quantity, picked_quantity, packed_quantity, dispatched_quantity, picking_status) VALUES (?, ?, ?, ?, ?, ?, 'SKU-P11', 5.0000, 5.0000, 5.0000, 5.0000, 'PICKED')",
                        pickingTaskItemA, companyA, pickingTaskA, fulfillmentA, orderItemA, variantA
                );
                jdbcTemplate.update(
                        "INSERT INTO packing_records (id, company_id, fulfillment_id, package_reference, packing_status) VALUES (?, ?, ?, 'PKG-1', 'PACKED')",
                        packingRecordA, companyA, fulfillmentA
                );
                jdbcTemplate.update(
                        "INSERT INTO dispatch_records (id, company_id, fulfillment_id, dispatch_number, total_dispatched_quantity) VALUES (?, ?, ?, 'DSP-P11-A', 5.0000)",
                        dispatchRecordA, companyA, fulfillmentA
                );
                jdbcTemplate.update(
                        "INSERT INTO fulfillment_status_history (id, company_id, fulfillment_id, to_status, actor_type) VALUES (?, ?, ?, 'PENDING', 'INTERNAL_USER')",
                        historyA, companyA, fulfillmentA
                );
            });

            // Composite FK blocks cross-company order/warehouse references
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO fulfillments (id, company_id, fulfillment_number, sales_order_id, warehouse_id, status) VALUES (?, ?, 'FUL-XCOMP', ?, ?, 'PENDING')",
                        UUID.randomUUID(), companyA, orderB, warehouseA
                );
            })).isInstanceOf(DataAccessException.class);

            // DB CHECK bounds enforce picked <= requested, packed <= picked, dispatched <= packed
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "UPDATE picking_task_items SET picked_quantity = 6.0000 WHERE id = ?",
                        pickingTaskItemA
                );
            })).isInstanceOf(DataAccessException.class);

            // Append-only trigger blocks UPDATE and DELETE on fulfillment_status_history
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("UPDATE fulfillment_status_history SET reason = 'tampered' WHERE id = ?", historyA);
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("DELETE FROM fulfillment_status_history WHERE id = ?", historyA);
            })).isInstanceOf(DataAccessException.class);

            // FORCE RLS isolates all 6 Phase 11 tables from Company B
            Integer visibleToB = transactionTemplate.execute(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
                int f = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM fulfillments WHERE fulfillment_number = 'FUL-P11-A'", Integer.class);
                int pt = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM picking_tasks WHERE id = ?", Integer.class, pickingTaskA);
                int pti = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM picking_task_items WHERE id = ?", Integer.class, pickingTaskItemA);
                int pr = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM packing_records WHERE id = ?", Integer.class, packingRecordA);
                int dr = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM dispatch_records WHERE id = ?", Integer.class, dispatchRecordA);
                int h = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM fulfillment_status_history WHERE id = ?", Integer.class, historyA);
                return f + pt + pti + pr + dr + h;
            });
            assertThat(visibleToB).isZero();
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.execute("ALTER TABLE fulfillment_status_history DISABLE TRIGGER trg_fulfillment_status_history_immutable");
                jdbcTemplate.update("DELETE FROM fulfillment_status_history WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.execute("ALTER TABLE fulfillment_status_history ENABLE TRIGGER trg_fulfillment_status_history_immutable");

                jdbcTemplate.update("DELETE FROM dispatch_records WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM packing_records WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM picking_task_items WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM picking_tasks WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM fulfillments WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM sales_order_items WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM sales_orders WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM customers WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM product_variants WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM products WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM categories WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM units_of_measure WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM warehouses WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM branches WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM companies WHERE id IN (?, ?)", companyA, companyB);
            });
        }
    }

    private String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}

