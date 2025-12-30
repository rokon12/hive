package ca.bazlur.hive.reactive.model;

import java.util.Optional;

public record ProcessingResult(
        TemperatureReading reading,
        WeatherData weather,
        double deltaFromOutdoor,
        Optional<Alert> triggeredAlert
) {
    public ProcessingResult(TemperatureReading reading, WeatherData weather, double deltaFromOutdoor) {
        this(reading, weather, deltaFromOutdoor, Optional.empty());
    }

    public ProcessingResult withAlert(Alert alert) {
        return new ProcessingResult(reading, weather, deltaFromOutdoor, Optional.of(alert));
    }
}
