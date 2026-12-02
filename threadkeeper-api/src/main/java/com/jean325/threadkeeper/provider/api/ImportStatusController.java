package com.jean325.threadkeeper.provider.api;

import com.jean325.threadkeeper.provider.application.ImportSchedulerProperties;
import com.jean325.threadkeeper.provider.application.ProviderConnectionService;
import com.jean325.threadkeeper.provider.dto.ProviderConnectionResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ImportStatusController {
    private final ImportSchedulerProperties properties;
    private final ProviderConnectionService service;

    public ImportStatusController(ImportSchedulerProperties properties, ProviderConnectionService service) {
        this.properties = properties;
        this.service = service;
    }

    @GetMapping("/api/v1/import-status")
    public ImportStatusResponse status() {
        var targets = Arrays.stream(properties.getTarget().split(","))
                .map(String::trim).map(t -> t.toLowerCase(Locale.ROOT)).toList();
        var connections = service.listConnections().stream()
                .filter(c -> !"DISCONNECTED".equals(c.status()))
                .filter(c -> properties.getConnectionId() <= 0 || c.id() == properties.getConnectionId())
                .filter(c -> targets.contains(c.provider().toLowerCase(Locale.ROOT)))
                .toList();
        return new ImportStatusResponse(properties.isEnabled(), properties.getCheckDelayMs(), connections);
    }

    public record ImportStatusResponse(boolean enabled, long checkDelayMs, List<ProviderConnectionResponse> connections) {}
}
