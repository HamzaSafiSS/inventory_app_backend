package com.company.inventory.identity.application;

import java.util.UUID;

/**
 * Controlled platform provisioning port for bootstrapping an initial Super Administrator
 * without exposing unauthenticated public registration endpoints.
 */
public interface PlatformProvisioningPort {

    UUID provisionSuperAdmin(String fullName, String email, String rawPassword);
}

