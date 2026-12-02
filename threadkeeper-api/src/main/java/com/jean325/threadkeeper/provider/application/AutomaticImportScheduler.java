package com.jean325.threadkeeper.provider.application;

import com.jean325.threadkeeper.provider.dto.ProviderConnectionResponse;
import com.jean325.threadkeeper.provider.dto.RunProviderImportRequest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class AutomaticImportScheduler {
    private static final Logger log = LoggerFactory.getLogger(AutomaticImportScheduler.class);
    private final ProviderConnectionService service;
    private final ImportSchedulerProperties properties;
    private final Clock clock;
    private final Map<Long, Instant> lastAttempts = new HashMap<>();

    public AutomaticImportScheduler(ProviderConnectionService service, ImportSchedulerProperties properties, Clock clock) {
        this.service = service;
        this.properties = properties;
        this.clock = clock;
    }

    @Scheduled(initialDelayString = "${threadkeeper.import-scheduler.initial-delay-ms:10000}",
            fixedDelayString = "${threadkeeper.import-scheduler.check-delay-ms:3600000}")
    public synchronized void runDueImport() {
        if (!properties.isEnabled()) return;
        Set<String> targets = Arrays.stream(properties.getTarget().split(","))
                .map(String::trim).map(t -> t.toLowerCase(Locale.ROOT)).collect(Collectors.toSet());
        for (ProviderConnectionResponse connection : service.listConnections()) {
            if ("DISCONNECTED".equals(connection.status())) continue;
            if (properties.getConnectionId() > 0 && connection.id() != properties.getConnectionId()) continue;
            String target = connection.provider().toLowerCase(Locale.ROOT);
            if (!targets.contains(target)) continue;
            var request = new RunProviderImportRequest(properties.getMigratorPath(), properties.getBridgePath(),
                    properties.getProfile(), target, properties.isIncludeSensitive());
            if (request.needsMigrator() && !request.hasMigratorPath()) {
                log.warn("Automatic import: target '{}' needs migrator-path; skipping.", target);
                continue;
            }
            Instant cutoff = clock.instant().minus(Duration.ofHours(properties.getStalenessThresholdHours()));
            Instant lastAttempt = lastAttempts.get(connection.id());
            // Every process start catches up once. Later ticks respect successful manual imports too.
            if (lastAttempt != null && (lastAttempt.isAfter(cutoff)
                    || (connection.lastImportAt() != null && connection.lastImportAt().isAfter(cutoff)))) continue;
            lastAttempts.put(connection.id(), clock.instant());
            try {
                service.runImport(connection.id(), request);
                log.info("Automatic import completed for connection id={} ({}).", connection.id(), target);
            } catch (Exception failure) {
                log.warn("Automatic import failed for connection id={} ({}).", connection.id(), target);
                try {
                    service.recordImportFailure(connection.id(), failure);
                } catch (Exception recordingFailure) {
                    log.warn("Could not persist import failure for connection id={}.", connection.id());
                }
            }
        }
    }
}
