-- Phase 4 Foundation Baseline Migration
-- No complete business module tables belong in Phase 4.
-- Establishes Flyway schema history and a minimal baseline metadata table
-- to verify PostgreSQL migrations and Hibernate ddl-auto=validate.

CREATE TABLE IF NOT EXISTS platform_baseline_info (
    id SMALLINT PRIMARY KEY,
    baseline_version VARCHAR(32) NOT NULL,
    default_currency VARCHAR(3) NOT NULL,
    initialized_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO platform_baseline_info (id, baseline_version, default_currency)
VALUES (1, '1.0.0-phase4', 'ETB')
ON CONFLICT (id) DO NOTHING;

