package com.smartcgpa.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcgpa.dto.GoogleAuthRequest;
import com.smartcgpa.dto.LoginRequest;
import com.smartcgpa.dto.RegisterRequest;
import com.smartcgpa.dto.ResetPasswordRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EndpointRateLimitIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ClientIpRateLimiter clientIpRateLimiter;

    @Autowired
    private LoginAttemptLimiter loginAttemptLimiter;

    @BeforeEach
    void setUp() {
        clientIpRateLimiter.reset();
        loginAttemptLimiter.reset();
    }

    @Test
    @DisplayName("POST /api/auth/login should be rate-limited after 30 requests per minute (college WiFi)")
    void shouldRateLimitLoginEndpoint() throws Exception {
        String testIp = "198.51.100.1";

        // Make 30 requests (all processed without 429, even if 401
        // BadCredentials). A different account each time models many
        // students behind one college-WiFi address: the per-(account, IP)
        // failed-login cooldown must not turn into a per-IP lockout.
        for (int i = 0; i < 30; i++) {
            String requestJson = objectMapper.writeValueAsString(
                    new LoginRequest("student" + i + "@annauniv.edu", "Password123!"));
            mockMvc.perform(post("/api/auth/login")
                            .with(req -> {
                                req.setRemoteAddr(testIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestJson))
                    .andExpect(status().is(org.hamcrest.Matchers.not(429)));
        }
        String requestJson = objectMapper.writeValueAsString(
                new LoginRequest("student31@annauniv.edu", "Password123!"));

        // 31st request must receive HTTP 429 Too Many Requests
        mockMvc.perform(post("/api/auth/login")
                        .with(req -> {
                            req.setRemoteAddr(testIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andExpect(jsonPath("$.detail").value("Too many login attempts. Please try again later."));
    }

    @Test
    @DisplayName("POST /api/auth/register should be rate-limited after 20 requests per minute (college WiFi)")
    void shouldRateLimitRegisterEndpoint() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "newstudent@annauniv.edu",
                "Password123!",
                "New Student",
                "Anna University",
                "CEG",
                "CSE",
                "2021",
                2021,
                "111421104999"
        );
        String requestJson = objectMapper.writeValueAsString(request);
        String testIp = "198.51.100.2";

        // 20 requests allowed
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(post("/api/auth/register")
                            .with(req -> {
                                req.setRemoteAddr(testIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestJson))
                    .andExpect(status().is(org.hamcrest.Matchers.not(429)));
        }

        // 21st request must receive HTTP 429
        mockMvc.perform(post("/api/auth/register")
                        .with(req -> {
                            req.setRemoteAddr(testIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andExpect(jsonPath("$.detail").value("Too many registration attempts. Please try again later."));
    }

    @Test
    @DisplayName("POST /api/auth/google should be rate-limited after 30 requests per minute (college WiFi)")
    void shouldRateLimitGoogleLoginEndpoint() throws Exception {
        GoogleAuthRequest request = new GoogleAuthRequest("invalid-token-for-test");
        String requestJson = objectMapper.writeValueAsString(request);
        String testIp = "198.51.100.3";

        for (int i = 0; i < 30; i++) {
            mockMvc.perform(post("/api/auth/google")
                            .with(req -> {
                                req.setRemoteAddr(testIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestJson))
                    .andExpect(status().is(org.hamcrest.Matchers.not(429)));
        }

        // 31st request must receive HTTP 429
        mockMvc.perform(post("/api/auth/google")
                        .with(req -> {
                            req.setRemoteAddr(testIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andExpect(jsonPath("$.detail").value("Too many Google sign-in attempts. Please try again later."));
    }

    @Test
    @DisplayName("POST /api/marksheet/parse-guest: per-client 10/min, other clients on same IP unaffected")
    void shouldRateLimitGuestMarksheetParseEndpoint() throws Exception {
        byte[] validPng = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        MockMultipartFile file = new MockMultipartFile("file", "marksheet.png", "image/png", validPng);
        String testIp = "198.51.100.4";

        for (int i = 0; i < 10; i++) {
            mockMvc.perform(multipart("/api/marksheet/parse-guest")
                            .file(file)
                            .header("X-Client-Id", "guest-client-0001")
                            .with(req -> {
                                req.setRemoteAddr(testIp);
                                return req;
                            }))
                    .andExpect(status().is(org.hamcrest.Matchers.not(429)));
        }

        // 11th request from the same client is rate-limited...
        mockMvc.perform(multipart("/api/marksheet/parse-guest")
                        .file(file)
                        .header("X-Client-Id", "guest-client-0001")
                        .with(req -> {
                            req.setRemoteAddr(testIp);
                            return req;
                        }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andExpect(jsonPath("$.detail").value(EndpointRateLimitInterceptor.EXTRACTION_LIMIT_MESSAGE));

        // ...but a different client behind the same college-WiFi IP is not.
        mockMvc.perform(multipart("/api/marksheet/parse-guest")
                        .file(file)
                        .header("X-Client-Id", "guest-client-0002")
                        .with(req -> {
                            req.setRemoteAddr(testIp);
                            return req;
                        }))
                .andExpect(status().is(org.hamcrest.Matchers.not(429)));
    }

    @Test
    @DisplayName("POST /api/auth/reset-password should be rate-limited after 20 requests per minute (college WiFi)")
    void shouldRateLimitResetPasswordEndpoint() throws Exception {
        ResetPasswordRequest request = new ResetPasswordRequest("123456", "NewValidPassword123!");
        String requestJson = objectMapper.writeValueAsString(request);
        String testIp = "198.51.100.5";

        // 20 requests processed (returns 400 Bad Request because token is invalid, but not 429)
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(post("/api/auth/reset-password")
                            .with(req -> {
                                req.setRemoteAddr(testIp);
                                return req;
                            })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestJson))
                    .andExpect(status().is(org.hamcrest.Matchers.not(429)));
        }

        // 21st request must receive HTTP 429 Too Many Requests
        mockMvc.perform(post("/api/auth/reset-password")
                        .with(req -> {
                            req.setRemoteAddr(testIp);
                            return req;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.title").value("Too Many Requests"))
                .andExpect(jsonPath("$.detail").value("Too many password reset verification attempts. Please try again later."));
    }
}

