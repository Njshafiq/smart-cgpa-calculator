package com.smartcgpa.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.anyOf;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ActuatorSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /actuator/health should be accessible without authentication")
    void shouldAllowUnauthenticatedAccessToHealthEndpoint() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("Sensitive actuator endpoints (/actuator/env, heapdump, beans, mappings) must return 401 or 404")
    void shouldBlockAccessToSensitiveActuatorEndpoints() throws Exception {
        String[] sensitiveEndpoints = {
                "/actuator/env",
                "/actuator/beans",
                "/actuator/mappings",
                "/actuator/heapdump",
                "/actuator/configprops"
        };

        for (String endpoint : sensitiveEndpoints) {
            mockMvc.perform(get(endpoint))
                    .andExpect(status().is(anyOf(is(401), is(403), is(404))));
        }
    }
}

