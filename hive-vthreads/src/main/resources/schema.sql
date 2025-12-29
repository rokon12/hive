CREATE TABLE IF NOT EXISTS readings (
    id BIGSERIAL PRIMARY KEY,
    sensor_id TEXT NOT NULL,
    temperature DOUBLE PRECISION NOT NULL,
    reading_time TIMESTAMPTZ NOT NULL
);

CREATE INDEX IF NOT EXISTS readings_sensor_ts_idx
    ON readings (sensor_id, reading_time DESC);
