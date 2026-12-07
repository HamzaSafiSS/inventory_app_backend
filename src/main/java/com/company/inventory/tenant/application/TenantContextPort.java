package com.company.inventory.tenant.application;

import java.util.Optional;
import java.util.UUID;

/**
 * Public application interface of the {@code tenant} module for accessing active tenant context
 * and synchronizing transaction-local PostgreSQL Row-Level Security (RLS) session context.
 */
public interface TenantContextPort {

    Optional<TenantContext> currentContext();

    UUID requireCompanyId();

    /**
     * Binds {@code app.current_company_id} locally to the active database transaction
     * for PostgreSQL Row-Level Security defense in depth.
     */
    void applyTransactionTenantContext(UUID companyId);

    /**
     * Clears {@code app.current_company_id} inside the active database transaction.
     */
    void clearTransactionTenantContext();

    /**
     * Reads back the active transaction-local company ID from PostgreSQL {@code app_current_company_id()}.
     */
    Optional<UUID> readDatabaseCompanyContext();
}

