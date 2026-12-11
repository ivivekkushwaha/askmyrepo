CREATE TABLE IF NOT EXISTS usage_counter (
    id   VARCHAR(200) PRIMARY KEY,
    day  DATE NOT NULL,
    used INT NOT NULL DEFAULT 0
    );

CREATE TABLE IF NOT EXISTS index_job (
    repo_key   VARCHAR(300) PRIMARY KEY,
    state      VARCHAR(20) NOT NULL,
    done       INT NOT NULL DEFAULT 0,
    total      INT NOT NULL DEFAULT 0,
    message    VARCHAR(500),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    indexed_at TIMESTAMPTZ
    );

CREATE TABLE IF NOT EXISTS user_plan (
    user_id    VARCHAR(100) PRIMARY KEY,
    login      VARCHAR(100),
    plan       VARCHAR(20) NOT NULL,
    starts_at  TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );

ALTER TABLE user_plan ADD COLUMN IF NOT EXISTS login VARCHAR(100);

CREATE TABLE IF NOT EXISTS plan_grant_log (
    id         BIGSERIAL PRIMARY KEY,
    user_id    VARCHAR(100) NOT NULL,
    login      VARCHAR(100),
    plan       VARCHAR(20) NOT NULL,
    days       INT NOT NULL,
    action     VARCHAR(20) NOT NULL,
    granted_by VARCHAR(100) NOT NULL,
    source     VARCHAR(50) NOT NULL DEFAULT 'manual',
    note       VARCHAR(300),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
    );