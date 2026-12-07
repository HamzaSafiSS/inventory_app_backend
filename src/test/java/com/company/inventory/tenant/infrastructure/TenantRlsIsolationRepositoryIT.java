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
class TenantRlsIsolationRepositoryIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enforcesPostgresForceRowLevelSecurityAndTenantAwareForeignKeys() {
        UUID companyA = UUID.randomUUID();
        UUID companyB = UUID.randomUUID();
        UUID branchA = UUID.randomUUID();
        UUID branchB = UUID.randomUUID();
        UUID warehouseA = UUID.randomUUID();
        UUID warehouseB = UUID.randomUUID();

        try {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, ?, 'ETB', 'en', 'ACTIVE')",
                        companyA, "COMP-A-" + companyA.toString().substring(0, 6), "Company A"
                );
                jdbcTemplate.update(
                        "INSERT INTO companies (id, company_code, company_name, default_currency, default_language, status) VALUES (?, ?, ?, 'ETB', 'en', 'ACTIVE')",
                        companyB, "COMP-B-" + companyB.toString().substring(0, 6), "Company B"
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
            });

            // Tenant-aware composite FK prevents creating a warehouse in Company A attached to Company B's branch
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update(
                        "INSERT INTO warehouses (id, company_id, branch_id, warehouse_code, warehouse_name, status) VALUES (?, ?, ?, 'WH-X', 'Cross Tenant', 'ACTIVE')",
                        UUID.randomUUID(), companyA, branchB
                );
            })).isInstanceOf(DataAccessException.class);

            // Without tenant context bound, FORCE ROW LEVEL SECURITY hides all rows
            transactionTemplate.executeWithoutResult(status -> {
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM branches WHERE id IN (?, ?)", Integer.class, branchA, branchB
                )).isZero();
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM warehouses WHERE id IN (?, ?)", Integer.class, warehouseA, warehouseB
                )).isZero();
            });

            // With Company A active, only Company A rows are visible; Company B rows are completely hidden
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM warehouses WHERE id IN (?, ?)", Integer.class, warehouseA, warehouseB
                )).isEqualTo(1);
                assertThat(jdbcTemplate.queryForObject(
                        "SELECT id FROM warehouses WHERE id IN (?, ?)", UUID.class, warehouseA, warehouseB
                )).isEqualTo(warehouseA);
            });

            // RLS WITH CHECK blocks inserting into Company B while Company A context is active
            assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.current_company_id', ?, true)", String.class, companyA.toString());
                jdbcTemplate.update(
                        "INSERT INTO branches (id, company_id, branch_code, branch_name, status) VALUES (?, ?, 'BR-SPOOF', 'Spoof', 'ACTIVE')",
                        UUID.randomUUID(), companyB
                );
            })).isInstanceOf(DataAccessException.class);
        } finally {
            transactionTemplate.executeWithoutResult(status -> {
                jdbcTemplate.queryForObject("SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true)", String.class);
                jdbcTemplate.update("DELETE FROM warehouses WHERE id IN (?, ?)", warehouseA, warehouseB);
                jdbcTemplate.update("DELETE FROM branches WHERE id IN (?, ?)", branchA, branchB);
                jdbcTemplate.update("DELETE FROM companies WHERE id IN (?, ?)", companyA, companyB);
            });
        }
    }
}
