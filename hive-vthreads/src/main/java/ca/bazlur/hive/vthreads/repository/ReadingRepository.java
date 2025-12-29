package ca.bazlur.hive.vthreads.repository;

import ca.bazlur.hive.vthreads.model.TemperatureReading;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

@Repository
public class ReadingRepository {
    private final JdbcTemplate jdbcTemplate;

    public ReadingRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void save(TemperatureReading reading) {
        jdbcTemplate.update("""
                        INSERT INTO readings (sensor_id, temperature, reading_time)
                        VALUES (?, ?, ?)
                        """,
                reading.sensorId(),
                reading.temperature(),
                Timestamp.from(reading.timestamp()));
    }

    public TemperatureReading latest(String sensorId) {
        List<TemperatureReading> result = jdbcTemplate.query("""
                        SELECT sensor_id, temperature, reading_time
                        FROM readings
                        WHERE sensor_id = ?
                        ORDER BY reading_time DESC
                        LIMIT 1
                        """,
                readingRowMapper(),
                sensorId);
        return result.isEmpty() ? null : result.getFirst();
    }

    public List<TemperatureReading> history(String sensorId) {
        if (sensorId == null || sensorId.isBlank()) {
            return jdbcTemplate.query("""
                            SELECT sensor_id, temperature, reading_time
                            FROM readings
                            ORDER BY reading_time DESC
                            """,
                    readingRowMapper());
        }
        return jdbcTemplate.query("""
                        SELECT sensor_id, temperature, reading_time
                        FROM readings
                        WHERE sensor_id = ?
                        ORDER BY reading_time DESC
                        """,
                readingRowMapper(),
                sensorId);
    }

    public List<TemperatureReading> latestSnapshot() {
        return jdbcTemplate.query("""
                        SELECT DISTINCT ON (sensor_id) sensor_id, temperature, reading_time
                        FROM readings
                        ORDER BY sensor_id, reading_time DESC
                        """,
                readingRowMapper());
    }

    private RowMapper<TemperatureReading> readingRowMapper() {
        return (rs, rowNum) -> new TemperatureReading(
                rs.getString("sensor_id"),
                rs.getDouble("temperature"),
                rs.getTimestamp("reading_time").toInstant()
        );
    }
}
