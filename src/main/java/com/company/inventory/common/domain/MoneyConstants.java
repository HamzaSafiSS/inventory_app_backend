package com.company.inventory.common.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Financial precision constants for Version 1.0 (ETB).
 * Floating-point types must never be used for monetary or inventory-costing arithmetic.
 * Final currency rounding and tax rules remain open for financial implementation confirmation.
 */
public final class MoneyConstants {

    public static final String DEFAULT_CURRENCY_CODE = "ETB";
    public static final int DATABASE_PRECISION = 19;
    public static final int DATABASE_SCALE = 4;
    public static final int DISPLAY_SCALE = 2;
    public static final RoundingMode DEFAULT_ROUNDING_MODE = RoundingMode.HALF_UP;

    private MoneyConstants() {
    }

    public static BigDecimal normalizeStorageAmount(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(DATABASE_SCALE, DEFAULT_ROUNDING_MODE);
    }

    public static BigDecimal normalizeDisplayAmount(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(DISPLAY_SCALE, DEFAULT_ROUNDING_MODE);
    }
}

