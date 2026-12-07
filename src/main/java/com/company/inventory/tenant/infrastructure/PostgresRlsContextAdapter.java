package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.application.TenantContext;
import com.company.inventory.tenant.application.TenantContextHolder;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Synchronizes verified tenant context with PostgreSQL transaction-local configuration
 * ({@code app.current_company_id}) so PostgreSQL Row-Level Security policies added in
 * Phase 6+ can rely on {@code app_current_company_id()}.
 */
@Service
class PostgresRlsContextAdapter implements TenantContextPort {

    private final JdbcTemplate jdbcTemplate;

    PostgresRlsContextAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<TenantContext> currentContext() {
        return TenantContextHolder.get();
    }

    @Override
    public UUID requireCompanyId() {
        return TenantContextHolder.requireCompanyId();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyTransactionTenantContext(UUID companyId) {
        if (companyId == null) {
            throw new IllegalArgumentException("companyId must not be null when setting RLS tenant context");
        }
        jdbcTemplate.queryForObject(
                "SELECT set_config('app.current_company_id', ?, true)",
                String.class,
                companyId.toString()
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void clearTransactionTenantContext() {
        jdbcTemplate.queryForObject(
                "SELECT set_config('app.current_company_id', '', true)",
                String.class
        );
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> readDatabaseCompanyContext() {
        UUID current = jdbcTemplate.queryForObject("SELECT app_current_company_id()", UUID.class);
        return Optional.ofNullable(current);
    }
}

