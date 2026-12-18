-- Seed initial platform Super Administrator account for UI login and platform administration.
-- Default credentials: superadmin@enterpriseinventory.com / SuperAdmin!2026 (change immediately outside local/dev).

SELECT set_config('app.rls_scope', 'PLATFORM_ADMIN', true);

INSERT INTO users (
    id,
    full_name,
    email,
    phone_number,
    password_hash,
    account_status,
    is_email_verified,
    is_phone_verified,
    failed_login_attempts,
    password_changed_at
)
SELECT
    '00000000-0000-0000-0003-000000000001'::uuid,
    'Hamza Safi',
    'superadmin@enterpriseinventory.com',
    NULL,
    '$2a$12$7/Qb3C3CMt/K.2NLH/ESY.FO9pMM06YzyD/VetcjWxtEzIwdQHmuy',
    'ACTIVE',
    TRUE,
    FALSE,
    0,
    CURRENT_TIMESTAMP
WHERE NOT EXISTS (
    SELECT 1
    FROM users
    WHERE id = '00000000-0000-0000-0003-000000000001'::uuid
       OR LOWER(email) = 'superadmin@enterpriseinventory.com'
);

INSERT INTO platform_role_assignments (
    id,
    user_id,
    role_id,
    status,
    assigned_by_user_id,
    assigned_at
)
SELECT
    '00000000-0000-0000-0004-000000000001'::uuid,
    u.id,
    r.id,
    'ACTIVE',
    u.id,
    CURRENT_TIMESTAMP
FROM users u
JOIN roles r ON r.role_code = 'SUPER_ADMINISTRATOR' AND r.company_id IS NULL
WHERE LOWER(u.email) = 'superadmin@enterpriseinventory.com'
ON CONFLICT (user_id, role_id) DO NOTHING;

SELECT set_config('app.rls_scope', '', true);
