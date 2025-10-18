CREATE TABLE mosque (
    id VARCHAR(64) PRIMARY KEY,
    name VARCHAR(200) NOT NULL,
    address VARCHAR(300),
    lat DOUBLE PRECISION,
    lng DOUBLE PRECISION,
    timezone VARCHAR(64) DEFAULT 'America/Vancouver'
);

CREATE TABLE source (
    id SERIAL PRIMARY KEY,
    mosque_id VARCHAR(64) REFERENCES mosque(id) ON DELETE CASCADE,
    kind VARCHAR(32) NOT NULL,
    url VARCHAR(500) NOT NULL,
    connector VARCHAR(64) NOT NULL,
    recipe_json JSONB,
    enabled BOOLEAN DEFAULT TRUE
);

CREATE TABLE prayer_time (
    id SERIAL PRIMARY KEY,
    mosque_id VARCHAR(64) REFERENCES mosque(id) ON DELETE CASCADE,
    date DATE NOT NULL,
    payload JSONB NOT NULL,
    updated_at TIMESTAMPTZ DEFAULT NOW(),
    CONSTRAINT uq_mosque_date UNIQUE (mosque_id, date)
);

CREATE TABLE run_log (
    id SERIAL PRIMARY KEY,
    mosque_id VARCHAR(64),
    status VARCHAR(16) NOT NULL,
    message TEXT,
    started_at TIMESTAMPTZ DEFAULT NOW(),
    finished_at TIMESTAMPTZ
);
