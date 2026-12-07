package com.company.inventory.identity.domain;

import com.company.inventory.common.domain.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "auth_rate_limits")
public class AuthRateLimitEntity extends BaseEntity {

    @Column(name = "rate_key", nullable = false, length = 200, unique = true)
    private String rateKey;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "window_started_at", nullable = false)
    private Instant windowStartedAt;

    @Column(name = "blocked_until")
    private Instant blockedUntil;

    protected AuthRateLimitEntity() {
    }

    public AuthRateLimitEntity(String rateKey, Instant now) {
        this.rateKey = rateKey;
        this.attemptCount = 0;
        this.windowStartedAt = now;
    }

    public void resetWindow(Instant now) {
        this.attemptCount = 0;
        this.windowStartedAt = now;
        this.blockedUntil = null;
    }

    public void increment(Instant now, long windowSeconds, int maxAttempts) {
        if (windowStartedAt.plusSeconds(windowSeconds).isBefore(now)) {
            resetWindow(now);
        }
        this.attemptCount++;
        if (this.attemptCount > maxAttempts) {
            this.blockedUntil = windowStartedAt.plusSeconds(windowSeconds);
        }
    }

    public boolean isBlocked(Instant now) {
        return blockedUntil != null && blockedUntil.isAfter(now);
    }

    public String getRateKey() {
        return rateKey;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public Instant getWindowStartedAt() {
        return windowStartedAt;
    }

    public Instant getBlockedUntil() {
        return blockedUntil;
    }
}

