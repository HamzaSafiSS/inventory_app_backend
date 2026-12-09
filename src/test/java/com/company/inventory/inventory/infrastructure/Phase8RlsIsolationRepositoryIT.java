package com.company.inventory.inventory.infrastructure;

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
class Phase8RlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesRlsAppendOnlyTriggersAndTenantForeignKeysAcrossPhase8Tables() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();
        UUID branchA = UUID.randomUUID();
        UUID branchB = UUID.randomUUID();
        UUID warehouseA = UUID.randomUUID();
        UUID warehouseB = UUID.randomUUID();
        UUID categoryA = UUID.randomUUID();
        UUID categoryB = UUID.randomUUID();
        UUID uomA = UUID.randomUUID();
        UUID uomB = UUID.randomUUID();
        UUID productA = UUID.randomUUID();
        UUID productB = UUID.randomUUID();
        UUID variantA = UUID.randomUUID();
        UUID variantB = UUID.randomUUID();
        UUID balanceA = UUID.randomUUID();
        UUID balanceB = UUID.randomUUID();
        UUID layerA = UUID.randomUUID();
        UUID layerB = UUID.randomUUID();
        UUID costTxA = UUID.randomUUID();
        UUID movementA = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P8 Co A', 'ETB', 'en', 'ACTIVE')",
                        companyA, "P8A-" + shortId(companyA));
                jdbcTemplate.update("INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P8 Co B', 'ETB', 'en', 'ACTIVE')",
                        companyB, "P8B-" + shortId(companyB));
                jdbcTemplate.update("INSERT INTO branches (id, company_id, branch_code, branch_name, status) VALUES (?, ?, 'BR-A', 'Branch A', 'ACTIVE')", branchA, companyA);
                jdbcTemplate.update("INSERT INTO branches (id, company_id, branch_code, branch_name, status) VALUES (?, ?, 'BR-B', 'Branch B', 'ACTIVE')", branchB, companyB);
                jdbcTemplate.update("INSERT INTO warehouses (id, company_id, branch_id, warehouse_code, warehouse_name, status) VALUES (?, ?, ?, 'WH-A', 'Wh A', 'ACTIVE')", warehouseA, companyA, branchA);
                jdbcTemplate.update("INSERT INTO warehouses (id, company_id, branch_id, warehouse_code, warehouse_name, status) VALUES (?, ?, ?, 'WH-B', 'Wh B', 'ACTIVE')", warehouseB, companyB, branchB);
                jdbcTemplate.update("INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'Cat A', 'ACTIVE')", categoryA, companyA);
                jdbcTemplate.update("INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'Cat B', 'ACTIVE')", categoryB, companyB);
                jdbcTemplate.update("INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'PCS', 'ACTIVE')", uomA, companyA);
                jdbcTemplate.update("INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'PCS', 'ACTIVE')", uomB, companyB);
                jdbcTemplate.update("INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'Prod A', 'ACTIVE')", productA, companyA, categoryA);
                jdbcTemplate.update("INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'Prod B', 'ACTIVE')", productB, companyB, categoryB);
                jdbcTemplate.update("INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, currency, unit_of_measure_id, status) VALUES (?, ?, ?, 'SKU-P8A', 'Var A', 100.0000, 'ETB', ?, 'ACTIVE')", variantA, companyA, productA, uomA);
                jdbcTemplate.update("INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, currency, unit_of_measure_id, status) VALUES (?, ?, ?, 'SKU-P8B', 'Var B', 100.0000, 'ETB', ?, 'ACTIVE')", variantB, companyB, productB, uomB);

                jdbcTemplate.update("INSERT INTO inventory_balances (id, company_id, warehouse_id, product_variant_id, on_hand_quantity, reserved_quantity, damaged_quantity, quarantined_quantity, in_transit_quantity) VALUES (?, ?, ?, ?, 10, 0, 0, 0, 0)",
                        balanceA, companyA, warehouseA, variantA);
                jdbcTemplate.update("INSERT INTO inventory_balances (id, company_id, warehouse_id, product_variant_id, on_hand_quantity, reserved_quantity, damaged_quantity, quarantined_quantity, in_transit_quantity) VALUES (?, ?, ?, ?, 10, 0, 0, 0, 0)",
                        balanceB, companyB, warehouseB, variantB);
                jdbcTemplate.update("INSERT INTO fifo_cost_layers (id, company_id, warehouse_id, product_variant_id, source_type, unit_cost, currency, initial_quantity, remaining_quantity, acquired_at, received_at, status) VALUES (?, ?, ?, ?, 'GOODS_RECEIPT', 50.0000, 'ETB', 10, 10, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'ACTIVE')",
                        layerA, companyA, warehouseA, variantA);
                jdbcTemplate.update("INSERT INTO fifo_cost_layers (id, company_id, warehouse_id, product_variant_id, source_type, unit_cost, currency, initial_quantity, remaining_quantity, acquired_at, received_at, status) VALUES (?, ?, ?, ?, 'GOODS_RECEIPT', 60.0000, 'ETB', 10, 10, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'ACTIVE')",
                        layerB, companyB, warehouseB, variantB);

                jdbcTemplate.update("INSERT INTO cost_transactions (id, company_id, warehouse_id, product_variant_id, cost_layer_id, transaction_type, quantity, unit_cost, total_cost, currency) VALUES (?, ?, ?, ?, ?, 'LAYER_CREATED', 10, 50.0000, 500.0000, 'ETB')",
                        costTxA, companyA, warehouseA, variantA, layerA);
                jdbcTemplate.update("INSERT INTO inventory_movements (id, company_id, warehouse_id, product_variant_id, movement_type, quantity, balance_before_on_hand, balance_after_on_hand, reserved_before, reserved_after, currency, reference_type) VALUES (?, ?, ?, ?, 'RECEIPT', 10, 0, 10, 0, 0, 'ETB', 'GOODS_RECEIPT')",
                        movementA, companyA, warehouseA, variantA);
            });

            // Tenant-aware composite FK rejects referencing Company B's variant from Company A's balance
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("INSERT INTO inventory_balances (id, company_id, warehouse_id, product_variant_id) VALUES (?, ?, ?, ?)",
                        UUID.randomUUID(), companyA, warehouseA, variantB);
            })).isInstanceOf(DataAccessException.class);

            // Check constraint rejects negative on-hand or reserved > eligible
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("UPDATE inventory_balances SET reserved_quantity = 15 WHERE id = ?", balanceA);
            })).isInstanceOf(DataAccessException.class);

            // Append-only triggers block UPDATE and DELETE on inventory_movements and cost_transactions
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("UPDATE inventory_movements SET quantity = 99 WHERE id = ?", movementA);
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("DELETE FROM cost_transactions WHERE id = ?", costTxA);
            })).isInstanceOf(DataAccessException.class);

            // RLS hides rows without company context and isolates Company A vs Company B
            transactionTemplate.executeWithoutResult(status -> {
                assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM inventory_balances WHERE id IN (?, ?)", Integer.class, balanceA, balanceB)).isZero();
                assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM fifo_cost_layers WHERE id IN (?, ?)", Integer.class, layerA, layerB)).isZero();
            });

            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM inventory_balances WHERE id IN (?, ?)", Integer.class, balanceA, balanceB)).isEqualTo(1);
                assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM fifo_cost_layers WHERE id IN (?, ?)", Integer.class, layerA, layerB)).isEqualTo(1);
            });
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.execute("ALTER TABLE inventory_movements DISABLE TRIGGER trg_inventory_movements_immutable");
                jdbcTemplate.execute("ALTER TABLE cost_transactions DISABLE TRIGGER trg_cost_transactions_immutable");
                try {
                    jdbcTemplate.update("DELETE FROM inventory_movements WHERE id = ?", movementA);
                    jdbcTemplate.update("DELETE FROM cost_transactions WHERE id = ?", costTxA);
                } finally {
                    jdbcTemplate.execute("ALTER TABLE inventory_movements ENABLE TRIGGER trg_inventory_movements_immutable");
                    jdbcTemplate.execute("ALTER TABLE cost_transactions ENABLE TRIGGER trg_cost_transactions_immutable");
                }
                jdbcTemplate.update("DELETE FROM fifo_cost_layers WHERE id IN (?, ?)", layerA, layerB);
                jdbcTemplate.update("DELETE FROM inventory_balances WHERE id IN (?, ?)", balanceA, balanceB);
                jdbcTemplate.update("DELETE FROM product_variants WHERE id IN (?, ?)", variantA, variantB);
                jdbcTemplate.update("DELETE FROM products WHERE id IN (?, ?)", productA, productB);
                jdbcTemplate.update("DELETE FROM units_of_measure WHERE id IN (?, ?)", uomA, uomB);
                jdbcTemplate.update("DELETE FROM categories WHERE id IN (?, ?)", categoryA, categoryB);
                jdbcTemplate.update("DELETE FROM warehouses WHERE id IN (?, ?)", warehouseA, warehouseB);
                jdbcTemplate.update("DELETE FROM branches WHERE id IN (?, ?)", branchA, branchB);
                jdbcTemplate.update("DELETE FROM companies WHERE id IN (?, ?)", companyA, companyB);
            });
        }
    }

    private String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}

