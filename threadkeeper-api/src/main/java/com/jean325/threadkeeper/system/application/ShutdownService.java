package com.jean325.threadkeeper.system.application;

import com.jean325.threadkeeper.global.error.ApiException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Service;

/**
 * Turns the whole local stack off by running scripts/stop.sh, the same script
 * the terminal uses. The script unloads this API last, so starting it is the
 * last thing this process does.
 */
@Service
public class ShutdownService {

    private static final Logger log = LoggerFactory.getLogger(ShutdownService.class);

    /** Long enough for the 202 to reach the browser before the web goes down. */
    private static final Duration DELAY = Duration.ofSeconds(1);

    private final Path stopScript;
    private final TaskScheduler scheduler;
    private final Clock clock;
    private final ScriptLauncher launcher;

    // bootRun runs in threadkeeper-api, so the repo root is its parent -- the
    // same way the bridge directory is found.
    @Autowired
    public ShutdownService(TaskScheduler scheduler, Clock clock) {
        this(
                Path.of("").toAbsolutePath().getParent().resolve("scripts/stop.sh"),
                scheduler,
                clock,
                ShutdownService::launch
        );
    }

    ShutdownService(Path stopScript, TaskScheduler scheduler, Clock clock, ScriptLauncher launcher) {
        this.stopScript = stopScript;
        this.scheduler = scheduler;
        this.clock = clock;
        this.launcher = launcher;
    }

    public void requestShutdown() {
        if (!Files.isRegularFile(stopScript)) {
            throw new ApiException(
                    "SHUTDOWN_SCRIPT_MISSING",
                    "The stop script was not found at " + stopScript + ".",
                    HttpStatus.INTERNAL_SERVER_ERROR
            );
        }
        log.info("Shutdown requested; running {} in {}.", stopScript, DELAY);
        scheduler.schedule(this::runStopScript, clock.instant().plus(DELAY));
    }

    private void runStopScript() {
        try {
            launcher.launch(stopScript);
        } catch (IOException e) {
            log.error("Could not run the stop script {}: {}", stopScript, e.getMessage());
        }
    }

    // Not waited on: the script's last step unloads this API. Its output joins
    // the API's own log.
    private static void launch(Path script) throws IOException {
        new ProcessBuilder(script.toString()).inheritIO().start();
    }

    @FunctionalInterface
    interface ScriptLauncher {
        void launch(Path script) throws IOException;
    }
}
