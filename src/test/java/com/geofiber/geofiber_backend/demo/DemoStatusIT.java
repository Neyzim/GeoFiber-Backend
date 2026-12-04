package com.geofiber.geofiber_backend.demo;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DemoStatusIT extends IntegrationTest {
    @Test
    void statusIsPublicAndEnabledInTests() throws Exception {
        mvc.perform(get("/api/v1/demo"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.enabled").value(true));
    }
}
