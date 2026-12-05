-- SOCENT-2: link local profiles to the OIDC identity (issuer + subject) of the shared login.
ALTER TABLE users ADD COLUMN oidc_issuer VARCHAR(255);
ALTER TABLE users ADD COLUMN oidc_subject VARCHAR(255);

CREATE UNIQUE INDEX uq_users_oidc_identity
    ON users (oidc_issuer, oidc_subject)
    WHERE oidc_subject IS NOT NULL;
