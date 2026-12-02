package com.jean325.threadkeeper.system.api;

import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jean325.threadkeeper.system.application.ShutdownService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SystemController.class)
class SystemControllerTest {

    @Autowired MockMvc mockMvc;
    @MockBean ShutdownService shutdownService;

    @Test
    void acceptsAJsonShutdownRequest() throws Exception {
        mockMvc.perform(post("/api/v1/system/shutdown")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isAccepted());

        verify(shutdownService).requestShutdown();
    }

    // A page on another site can send a "simple" cross-origin POST without
    // asking first. Only JSON forces the browser to preflight, and the
    // preflight is where CORS turns a foreign origin away.
    @Test
    void refusesARequestThatIsNotJson() throws Exception {
        mockMvc.perform(post("/api/v1/system/shutdown")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        mockMvc.perform(post("/api/v1/system/shutdown"))
                .andExpect(status().isUnsupportedMediaType());

        verify(shutdownService, never()).requestShutdown();
    }

    @Test
    void refusesThePreflightFromAnotherOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/system/shutdown")
                        .header(HttpHeaders.ORIGIN, "https://example.com")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "content-type"))
                .andExpect(status().isForbidden());
    }
}
