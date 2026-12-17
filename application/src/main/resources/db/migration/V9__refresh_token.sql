-- Phase 8: refresh tokens of the web client (ADR-8). The raw token lives only in an HttpOnly cookie;
-- the database keeps its SHA-256 hash, so a leaked table does not give working tokens.
-- Every refresh rotates the token: the used one is revoked and points to its successor (replaced_by).
-- All tokens of one sign-in share family_id: reuse of a revoked token revokes the whole family.
CREATE TABLE refresh_token (
    id          UUID PRIMARY KEY,
    user_id     UUID        NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    family_id   UUID        NOT NULL,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at  TIMESTAMP WITH TIME ZONE,
    replaced_by UUID
);

CREATE INDEX idx_refresh_token_family ON refresh_token (family_id);
CREATE INDEX idx_refresh_token_user ON refresh_token (user_id, expires_at);
