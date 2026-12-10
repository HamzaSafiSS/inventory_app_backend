package com.company.inventory.order.infrastructure;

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
class Phase10RlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesRlsAppendOnlyTriggersAndCrossCompanyAllocationPreventionAcrossPhase10Tables() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();
        UUID customerA = UUID.randomUUID();
        UUID customerB = UUID.randomUUID();
        UUID orderA = UUID.randomUUID();
        UUID orderB = UUID.randomUUID();
        UUID historyA = UUID.randomUUID();
        UUID paymentA = UUID.randomUUID();
        UUID allocA = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P10 Co A', 'ETB', 'en', 'ACTIVE')",
                        companyA, "P10A-" + shortId(companyA));
                jdbcTemplate.update("INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, 'P10 Co B', 'ETB', 'en', 'ACTIVE')",
                        companyB, "P10B-" + shortId(companyB));
                jdbcTemplate.update("INSERT INTO customers (id, company_id, customer_type, customer_name, status) VALUES (?, ?, 'INDIVIDUAL', 'Cust A', 'ACTIVE')",
                        customerA, companyA);
                jdbcTemplate.update("INSERT INTO customers (id, company_id, customer_type, customer_name, status) VALUES (?, ?, 'INDIVIDUAL', 'Cust B', 'ACTIVE')",
                        customerB, companyB);
                jdbcTemplate.update("INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, customer_name_snapshot, total_payable_amount, outstanding_balance, status) VALUES (?, ?, 'SO-P10-A', 'INTERNAL_STAFF', ?, 'Cust A', 500.0000, 300.0000, 'CONFIRMED')",
                        orderA, companyA, customerA);
                jdbcTemplate.update("INSERT INTO sales_orders (id, company_id, order_number, order_source, customer_id, customer_name_snapshot, total_payable_amount, outstanding_balance, status) VALUES (?, ?, 'SO-P10-B', 'INTERNAL_STAFF', ?, 'Cust B', 500.0000, 500.0000, 'CONFIRMED')",
                        orderB, companyB, customerB);
                jdbcTemplate.update("INSERT INTO sales_order_status_history (id, company_id, sales_order_id, to_status, actor_type) VALUES (?, ?, ?, 'DRAFT', 'INTERNAL_USER')",
                        historyA, companyA, orderA);
                jdbcTemplate.update("INSERT INTO payments (id, company_id, payment_number, customer_id, payment_method, currency, amount, allocated_amount, unallocated_amount) VALUES (?, ?, 'PAY-P10-A', ?, 'CASH', 'ETB', 500.0000, 200.0000, 300.0000)",
                        paymentA, companyA, customerA);
                jdbcTemplate.update("INSERT INTO payment_allocations (id, company_id, payment_id, sales_order_id, allocated_amount, currency) VALUES (?, ?, ?, ?, 200.0000, 'ETB')",
                        allocA, companyA, paymentA, orderA);
            });

            // Cross-company composite FK rejects allocating Company A's payment to Company B's order
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("INSERT INTO payment_allocations (id, company_id, payment_id, sales_order_id, allocated_amount, currency) VALUES (?, ?, ?, ?, 50.0000, 'ETB')",
                        UUID.randomUUID(), companyA, paymentA, orderB);
            })).isInstanceOf(DataAccessException.class);

            // Append-only triggers block UPDATE & DELETE on sales_order_status_history and payment_allocations
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("UPDATE sales_order_status_history SET reason = 'tampered' WHERE id = ?", historyA);
            })).isInstanceOf(DataAccessException.class);

            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update("DELETE FROM payment_allocations WHERE id = ?", allocA);
            })).isInstanceOf(DataAccessException.class);

            // RLS isolates Company A and Company B orders and payments
            Integer visibleOrdersToB = transactionTemplate.execute(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
                return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sales_orders WHERE order_number = 'SO-P10-A'", Integer.class);
            });
            assertThat(visibleOrdersToB).isZero();

            Integer visiblePaymentsToB = transactionTemplate.execute(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyB.toString());
                return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payments WHERE payment_number = 'PAY-P10-A'", Integer.class);
            });
            assertThat(visiblePaymentsToB).isZero();
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.execute("ALTER TABLE payment_allocations DISABLE TRIGGER trg_payment_allocations_immutable");
                jdbcTemplate.update("DELETE FROM payment_allocations WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.execute("ALTER TABLE payment_allocations ENABLE TRIGGER trg_payment_allocations_immutable");
                jdbcTemplate.update("DELETE FROM payments WHERE company_id IN (?, ?)", companyA, companyB);

                jdbcTemplate.execute("ALTER TABLE sales_order_status_history DISABLE TRIGGER trg_sales_order_status_history_immutable");
                jdbcTemplate.update("DELETE FROM sales_order_status_history WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.execute("ALTER TABLE sales_order_status_history ENABLE TRIGGER trg_sales_order_status_history_immutable");
                jdbcTemplate.update("DELETE FROM sales_order_items WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM sales_orders WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM customers WHERE company_id IN (?, ?)", companyA, companyB);
                jdbcTemplate.update("DELETE FROM companies WHERE id IN (?, ?)", companyA, companyB);
            });
        }
    }

    private String shortId(UUID id) {
        return id.toString().substring(0, 6);
    }
}

