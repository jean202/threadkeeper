package com.jean325.threadkeeper.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jean325.threadkeeper.system.api.SystemController;
import com.jean325.threadkeeper.system.application.ShutdownService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SystemController.class)
class LoopbackHostFilterTest {

    @Autowired MockMvc mockMvc;
    @MockBean ShutdownService shutdownService;

    @ParameterizedTest
    @ValueSource(strings = {"localhost:8080", "127.0.0.1:8080", "[::1]:8080", "LOCALHOST", "127.0.0.1"})
    void letsLoopbackHostsThrough(String host) throws Exception {
        shutdown(host).andExpect(status().isAccepted());
    }

    // DNS rebinding: the page's own name now resolves to 127.0.0.1, so the
    // browser sends it same-origin, but the Host header still names that page.
    @ParameterizedTest
    @ValueSource(strings = {"attacker.example", "attacker.example:8080", "localhost.attacker.example:8080",
            "192.168.0.10:8080", ""})
    void refusesAnyOtherHost(String host) throws Exception {
        shutdown(host)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("HOST_NOT_ALLOWED"));
        verify(shutdownService, never()).requestShutdown();
    }

    @Test
    void readsTheHostWithoutItsPort() {
        assertThat(LoopbackHostFilter.hostName("Example.COM:3000")).isEqualTo("example.com");
        assertThat(LoopbackHostFilter.hostName("[::1]:8080")).isEqualTo("[::1]");
        assertThat(LoopbackHostFilter.hostName(null)).isEmpty();
    }

    private org.springframework.test.web.servlet.ResultActions shutdown(String host) throws Exception {
        return mockMvc.perform(post("/api/v1/system/shutdown")
                .header(HttpHeaders.HOST, host)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"));
    }
}
