package com.company.inventory.tenant.infrastructure;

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
class Phase7RlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesForceRowLevelSecurityAndTenantAwareForeignKeysAcrossPhase7Tables() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();
        UUID settingA = UUID.randomUUID();
        UUID settingB = UUID.randomUUID();
        UUID policyA = UUID.randomUUID();
        UUID policyB = UUID.randomUUID();
        UUID categoryA = UUID.randomUUID();
        UUID categoryB = UUID.randomUUID();
        UUID uomA = UUID.randomUUID();
        UUID uomB = UUID.randomUUID();
        UUID productA = UUID.randomUUID();
        UUID productB = UUID.randomUUID();
        UUID variantA = UUID.randomUUID();
        UUID variantB = UUID.randomUUID();
        UUID customerA = UUID.randomUUID();
        UUID customerB = UUID.randomUUID();
        UUID addressA = UUID.randomUUID();
        UUID addressB = UUID.randomUUID();
        UUID supplierA = UUID.randomUUID();
        UUID supplierB = UUID.randomUUID();
        UUID supplierProductA = UUID.randomUUID();
        UUID supplierProductB = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, ?, 'ETB', 'en', 'ACTIVE')",
                        companyA, "P7A-" + shortId(companyA), "Phase7 Company A"
                );
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, ?, 'ETB', 'en', 'ACTIVE')",
                        companyB, "P7B-" + shortId(companyB), "Phase7 Company B"
                );

                jdbcTemplate.update(
                        "INSERT INTO company_settings (id, company_id, setting_category, setting_key, setting_value) VALUES (?, ?, 'GENERAL', 'TIMEZONE', 'Africa/Addis_Ababa')",
                        settingA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO company_settings (id, company_id, setting_category, setting_key, setting_value) VALUES (?, ?, 'GENERAL', 'TIMEZONE', 'Africa/Addis_Ababa')",
                        settingB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO company_inventory_policies (id, company_id, online_reservation_duration_minutes, default_reservation_policy, staff_order_auto_expire) VALUES (?, ?, 30, 'FULL_QUANTITY_REQUIRED', false)",
                        policyA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO company_inventory_policies (id, company_id, online_reservation_duration_minutes, default_reservation_policy, staff_order_auto_expire) VALUES (?, ?, 45, 'ONLINE_TIMED_EXPIRY', false)",
                        policyB, companyB
                );

                jdbcTemplate.update(
                        "INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'Electronics', 'ACTIVE')",
                        categoryA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO categories (id, company_id, category_name, status) VALUES (?, ?, 'Hardware', 'ACTIVE')",
                        categoryB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'PCS', 'ACTIVE')",
                        uomA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO units_of_measure (id, company_id, unit_name, unit_symbol, status) VALUES (?, ?, 'Piece', 'PCS', 'ACTIVE')",
                        uomB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'Product A', 'ACTIVE')",
                        productA, companyA, categoryA
                );
                jdbcTemplate.update(
                        "INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'Product B', 'ACTIVE')",
                        productB, companyB, categoryB
                );
                jdbcTemplate.update(
                        "INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, currency, unit_of_measure_id, status) VALUES (?, ?, ?, 'SKU-A', 'Variant A', 100.0000, 'ETB', ?, 'ACTIVE')",
                        variantA, companyA, productA, uomA
                );
                jdbcTemplate.update(
                        "INSERT INTO product_variants (id, company_id, product_id, sku, variant_name, selling_price, currency, unit_of_measure_id, status) VALUES (?, ?, ?, 'SKU-B', 'Variant B', 200.0000, 'ETB', ?, 'ACTIVE')",
                        variantB, companyB, productB, uomB
                );

                jdbcTemplate.update(
                        "INSERT INTO customers (id, company_id, customer_type, customer_name, status) VALUES (?, ?, 'BUSINESS', 'Customer A', 'ACTIVE')",
                        customerA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO customers (id, company_id, customer_type, customer_name, status) VALUES (?, ?, 'BUSINESS', 'Customer B', 'ACTIVE')",
                        customerB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO customer_addresses (id, company_id, customer_id, address_type, country, city, is_default, status) VALUES (?, ?, ?, 'DELIVERY', 'Ethiopia', 'Addis Ababa', true, 'ACTIVE')",
                        addressA, companyA, customerA
                );
                jdbcTemplate.update(
                        "INSERT INTO customer_addresses (id, company_id, customer_id, address_type, country, city, is_default, status) VALUES (?, ?, ?, 'DELIVERY', 'Ethiopia', 'Adama', true, 'ACTIVE')",
                        addressB, companyB, customerB
                );

                jdbcTemplate.update(
                        "INSERT INTO suppliers (id, company_id, supplier_code, supplier_name, status) VALUES (?, ?, 'SUP-A', 'Supplier A', 'ACTIVE')",
                        supplierA, companyA
                );
                jdbcTemplate.update(
                        "INSERT INTO suppliers (id, company_id, supplier_code, supplier_name, status) VALUES (?, ?, 'SUP-B', 'Supplier B', 'ACTIVE')",
                        supplierB, companyB
                );
                jdbcTemplate.update(
                        "INSERT INTO supplier_products (id, company_id, supplier_id, product_variant_id, last_purchase_price, currency, is_preferred_supplier, status) VALUES (?, ?, ?, ?, 75.5000, 'ETB', true, 'ACTIVE')",
                        supplierProductA, companyA, supplierA, variantA
                );
                jdbcTemplate.update(
                        "INSERT INTO supplier_products (id, company_id, supplier_id, product_variant_id, last_purchase_price, currency, is_preferred_supplier, status) VALUES (?, ?, ?, ?, 150.2500, 'ETB', true, 'ACTIVE')",
                        supplierProductB, companyB, supplierB, variantB
                );
            });

            // Cross-tenant composite FKs block linking Company A rows to Company B parents
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO products (id, company_id, category_id, product_name, status) VALUES (?, ?, ?, 'Cross Tenant Product', 'ACTIVE')",
                        UUID.randomUUID(), companyA, categoryB
                );
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO supplier_products (id, company_id, supplier_id, product_variant_id, currency, status) VALUES (?, ?, ?, ?, 'ETB', 'ACTIVE')",
                        UUID.randomUUID(), companyA, supplierA, variantB
                );
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO customer_addresses (id, company_id, customer_id, address_type, country, city, status) VALUES (?, ?, ?, 'DELIVERY', 'Ethiopia', 'Bahir Dar', 'ACTIVE')",
                        UUID.randomUUID(), companyA, customerB
                );
            })).isInstanceOf(DataAccessException.class);

            // Without tenant context bound, FORCE ROW LEVEL SECURITY hides all rows
            transactionTemplate.executeWithoutResult(status -> {
                assertThat(countByIds("company_settings", settingA, settingB)).isZero();
                assertThat(countByIds("company_inventory_policies", policyA, policyB)).isZero();
                assertThat(countByIds("categories", categoryA, categoryB)).isZero();
                assertThat(countByIds("products", productA, productB)).isZero();
                assertThat(countByIds("product_variants", variantA, variantB)).isZero();
                assertThat(countByIds("customer_addresses", addressA, addressB)).isZero();
                assertThat(countByIds("suppliers", supplierA, supplierB)).isZero();
                assertThat(countByIds("supplier_products", supplierProductA, supplierProductB)).isZero();
            });

            // With Company A active, only Company A rows are visible
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                assertThat(countByIds("company_settings", settingA, settingB)).isEqualTo(1);
                assertThat(countByIds("company_inventory_policies", policyA, policyB)).isEqualTo(1);
                assertThat(countByIds("categories", categoryA, categoryB)).isEqualTo(1);
                assertThat(countByIds("products", productA, productB)).isEqualTo(1);
                assertThat(countByIds("product_variants", variantA, variantB)).isEqualTo(1);
                assertThat(countByIds("customer_addresses", addressA, addressB)).isEqualTo(1);
                assertThat(countByIds("suppliers", supplierA, supplierB)).isEqualTo(1);
                assertThat(countByIds("supplier_products", supplierProductA, supplierProductB)).isEqualTo(1);
            });

            // RLS WITH CHECK prevents inserting Company B rows while Company A context is active
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update(
                        "INSERT INTO suppliers (id, company_id, supplier_code, supplier_name, status) VALUES (?, ?, 'SPOOF', 'Spoof Supplier', 'ACTIVE')",
                        UUID.randomUUID(), companyB
                );
            })).isInstanceOf(DataAccessException.class);
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("DELETE FROM supplier_products WHERE id IN (?, ?)", supplierProductA, supplierProductB);
                jdbcTemplate.update("DELETE FROM suppliers WHERE id IN (?, ?)", supplierA, supplierB);
                jdbcTemplate.update("DELETE FROM customer_addresses WHERE id IN (?, ?)", addressA, addressB);
                jdbcTemplate.update("DELETE FROM customers WHERE id IN (?, ?)", customerA, customerB);
                jdbcTemplate.update("DELETE FROM product_variants WHERE id IN (?, ?)", variantA, variantB);
                jdbcTemplate.update("DELETE FROM products WHERE id IN (?, ?)", productA, productB);
                jdbcTemplate.update("DELETE FROM units_of_measure WHERE id IN (?, ?)", uomA, uomB);
                jdbcTemplate.update("DELETE FROM categories WHERE id IN (?, ?)", categoryA, categoryB);
                jdbcTemplate.update("DELETE FROM company_inventory_policies WHERE id IN (?, ?)", policyA, policyB);
                jdbcTemplate.update("DELETE FROM company_settings WHERE id IN (?, ?)", settingA, settingB);
                jdbcTemplate.update("DELETE FROM companies WHERE id IN (?, ?)", companyA, companyB);
            });
        }
    }

    private Integer countByIds(String table, UUID idA, UUID idB) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE id IN (?, ?)",
                Integer.class,
                idA,
                idB
        );
    }

    private String shortId(UUID id) {
        return id.toString().substring(0, 8);
    }
}

