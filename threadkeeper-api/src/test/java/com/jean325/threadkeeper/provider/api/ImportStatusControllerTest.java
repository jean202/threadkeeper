package com.jean325.threadkeeper.provider.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ImportStatusControllerTest {
    @Autowired MockMvc mvc;

    @Test
    void reportsEffectiveConfigurationAndConnections() throws Exception {
        mvc.perform(get("/api/v1/import-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.checkDelayMs").value(3600000))
                .andExpect(jsonPath("$.connections").isArray());
    }
}
