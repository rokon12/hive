package ca.bazlur.hive.reactive.service;

import ca.bazlur.hive.reactive.model.TemperatureReading;
import ca.bazlur.hive.reactive.repository.ReadingRepository;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class IngestionService {
    private final ReadingRepository repository;
    private final SseBroadcaster broadcaster;

    public IngestionService(ReadingRepository repository, SseBroadcaster broadcaster) {
        this.repository = repository;
        this.broadcaster = broadcaster;
    }

    public Mono<Void> process(TemperatureReading reading) {
        return Mono.when(
                repository.save(reading),
                broadcaster.broadcast(reading)
        ).then();
    }
}
