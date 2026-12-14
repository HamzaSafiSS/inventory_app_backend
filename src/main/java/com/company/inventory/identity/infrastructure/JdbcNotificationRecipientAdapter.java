package com.company.inventory.identity.infrastructure;

import com.company.inventory.identity.application.NotificationRecipientPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only JDBC adapter for resolving active internal recipients by permission. Runs under the
 * caller's validated company context so PostgreSQL RLS remains effective.
 */
@Service
class JdbcNotificationRecipientAdapter implements NotificationRecipientPort {

    private static final String RECIPIENT_COLUMNS = """
            SELECT DISTINCT m.id AS membership_id, u.id AS user_id, u.full_name, u.email
            FROM memberships m
            JOIN users u ON u.id = m.user_id
            """;

    private final JdbcTemplate jdbcTemplate;

    JdbcNotificationRecipientAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Recipient> findActiveRecipientsByPermission(UUID companyId, String permissionCode) {
        return jdbcTemplate.query(
                RECIPIENT_COLUMNS + """
                        JOIN membership_roles mr ON mr.membership_id = m.id
                        JOIN role_permissions rp ON rp.role_id = mr.role_id
                        JOIN permissions p ON p.id = rp.permission_id
                        WHERE m.company_id = ?
                          AND m.status = 'ACTIVE'
                          AND u.account_status = 'ACTIVE'
                          AND p.permission_code = ?
                        ORDER BY u.full_name, u.id
                        """,
                (rs, rowNum) -> mapRecipient(rs),
                companyId,
                permissionCode
        );
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Recipient> findActiveRecipientByMembership(UUID companyId, UUID membershipId) {
        List<Recipient> results = jdbcTemplate.query(
                RECIPIENT_COLUMNS + """
                        WHERE m.company_id = ?
                          AND m.id = ?
                          AND m.status = 'ACTIVE'
                          AND u.account_status = 'ACTIVE'
                        """,
                (rs, rowNum) -> mapRecipient(rs),
                companyId,
                membershipId
        );
        return results.stream().findFirst();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Recipient> findActiveRecipientByUserId(UUID companyId, UUID userId) {
        List<Recipient> results = jdbcTemplate.query(
                RECIPIENT_COLUMNS + """
                        WHERE m.company_id = ?
                          AND u.id = ?
                          AND m.status = 'ACTIVE'
                          AND u.account_status = 'ACTIVE'
                        """,
                (rs, rowNum) -> mapRecipient(rs),
                companyId,
                userId
        );
        return results.stream().findFirst();
    }

    private Recipient mapRecipient(ResultSet rs) throws SQLException {
        return new Recipient(
                rs.getObject("membership_id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getString("full_name"),
                rs.getString("email")
        );
    }
}
