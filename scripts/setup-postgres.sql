-- Local PostgreSQL Initialization Script (No Docker for Version 1.0)
-- Run as a PostgreSQL superuser (e.g. postgres):
--   psql -U postgres -v app_password="'replace_with_local_password'" -f scripts/setup-postgres.sql
--
-- Note: The application role is created with NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS
-- in accordance with Section 8.2 of the Master Project Implementation Document
-- (PostgreSQL Row-Level Security defense in depth).

\set ON_ERROR_STOP on

SELECT format(
    'CREATE ROLE inventory_app WITH LOGIN PASSWORD %L NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS',
    :'app_password'
)
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'inventory_app')
\gexec

SELECT 'CREATE DATABASE enterprise_inventory_dev OWNER inventory_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'enterprise_inventory_dev')
\gexec

SELECT 'CREATE DATABASE enterprise_inventory_test OWNER inventory_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'enterprise_inventory_test')
\gexec

\connect enterprise_inventory_dev
GRANT ALL ON SCHEMA public TO inventory_app;

\connect enterprise_inventory_test
GRANT ALL ON SCHEMA public TO inventory_app;

