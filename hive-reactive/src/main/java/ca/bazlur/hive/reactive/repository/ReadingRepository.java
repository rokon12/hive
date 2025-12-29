package ca.bazlur.hive.reactive.repository;

import ca.bazlur.hive.reactive.model.TemperatureReading;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;

@Repository
public class ReadingRepository {
    private final DatabaseClient databaseClient;

    public ReadingRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Mono<Void> save(TemperatureReading reading) {
        return databaseClient.sql("""
                        INSERT INTO readings (sensor_id, temperature, reading_time)
                        VALUES (:sensorId, :temperature, :readingTime)
                        """)
                .bind("sensorId", reading.sensorId())
                .bind("temperature", reading.temperature())
                .bind("readingTime", reading.timestamp())
                .then();
    }

    public Mono<TemperatureReading> latest(String sensorId) {
        return databaseClient.sql("""
                        SELECT sensor_id, temperature, reading_time
                        FROM readings
                        WHERE sensor_id = :sensorId
                        ORDER BY reading_time DESC
                        LIMIT 1
                        """)
                .bind("sensorId", sensorId)
                .map((row, metadata) -> new TemperatureReading(
                        row.get("sensor_id", String.class),
                        row.get("temperature", Double.class),
                        row.get("reading_time", Instant.class)
                ))
                .one();
    }

    public Flux<TemperatureReading> history(String sensorId) {
        if (sensorId == null || sensorId.isBlank()) {
            return databaseClient.sql("""
                            SELECT sensor_id, temperature, reading_time
                            FROM readings
                            ORDER BY reading_time DESC
                            """)
                    .map((row, metadata) -> new TemperatureReading(
                            row.get("sensor_id", String.class),
                            row.get("temperature", Double.class),
                            row.get("reading_time", Instant.class)
                    ))
                    .all();
        }
        return databaseClient.sql("""
                        SELECT sensor_id, temperature, reading_time
                        FROM readings
                        WHERE sensor_id = :sensorId
                        ORDER BY reading_time DESC
                        """)
                .bind("sensorId", sensorId)
                .map((row, metadata) -> new TemperatureReading(
                        row.get("sensor_id", String.class),
                        row.get("temperature", Double.class),
                        row.get("reading_time", Instant.class)
                ))
                .all();
    }

    public Flux<TemperatureReading> latestSnapshot() {
        return databaseClient.sql("""
                        SELECT DISTINCT ON (sensor_id) sensor_id, temperature, reading_time
                        FROM readings
                        ORDER BY sensor_id, reading_time DESC
                        """)
                .map((row, metadata) -> new TemperatureReading(
                        row.get("sensor_id", String.class),
                        row.get("temperature", Double.class),
                        row.get("reading_time", Instant.class)
                ))
                .all();
    }
}
