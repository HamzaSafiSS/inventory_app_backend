package com.company.inventory.tenant.infrastructure;

import com.company.inventory.tenant.application.ActorType;
import com.company.inventory.tenant.application.TenantContext;
import com.company.inventory.tenant.application.TenantContextHolder;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.Session;
import org.springframework.orm.jpa.EntityManagerHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Applies active {@link TenantContextHolder} attributes as transaction-local PostgreSQL settings
 * at the start of every JPA transaction so Row-Level Security policies enforce tenant isolation automatically.
 */
class TenantAwareJpaTransactionManager extends JpaTransactionManager {

    TenantAwareJpaTransactionManager(EntityManagerFactory entityManagerFactory, DataSource dataSource) {
        super(entityManagerFactory);
        setDataSource(dataSource);
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
        super.doBegin(transaction, definition);
        TenantContext context = TenantContextHolder.get().orElse(null);
        if (context == null) {
            return;
        }

        EntityManagerHolder holder = (EntityManagerHolder) TransactionSynchronizationManager
                .getResource(obtainEntityManagerFactory());
        if (holder == null) {
            return;
        }

        Session session = holder.getEntityManager().unwrap(Session.class);
        session.doWork(connection -> {
            String companyValue = context.companyId() != null ? context.companyId().toString() : "";
            String userValue = (context.actorType() == ActorType.INTERNAL_USER || context.actorType() == ActorType.SUPER_ADMIN)
                    && context.actorId() != null
                    ? context.actorId().toString()
                    : "";
            String customerValue = context.actorType() == ActorType.CUSTOMER_PORTAL && context.actorId() != null
                    ? context.actorId().toString()
                    : "";
            String scopeValue = switch (context.actorType()) {
                case SUPER_ADMIN -> context.companyId() == null ? "PLATFORM_ADMIN" : "";
                case CUSTOMER_PORTAL -> "CUSTOMER_PORTAL";
                default -> "";
            };

            setLocalConfig(connection, "app.current_company_id", companyValue);
            setLocalConfig(connection, "app.current_user_id", userValue);
            setLocalConfig(connection, "app.current_customer_account_id", customerValue);
            setLocalConfig(connection, "app.rls_scope", scopeValue);
        });
    }

    private void setLocalConfig(java.sql.Connection connection, String key, String value) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("SELECT set_config(?, ?, true)")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.execute();
        }
    }
}

