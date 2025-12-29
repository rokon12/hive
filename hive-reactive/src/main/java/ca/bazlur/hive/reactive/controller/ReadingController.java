package ca.bazlur.hive.reactive.controller;

import ca.bazlur.hive.reactive.model.BuildingStatus;
import ca.bazlur.hive.reactive.model.TemperatureReading;
import ca.bazlur.hive.reactive.repository.ReadingRepository;
import ca.bazlur.hive.reactive.service.IngestionService;
import ca.bazlur.hive.reactive.service.SseBroadcaster;
import ca.bazlur.hive.reactive.service.StatusService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;

@RestController
@RequestMapping("/api")
public class ReadingController {
    private final IngestionService ingestionService;
    private final ReadingRepository repository;
    private final StatusService statusService;
    private final SseBroadcaster broadcaster;

    public ReadingController(
            IngestionService ingestionService,
            ReadingRepository repository,
            StatusService statusService,
            SseBroadcaster broadcaster
    ) {
        this.ingestionService = ingestionService;
        this.repository = repository;
        this.statusService = statusService;
        this.broadcaster = broadcaster;
    }

    @PostMapping("/readings")
    public Mono<ResponseEntity<Void>> submit(@Valid @RequestBody TemperatureReading reading) {
        return ingestionService.process(reading)
                .thenReturn(ResponseEntity.accepted().build());
    }

    @GetMapping("/readings/{sensorId}")
    public Mono<TemperatureReading> latest(@PathVariable("sensorId") String sensorId) {
        return repository.latest(sensorId)
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Sensor not found")));
    }

    @GetMapping("/readings/history")
    public Flux<TemperatureReading> history(@RequestParam(value = "sensorId", required = false) String sensorId) {
        return repository.history(sensorId);
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<TemperatureReading>> stream() {
        // Heartbeat every 15 seconds to keep connection alive
        Flux<ServerSentEvent<TemperatureReading>> heartbeat = Flux.interval(Duration.ofSeconds(15))
                .map(tick -> ServerSentEvent.<TemperatureReading>builder()
                        .comment("heartbeat")
                        .build());

        // Actual data stream
        Flux<ServerSentEvent<TemperatureReading>> data = broadcaster.flux()
                .map(reading -> ServerSentEvent.<TemperatureReading>builder(reading).build());

        // Merge both streams
        return Flux.merge(heartbeat, data);
    }

    @GetMapping("/status")
    public Mono<BuildingStatus> status() {
        return statusService.status();
    }
}
