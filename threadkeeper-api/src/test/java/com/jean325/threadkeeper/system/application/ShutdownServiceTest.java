package com.jean325.threadkeeper.system.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.jean325.threadkeeper.global.error.ApiException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.TaskScheduler;

class ShutdownServiceTest {

    private final Instant now = Instant.parse("2026-10-05T09:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final TaskScheduler scheduler = mock(TaskScheduler.class);
    private final List<Path> launched = new ArrayList<>();

    @TempDir
    Path dir;

    @Test
    void runsTheStopScriptAfterTheResponseHasLeft() throws IOException {
        Path script = Files.createFile(dir.resolve("stop.sh"));
        ShutdownService service = new ShutdownService(script, scheduler, clock, launched::add);

        service.requestShutdown();

        // Nothing yet: the caller is still waiting for its 202.
        assertThat(launched).isEmpty();
        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        ArgumentCaptor<Instant> at = ArgumentCaptor.forClass(Instant.class);
        verify(scheduler).schedule(task.capture(), at.capture());
        assertThat(at.getValue()).isAfter(now);

        task.getValue().run();

        assertThat(launched).containsExactly(script);
    }

    @Test
    void refusesWhenTheStopScriptIsMissing() {
        ShutdownService service =
                new ShutdownService(dir.resolve("missing.sh"), scheduler, clock, launched::add);

        assertThatThrownBy(service::requestShutdown)
                .isInstanceOf(ApiException.class)
                .satisfies(ex -> {
                    ApiException api = (ApiException) ex;
                    assertThat(api.getCode()).isEqualTo("SHUTDOWN_SCRIPT_MISSING");
                    assertThat(api.getStatus()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
                });
        verify(scheduler, never()).schedule(any(Runnable.class), any(Instant.class));
    }

    @Test
    void aLaunchFailureIsLoggedRatherThanThrownIntoTheScheduler() throws IOException {
        Path script = Files.createFile(dir.resolve("stop.sh"));
        ShutdownService service = new ShutdownService(script, scheduler, clock, path -> {
            throw new IOException("permission denied");
        });

        service.requestShutdown();
        ArgumentCaptor<Runnable> task = ArgumentCaptor.forClass(Runnable.class);
        verify(scheduler).schedule(task.capture(), any(Instant.class));

        task.getValue().run();
    }
}
