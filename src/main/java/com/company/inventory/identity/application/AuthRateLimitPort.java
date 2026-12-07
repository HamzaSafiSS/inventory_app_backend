package com.company.inventory.identity.application;

public interface AuthRateLimitPort {

    void checkAndIncrement(String rateKey, int maxAttempts, long windowSeconds);

    void reset(String rateKey);
}

