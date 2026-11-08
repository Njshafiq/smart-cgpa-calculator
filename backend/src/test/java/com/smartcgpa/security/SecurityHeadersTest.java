package com.smartcgpa.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityHeadersTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("Should include aligned Content-Security-Policy supporting Google Identity and Fonts")
    void shouldIncludeAlignedContentSecurityPolicy() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("Content-Security-Policy"))
                .andExpect(header().string("Content-Security-Policy", containsString("script-src 'self' https://accounts.google.com/gsi/client")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-src https://accounts.google.com")))
                .andExpect(header().string("Content-Security-Policy", containsString("connect-src 'self' https://accounts.google.com")))
                .andExpect(header().string("Content-Security-Policy", containsString("style-src 'self' 'unsafe-inline' https://fonts.googleapis.com")))
                .andExpect(header().string("Content-Security-Policy", containsString("font-src 'self' data: https://fonts.gstatic.com")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.not(containsString("unsafe-eval"))));
    }

    @Test
    @DisplayName("Should include Permissions-Policy header restricting camera, microphone, and geolocation")
    void shouldIncludePermissionsPolicyHeader() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(header().exists("Permissions-Policy"))
                .andExpect(header().string("Permissions-Policy", containsString("camera=()")))
                .andExpect(header().string("Permissions-Policy", containsString("microphone=()")))
                .andExpect(header().string("Permissions-Policy", containsString("geolocation=()")));
    }

    @Test
    @DisplayName("Should include standard security headers (X-Frame-Options, X-Content-Type-Options, HSTS)")
    void shouldIncludeStandardSecurityHeaders() throws Exception {
        mockMvc.perform(get("/actuator/health").secure(true))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().exists("Strict-Transport-Security"));
    }
}

