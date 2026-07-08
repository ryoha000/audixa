-- Account-scoped device tokens include accountId in the signed payload.
-- Tokens issued before that change must re-register with Google OpenID proof.
DELETE FROM devices WHERE account_id = '117713546769512330199';

-- The legacy ownership migration only needs the stable Google subject.
-- Email/display name are refreshed from verified Google userinfo on registration.
UPDATE accounts
SET email = NULL,
    display_name = NULL
WHERE id = '117713546769512330199';
