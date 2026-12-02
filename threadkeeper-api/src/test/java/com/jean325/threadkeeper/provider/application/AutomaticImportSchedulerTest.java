package com.jean325.threadkeeper.provider.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.jean325.threadkeeper.provider.dto.ProviderConnectionResponse;
import com.jean325.threadkeeper.provider.dto.RunProviderImportRequest;
import java.time.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AutomaticImportSchedulerTest {
    private final Instant now = Instant.parse("2026-11-15T00:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final ProviderConnectionService service = mock(ProviderConnectionService.class);
    private final ImportSchedulerProperties props = new ImportSchedulerProperties();

    private ProviderConnectionResponse connection(long id, String provider, String status) {
        return new ProviderConnectionResponse(id, provider, "default", "/sessions", status, now, null, 0L);
    }

    @Test
    void disabledDoesNotImport() {
        new AutomaticImportScheduler(service, props, clock).runDueImport();
        verifyNoInteractions(service);
    }

    @Test
    void importsEachConnectedProviderAtStartupEvenWhenTheLastImportWasRecent() {
        props.setEnabled(true);
        when(service.listConnections()).thenReturn(List.of(
                connection(1, "CODEX", "ACTIVE"), connection(2, "CLAUDE", "ACTIVE"),
                connection(3, "GEMINI", "ACTIVE"), connection(4, "CODEX", "DISCONNECTED")));
        new AutomaticImportScheduler(service, props, clock).runDueImport();
        var requests = ArgumentCaptor.forClass(RunProviderImportRequest.class);
        verify(service).runImport(eq(1L), requests.capture());
        assertThat(requests.getValue().target()).isEqualTo("codex");
        verify(service).runImport(eq(2L), requests.capture());
        assertThat(requests.getValue().target()).isEqualTo("claude");
        verify(service, times(2)).runImport(any(), any());
    }

    @Test
    void failureIsRecordedWithoutBlockingOtherProvidersAndIsRetriedNextHour() {
        props.setEnabled(true);
        when(service.listConnections()).thenReturn(List.of(
                connection(1, "CODEX", "ERROR"), connection(2, "CLAUDE", "ACTIVE")));
        when(service.runImport(eq(1L), any())).thenThrow(new RuntimeException("bridge failed"));
        var current = new java.util.concurrent.atomic.AtomicReference<>(now);
        Clock ticking = mock(Clock.class);
        when(ticking.instant()).thenAnswer(ignored -> current.get());
        var scheduler = new AutomaticImportScheduler(service, props, ticking);
        scheduler.runDueImport();
        verify(service).runImport(eq(2L), any());
        scheduler.runDueImport();
        verify(service, times(1)).runImport(eq(1L), any());
        current.set(now.plusSeconds(3600));
        scheduler.runDueImport();
        verify(service, times(2)).runImport(eq(1L), any());
    }

    @Test
    void optionalConnectionFilterIsRespected() {
        props.setEnabled(true);
        props.setConnectionId(2);
        when(service.listConnections()).thenReturn(List.of(
                connection(1, "CODEX", "ACTIVE"), connection(2, "CLAUDE", "ACTIVE")));
        new AutomaticImportScheduler(service, props, clock).runDueImport();
        verify(service, never()).runImport(eq(1L), any());
        verify(service).runImport(eq(2L), any());
    }
}
