package com.company.inventory.tenant.application;

import java.util.Optional;
import java.util.UUID;

/**
 * Thread-local carrier for the active verified {@link TenantContext}.
 * Always clear via {@link #clear()} in a {@code finally} block at request/job boundaries.
 */
public final class TenantContextHolder {

    private static final ThreadLocal<TenantContext> HOLDER = new ThreadLocal<>();

    private TenantContextHolder() {
    }

    public static void set(TenantContext context) {
        if (context == null) {
            HOLDER.remove();
        } else {
            HOLDER.set(context);
        }
    }

    public static Optional<TenantContext> get() {
        return Optional.ofNullable(HOLDER.get());
    }

    public static TenantContext requireContext() {
        return get().orElseThrow(() -> new IllegalStateException("No active TenantContext bound to current thread"));
    }

    public static UUID requireCompanyId() {
        TenantContext context = requireContext();
        if (context.companyId() == null) {
            throw new IllegalStateException("Active TenantContext has no companyId");
        }
        return context.companyId();
    }

    public static void clear() {
        HOLDER.remove();
    }
}

