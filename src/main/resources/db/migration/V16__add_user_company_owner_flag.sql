-- Track users who registered through the Company Owner signup flow so only registered,
-- authenticated Company Owners are authorized to create companies.

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS is_company_owner BOOLEAN NOT NULL DEFAULT FALSE;

