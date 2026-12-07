package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.exception.ConflictException;
import com.company.inventory.identity.application.PasswordSecurityPort;
import com.company.inventory.identity.application.PlatformProvisioningPort;
import com.company.inventory.identity.domain.AccountStatus;
import com.company.inventory.identity.domain.PlatformAssignmentStatus;
import com.company.inventory.identity.domain.PlatformRoleAssignmentEntity;
import com.company.inventory.identity.domain.UserEntity;
import com.company.inventory.tenant.application.SystemRoleCodes;
import com.company.inventory.tenant.application.TenantContextPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
class JpaPlatformProvisioningAdapter implements PlatformProvisioningPort {

    private final UserRepository userRepository;
    private final PlatformRoleAssignmentRepository platformRoleAssignmentRepository;
    private final PasswordSecurityPort passwordSecurityPort;
    private final TenantContextPort tenantContextPort;
    private final JdbcTemplate jdbcTemplate;

    JpaPlatformProvisioningAdapter(
            UserRepository userRepository,
            PlatformRoleAssignmentRepository platformRoleAssignmentRepository,
            PasswordSecurityPort passwordSecurityPort,
            TenantContextPort tenantContextPort,
            JdbcTemplate jdbcTemplate
    ) {
        this.userRepository = userRepository;
        this.platformRoleAssignmentRepository = platformRoleAssignmentRepository;
        this.passwordSecurityPort = passwordSecurityPort;
        this.tenantContextPort = tenantContextPort;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    @Transactional
    public UUID provisionSuperAdmin(String fullName, String email, String rawPassword) {
        tenantContextPort.applyTransactionRlsScope("PLATFORM_ADMIN");
        String normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new ConflictException("EMAIL_ALREADY_REGISTERED", "User already exists: " + normalizedEmail);
        }

        UUID superAdminRoleId = jdbcTemplate.queryForObject(
                "SELECT id FROM roles WHERE role_code = ? AND company_id IS NULL",
                UUID.class,
                SystemRoleCodes.SUPER_ADMINISTRATOR
        );
        if (superAdminRoleId == null) {
            throw new IllegalStateException("SUPER_ADMINISTRATOR role seed missing");
        }

        String hash = passwordSecurityPort.hashPassword(rawPassword);
        UserEntity user = userRepository.save(new UserEntity(
                fullName.trim(),
                normalizedEmail,
                null,
                hash,
                AccountStatus.ACTIVE,
                true
        ));

        platformRoleAssignmentRepository.save(new PlatformRoleAssignmentEntity(
                user.getId(),
                superAdminRoleId,
                user.getId(),
                Instant.now()
        ));
        return user.getId();
    }
}

