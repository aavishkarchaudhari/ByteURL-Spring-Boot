CREATE SEQUENCE link_code_seq AS BIGINT START WITH 1 INCREMENT BY 1 NO CYCLE;

CREATE TABLE links (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    code VARCHAR(32) COLLATE "C" NOT NULL UNIQUE,
    destination_url VARCHAR(2048) NOT NULL,
    title VARCHAR(120),
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'DISABLED')),
    expires_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    deleted_at TIMESTAMPTZ
);

CREATE INDEX links_user_created_at_idx ON links (user_id, created_at DESC);
CREATE INDEX links_user_id_idx ON links (user_id);
