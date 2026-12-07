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
     * Binds {@code app.current_user_id} locally to the active database transaction for RLS policies.
     */
    void applyTransactionUserContext(UUID userId);

    /**
     * Binds {@code app.current_customer_account_id} locally to the active database transaction for RLS policies.
     */
    void applyTransactionCustomerAccountContext(UUID customerAccountId);

    /**
     * Binds {@code app.rls_scope} locally to the active database transaction
     * (e.g., {@code PLATFORM_ADMIN}, {@code AUTH_FLOW}, {@code INVITATION_ACCEPT}, {@code CUSTOMER_PORTAL}).
     */
    void applyTransactionRlsScope(String scope);

    /**
     * Reads back the active transaction-local company ID from PostgreSQL {@code app_current_company_id()}.
     */
    Optional<UUID> readDatabaseCompanyContext();
}

