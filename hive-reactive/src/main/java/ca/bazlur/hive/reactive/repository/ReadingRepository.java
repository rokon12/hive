package ca.bazlur.hive.reactive.repository;

import ca.bazlur.hive.reactive.model.ReadingDetails;
import ca.bazlur.hive.reactive.model.TemperatureReading;
import ca.bazlur.hive.reactive.model.WeatherData;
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

    public Mono<Void> save(TemperatureReading reading, WeatherData weather) {
        return databaseClient.sql("""
                        INSERT INTO readings (
                            sensor_id,
                            temperature,
                            reading_time,
                            outdoor_temperature,
                            humidity,
                            wind_speed,
                            weather_location,
                            weather_fetched_at,
                            weather_available
                        )
                        VALUES (
                            :sensorId,
                            :temperature,
                            :readingTime,
                            :outdoorTemperature,
                            :humidity,
                            :windSpeed,
                            :weatherLocation,
                            :weatherFetchedAt,
                            :weatherAvailable
                        )
                        """)
                .bind("sensorId", reading.sensorId())
                .bind("temperature", reading.temperature())
                .bind("readingTime", reading.timestamp())
                .bind("outdoorTemperature", weather.temperature())
                .bind("humidity", weather.humidity())
                .bind("windSpeed", weather.windSpeed())
                .bind("weatherLocation", weather.location())
                .bind("weatherFetchedAt", weather.fetchedAt())
                .bind("weatherAvailable", weather.available())
                .then();
    }

    public Mono<ReadingDetails> latest(String sensorId) {
        return databaseClient.sql("""
                        SELECT sensor_id, temperature, reading_time,
                               outdoor_temperature, humidity, wind_speed,
                               weather_location, weather_fetched_at, weather_available
                        FROM readings
                        WHERE sensor_id = :sensorId
                        ORDER BY reading_time DESC
                        LIMIT 1
                        """)
                .bind("sensorId", sensorId)
                .map((row, metadata) -> new ReadingDetails(
                        row.get("sensor_id", String.class),
                        row.get("temperature", Double.class),
                        row.get("reading_time", Instant.class),
                        row.get("outdoor_temperature", Double.class),
                        row.get("humidity", Double.class),
                        row.get("wind_speed", Double.class),
                        row.get("weather_location", String.class),
                        row.get("weather_fetched_at", Instant.class),
                        Boolean.TRUE.equals(row.get("weather_available", Boolean.class))
                ))
                .one();
    }

    public Flux<ReadingDetails> history(String sensorId) {
        if (sensorId == null || sensorId.isBlank()) {
            return databaseClient.sql("""
                            SELECT sensor_id, temperature, reading_time,
                                   outdoor_temperature, humidity, wind_speed,
                                   weather_location, weather_fetched_at, weather_available
                            FROM readings
                            ORDER BY reading_time DESC
                            """)
                    .map((row, metadata) -> new ReadingDetails(
                            row.get("sensor_id", String.class),
                            row.get("temperature", Double.class),
                            row.get("reading_time", Instant.class),
                            row.get("outdoor_temperature", Double.class),
                            row.get("humidity", Double.class),
                            row.get("wind_speed", Double.class),
                            row.get("weather_location", String.class),
                            row.get("weather_fetched_at", Instant.class),
                            Boolean.TRUE.equals(row.get("weather_available", Boolean.class))
                    ))
                    .all();
        }
        return databaseClient.sql("""
                        SELECT sensor_id, temperature, reading_time,
                               outdoor_temperature, humidity, wind_speed,
                               weather_location, weather_fetched_at, weather_available
                        FROM readings
                        WHERE sensor_id = :sensorId
                        ORDER BY reading_time DESC
                        """)
                .bind("sensorId", sensorId)
                .map((row, metadata) -> new ReadingDetails(
                        row.get("sensor_id", String.class),
                        row.get("temperature", Double.class),
                        row.get("reading_time", Instant.class),
                        row.get("outdoor_temperature", Double.class),
                        row.get("humidity", Double.class),
                        row.get("wind_speed", Double.class),
                        row.get("weather_location", String.class),
                        row.get("weather_fetched_at", Instant.class),
                        Boolean.TRUE.equals(row.get("weather_available", Boolean.class))
                ))
                .all();
    }

    public Flux<TemperatureReading> latestTemperatures() {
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
