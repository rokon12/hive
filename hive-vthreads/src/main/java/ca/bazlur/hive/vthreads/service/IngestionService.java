package ca.bazlur.hive.vthreads.service;

import ca.bazlur.hive.vthreads.model.TemperatureReading;
import ca.bazlur.hive.vthreads.repository.ReadingRepository;
import org.springframework.stereotype.Service;

import java.util.concurrent.StructuredTaskScope;

@Service
public class IngestionService {
    private final ReadingRepository repository;
    private final SseBroadcaster broadcaster;

    public IngestionService(ReadingRepository repository, SseBroadcaster broadcaster) {
        this.repository = repository;
        this.broadcaster = broadcaster;
    }

    public void process(TemperatureReading reading) throws Exception {
        try (var scope =  StructuredTaskScope.open()) {
            scope.fork(() -> repository.save(reading));
            scope.fork(() -> broadcaster.broadcast(reading));
            scope.join();
        }
    }
}
