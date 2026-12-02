package com.jean325.threadkeeper.provider.api;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jean325.threadkeeper.provider.application.BridgeImportClient;
import com.jean325.threadkeeper.provider.dto.BridgeImportPayload;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProviderConnectionRunImportControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private BridgeImportClient bridgeImportClient;

    @Test
    void runsBridgeImportAndPersistsSourceSessions() throws Exception {
        when(bridgeImportClient.runImport(any(), any())).thenReturn(new BridgeImportPayload(
                "2026-04-29T00:00:00Z",
                List.of("CODEX"),
                List.of(new BridgeImportPayload.SourceSessionPayload(
                        "CODEX",
                        "session-run-1",
                        "sessions",
                        "/Users/jean325/.codex/sessions/session-run-1.json",
                        "Bridge imported session",
                        "2026-04-29T00:00:00Z",
                        "{\"itemId\":\"codex:sessions\"}",
                        null,
                        null,
                        null,
                        null,
                        null
                ))
        ));

        String created = mockMvc.perform(post("/api/v1/provider-connections")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "provider": "CODEX",
                                  "accountLabel": "default",
                                  "homePath": "/Users/jean325/.codex/sessions"
                                }
                                """))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long connectionId = new com.fasterxml.jackson.databind.ObjectMapper().readTree(created).get("id").asLong();

        mockMvc.perform(post("/api/v1/provider-connections/" + connectionId + "/imports/run")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "migratorPath": "/tmp/agent-state-migrator",
                                  "profile": "full",
                                  "target": "codex",
                                  "includeSensitive": false
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$[0].provider").value("CODEX"))
                .andExpect(jsonPath("$[0].providerSessionKey").value("session-run-1"));
    }
    @Test
    void failedImportPersistsAnErrorAndALaterSuccessClearsIt() throws Exception {
        String response = mockMvc.perform(post("/api/v1/provider-connections")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"provider\":\"CLAUDE\",\"accountLabel\":\"retry\",\"homePath\":null}"))
                .andReturn().getResponse().getContentAsString();
        long id = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response).get("id").asLong();
        when(bridgeImportClient.runImport(any(), any())).thenThrow(
                new com.jean325.threadkeeper.global.error.ApiException("BRIDGE_IMPORT_FAILED", "unavailable", org.springframework.http.HttpStatus.BAD_GATEWAY));
        mockMvc.perform(post("/api/v1/provider-connections/" + id + "/imports/run")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadGateway());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/api/v1/provider-connections/" + id + "/imports/latest"))
                .andExpect(jsonPath("$.status").value("ERROR"))
                .andExpect(jsonPath("$.lastErrorMessage").value(org.hamcrest.Matchers.containsString("BRIDGE_IMPORT_FAILED")));
        org.mockito.Mockito.doReturn(
                new BridgeImportPayload("2026-11-15T00:00:00Z", List.of("CLAUDE"), List.of()))
                .when(bridgeImportClient).runImport(any(), any());
        mockMvc.perform(post("/api/v1/provider-connections/" + id + "/imports/run")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(
                "/api/v1/provider-connections/" + id + "/imports/latest"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.lastErrorMessage").isEmpty());
    }
}
