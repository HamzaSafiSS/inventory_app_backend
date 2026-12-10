package com.company.inventory.delivery.infrastructure;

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
class Phase12RlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesRlsCompositeFksUniqueActiveDeliveryBoundsAndAppendOnlyTrigger() {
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
        UUID fulfillmentA = UUID.randomUUID();
        UUID deliveryA = UUID.randomUUID();
        UUID assignmentA = UUID.randomUUID();
        UUID attemptA = UUID.randomUUID();
        UUID podA = UUID.randomUUID();
        UUID historyA = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P12 Co A', 'ETB', 'en', 'ACTIVE')",
                        companyA, "P12A-" + shortId(companyA)
                );
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P12 Co B', 'ETB', 'en', 'ACTIVE')",
                        companyB, "P12B-" + shortId(companyB)
                );
                jdbcTemplate.update(
                        "INSERT INTO users (id, full_name, email, password_hash, account_status, is_email_verified, is_phone_verified, failed_login_attempts) VALUES (?, 'Driver A', ?, 'hash', 'ACTIVE', true, false, 0)",
                        userA, "p12-rls-" + shortId(userA) + "@test.et"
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
                        "INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'P12 Cat A', 'ACTIVE')",
                        categoryA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'pcs', 'ACTIVE')",
                        uomA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'P12 Product', 'ACTIVE')",
                        productA, companyA, categoryA
                );
                jdbcTemplate.update(
                        "INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, unit_of_measure_id, status) VALUES (?, ?, ?, ?, 'Default', 100.0000, ?, 'ACTIVE')",
                        variantA, companyA, productA, "SKU-P12-" + shortId(variantA), uomA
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
                        "INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, customer_name_snapshot, total_payable_amount, outstanding_balance, status) VALUES (?, ?, 'SO-P12-A', 'INTERNAL_STAFF', ?, 'Cust A', 500.0000, 500.0000, 'DELIVERED')",
                        orderA, companyA, customerA
                );
                jdbcTemplate.update(
                        "INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, customer_name_snapshot, total_payable_amount, outstanding_balance, status) VALUES (?, ?, 'SO-P12-B', 'INTERNAL_STAFF', ?, 'Cust B', 500.0000, 500.0000, 'DISPATCHED')",
                        orderB, companyB, customerB
                );
                jdbcTemplate.update(
                        "INSERT INTO sales_order_items (id, company_id, sales_order_id, product_variant_id, warehouse_id, sku_snapshot, product_name_snapshot, variant_name_snapshot, ordered_quantity, dispatched_quantity, delivered_quantity, unit_price, discount_type, line_subtotal, line_net_amount) VALUES (?, ?, ?, ?, ?, 'SKU-P12', 'P12 Product', 'Default', 5.0000, 5.0000, 5.0000, 100.0000, 'NONE', 500.0000, 500.0000)",
                        orderItemA, companyA, orderA, variantA, warehouseA
                );
                jdbcTemplate.update(
                        "INSERT INTO fulfillments (id, company_id, fulfillment_number, sales_order_id, warehouse_id, status) VALUES (?, ?, 'FUL-P12-A', ?, ?, 'DISPATCHED')",
                        fulfillmentA, companyA, orderA, warehouseA
                );
                jdbcTemplate.update(
                        "INSERT INTO deliveries (id, company_id, delivery_number, tracking_number, sales_order_id, fulfillment_id, warehouse_id, customer_id, customer_name_snapshot, delivery_status, assigned_personnel_membership_id) VALUES (?, ?, 'DLV-P12-A', 'TRK-P12-A', ?, ?, ?, ?, 'Cust A', 'DELIVERED', ?)",
                        deliveryA, companyA, orderA, fulfillmentA, warehouseA, customerA, membershipA
                );
                jdbcTemplate.update(
                        "INSERT INTO delivery_assignments (id, company_id, delivery_id, delivery_personnel_membership_id, assignment_status) VALUES (?, ?, ?, ?, 'COMPLETED')",
                        assignmentA, companyA, deliveryA, membershipA
                );
                jdbcTemplate.update(
                        "INSERT INTO delivery_attempts (id, company_id, delivery_id, attempt_number, attempt_status, personnel_membership_id) VALUES (?, ?, ?, 1, 'SUCCEEDED', ?)",
                        attemptA, companyA, deliveryA, membershipA
                );
                jdbcTemplate.update(
                        "INSERT INTO proof_of_deliveries (id, company_id, delivery_id, received_by_name, signature_reference) VALUES (?, ?, ?, 'Cust A', 'SIG-P12')",
                        podA, companyA, deliveryA
                );
                jdbcTemplate.update(
                        "INSERT INTO delivery_status_history (id, company_id, delivery_id, to_status, actor_type) VALUES (?, ?, ?, 'DELIVERED', 'INTERNAL_USER')",
                        historyA, companyA, deliveryA
                );
            });

            // Composite FK blocks linking Company A's delivery to Company B's order/customer
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO deliveries (id, company_id, delivery_number, tracking_number, sales_order_id, fulfillment_id, warehouse_id, customer_id, customer_name_snapshot, delivery_status) VALUES (?, ?, 'DLV-XCOMP', 'TRK-XCOMP', ?, ?, ?, ?, 'Cust B', 'PENDING')",
                        UUID.randomUUID(), companyA, orderB, fulfillmentA, warehouseA, customerB
                );
            })).isInstanceOf(DataAccessException.class);

            // Unique active delivery per fulfillment index prevents duplicate active/delivered shipment
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO deliveries (id, company_id, delivery_number, tracking_number, sales_order_id, fulfillment_id, warehouse_id, customer_id, customer_name_snapshot, delivery_status) VALUES (?, ?, 'DLV-DUP', 'TRK-DUP', ?, ?, ?, ?, 'Cust A', 'PENDING')",
                        UUID.randomUUID(), companyA, orderA, fulfillmentA, warehouseA, customerA
                );
            })).isInstanceOf(DataAccessException.class);

            // CHECK bound blocks delivered_quantity > dispatched_quantity
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "UPDATE sales_order_items SET delivered_quantity = 6.0000 WHERE id = ?",
                        orderItemA
                );
            })).isInstanceOf(DataAccessException.class);

            // Append-only trigger blocks UPDATE and DELETE on delivery_status_history
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("UPDATE delivery_status_history SET reason = 'tampered' WHERE id = ?", historyA);
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("DELETE FROM delivery_status_history WHERE id = ?", historyA);
            })).isInstanceOf(DataAccessException.class);

            // FORCE RLS isolates all 5 Phase 12 tables from Company B
            Integer visibleToB = transactionTemplate.execute(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
                int d = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM deliveries WHERE delivery_number = 'DLV-P12-A'", Integer.class);
                int da = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM delivery_assignments WHERE id = ?", Integer.class, assignmentA);
                int dat = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM delivery_attempts WHERE id = ?", Integer.class, attemptA);
                int pod = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM proof_of_deliveries WHERE id = ?", Integer.class, podA);
                int h = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM delivery_status_history WHERE id = ?", Integer.class, historyA);
                return d + da + dat + pod + h;
            });
            assertThat(visibleToB).isZero();
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.execute("ALTER TABLE delivery_status_history DISABLE TRIGGER trg_delivery_status_history_immutable");
                jdbcTemplate.update("DELETE FROM delivery_status_history WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.execute("ALTER TABLE delivery_status_history ENABLE TRIGGER trg_delivery_status_history_immutable");

                jdbcTemplate.update("DELETE FROM proof_of_deliveries WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM delivery_attempts WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM delivery_assignments WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM deliveries WHERE company_id IN (?, ?)", companyA, companyB);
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

