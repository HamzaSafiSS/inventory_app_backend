package com.company.inventory.tenant.application;

/**
 * Distinguishes principal categories so internal employees, customer portal accounts,
 * platform super administrators, and background processes remain isolated.
 */
public enum ActorType {
    INTERNAL_USER,
    CUSTOMER_PORTAL,
    SUPER_ADMIN,
    SYSTEM
}

