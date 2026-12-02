package com.jean325.threadkeeper.system.api;

import com.jean325.threadkeeper.system.application.ShutdownService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/system")
public class SystemController {

    private final ShutdownService shutdownService;

    public SystemController(ShutdownService shutdownService) {
        this.shutdownService = shutdownService;
    }

    /**
     * Stops the web, the database and this API. JSON only, though there is no
     * body to read: that is what makes a browser preflight a cross-origin call,
     * so CORS stands between another site and this endpoint. A site that
     * rebinds its own name to 127.0.0.1 skips CORS; LoopbackHostFilter refuses
     * that one by its Host header.
     */
    @PostMapping(path = "/shutdown", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void shutdown() {
        shutdownService.requestShutdown();
    }
}
