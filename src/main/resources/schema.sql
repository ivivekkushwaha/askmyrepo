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