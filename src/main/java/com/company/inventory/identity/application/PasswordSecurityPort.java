package com.company.inventory.identity.application;

public interface PasswordSecurityPort {

    String hashPassword(String rawPassword);

    boolean matches(String rawPassword, String encodedHash);

    /**
     * Performs a dummy BCrypt check when a principal does not exist so timing
     * remains consistent and does not leak account existence.
     */
    void verifyDummyPassword(String rawPassword);

    void validatePasswordPolicy(String rawPassword);
}

