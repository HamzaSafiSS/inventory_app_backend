package com.company.inventory.identity.infrastructure;

import com.company.inventory.common.config.SecurityProperties;
import com.company.inventory.common.exception.BadRequestException;
import com.company.inventory.identity.application.PasswordSecurityPort;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
class BCryptPasswordSecurityService implements PasswordSecurityPort {

    private final SecurityProperties.PasswordProperties passwordProperties;
    private final BCryptPasswordEncoder encoder;
    private final String dummyHash;

    BCryptPasswordSecurityService(SecurityProperties securityProperties) {
        this.passwordProperties = securityProperties.password();
        this.encoder = new BCryptPasswordEncoder(passwordProperties.bcryptStrength());
        this.dummyHash = this.encoder.encode("DummyConstantTimeComparison!2026");
    }

    @Override
    public String hashPassword(String rawPassword) {
        validatePasswordPolicy(rawPassword);
        return encoder.encode(rawPassword);
    }

    @Override
    public boolean matches(String rawPassword, String encodedHash) {
        if (rawPassword == null || encodedHash == null || encodedHash.isBlank()) {
            return false;
        }
        return encoder.matches(rawPassword, encodedHash);
    }

    @Override
    public void verifyDummyPassword(String rawPassword) {
        encoder.matches(rawPassword != null ? rawPassword : "", dummyHash);
    }

    @Override
    public void validatePasswordPolicy(String rawPassword) {
        if (rawPassword == null || rawPassword.isBlank()) {
            throw new BadRequestException("WEAK_PASSWORD", "Password is required");
        }
        if (rawPassword.length() < passwordProperties.minLength() || rawPassword.length() > passwordProperties.maxLength()) {
            throw new BadRequestException(
                    "WEAK_PASSWORD",
                    "Password must be between " + passwordProperties.minLength()
                            + " and " + passwordProperties.maxLength() + " characters"
            );
        }
    }
}

