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
 * Synchronizes verified tenant and principal context with PostgreSQL transaction-local configuration
 * ({@code app.current_company_id}, {@code app.current_user_id}, {@code app.current_customer_account_id},
 * and {@code app.rls_scope}) for PostgreSQL Row-Level Security defense in depth.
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
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyTransactionUserContext(UUID userId) {
        String value = userId != null ? userId.toString() : "";
        jdbcTemplate.queryForObject(
                "SELECT set_config('app.current_user_id', ?, true)",
                String.class,
                value
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyTransactionCustomerAccountContext(UUID customerAccountId) {
        String value = customerAccountId != null ? customerAccountId.toString() : "";
        jdbcTemplate.queryForObject(
                "SELECT set_config('app.current_customer_account_id', ?, true)",
                String.class,
                value
        );
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void applyTransactionRlsScope(String scope) {
        String value = scope != null ? scope.trim() : "";
        jdbcTemplate.queryForObject(
                "SELECT set_config('app.rls_scope', ?, true)",
                String.class,
                value
        );
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<UUID> readDatabaseCompanyContext() {
        UUID current = jdbcTemplate.queryForObject("SELECT app_current_company_id()", UUID.class);
        return Optional.ofNullable(current);
    }
}
