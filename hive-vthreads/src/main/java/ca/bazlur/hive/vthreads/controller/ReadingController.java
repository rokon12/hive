package ca.bazlur.hive.vthreads.controller;

import ca.bazlur.hive.vthreads.model.BuildingStatus;
import ca.bazlur.hive.vthreads.model.TemperatureReading;
import ca.bazlur.hive.vthreads.repository.ReadingRepository;
import ca.bazlur.hive.vthreads.service.IngestionService;
import ca.bazlur.hive.vthreads.service.SseBroadcaster;
import ca.bazlur.hive.vthreads.service.StatusService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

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
    public ResponseEntity<Void> submit(@Valid @RequestBody TemperatureReading reading) throws Exception {
        ingestionService.process(reading);
        return ResponseEntity.accepted().build();
    }

    @GetMapping("/readings/{sensorId}")
    public TemperatureReading latest(@PathVariable("sensorId") String sensorId) {
        TemperatureReading reading = repository.latest(sensorId);
        if (reading == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Sensor not found");
        }
        return reading;
    }

    @GetMapping("/readings/history")
    public List<TemperatureReading> history(@RequestParam(value = "sensorId", required = false) String sensorId) {
        return repository.history(sensorId);
    }

    @GetMapping("/stream")
    public SseEmitter stream() {
        return broadcaster.register();
    }

    @GetMapping("/status")
    public BuildingStatus status() {
        return statusService.status();
    }
}
