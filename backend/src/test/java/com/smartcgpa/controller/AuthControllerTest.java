package com.smartcgpa.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcgpa.dto.ForgotPasswordRequest;
import com.smartcgpa.dto.GoogleAuthRequest;
import com.smartcgpa.dto.LoginRequest;
import com.smartcgpa.dto.RegisterRequest;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.exception.EmailDeliveryException;
import com.smartcgpa.exception.InvalidGoogleTokenException;
import com.smartcgpa.service.EmailService;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.security.google.GoogleTokenVerifier;
import com.smartcgpa.security.google.GoogleUserClaims;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private com.smartcgpa.repository.PasswordResetTokenRepository tokenRepository;

    @Autowired
    private com.smartcgpa.security.ClientIpRateLimiter clientIpRateLimiter;

    @MockBean
    private GoogleTokenVerifier googleTokenVerifier;

    @MockBean
    private EmailService emailService;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        tokenRepository.deleteAll();
        userRepository.deleteAll();
        clientIpRateLimiter.reset();
    }

    @Test
    @DisplayName("Should register new student with academic details successfully")
    void shouldRegisterStudentSuccessfully() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "student1@annauniv.edu",
                "Password123!",
                "John Doe",
                "Anna University",
                "CEG",
                "CSE",
                "2021",
                2021,
                "111421104001"
        );

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.email").value("student1@annauniv.edu"))
                .andExpect(jsonPath("$.fullName").value("John Doe"));
    }

    @Test
    @DisplayName("Should reject registration with duplicate email")
    void shouldRejectDuplicateEmailRegistration() throws Exception {
        RegisterRequest request = new RegisterRequest(
                "student2@annauniv.edu",
                "Password123!",
                "Jane Doe",
                "Anna University",
                "MIT",
                "IT",
                "2021",
                2021,
                "111421104002"
        );

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated());

        // Duplicate attempt should return 409 Conflict
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Should log in registered student and issue valid JWT token")
    void shouldLoginStudentSuccessfully() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(
                "student3@annauniv.edu",
                "Password123!",
                "Alice Smith",
                "Anna University",
                "ACTech",
                "ECE",
                "2021",
                2021,
                "111421104003"
        );

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isCreated());

        LoginRequest loginRequest = new LoginRequest("student3@annauniv.edu", "Password123!");

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(loginRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.email").value("student3@annauniv.edu"));
    }

    @Test
    @DisplayName("Google Auth: Should authenticate Google ID token and return valid JWT")
    void shouldLoginWithGoogleSuccessfully() throws Exception {
        String idToken = "verified-google-id-token";
        GoogleUserClaims claims = new GoogleUserClaims(
                "google-sub-controller-test",
                "googlestudent@annauniv.edu",
                true,
                "Google Student",
                null
        );

        when(googleTokenVerifier.verify(idToken)).thenReturn(claims);

        GoogleAuthRequest request = new GoogleAuthRequest(idToken);

        mockMvc.perform(post("/api/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.email").value("googlestudent@annauniv.edu"))
                .andExpect(jsonPath("$.fullName").value("Google Student"));
    }

    @Test
    @DisplayName("Google Auth: Should reject invalid Google ID token with 401 Unauthorized")
    void shouldRejectInvalidGoogleToken() throws Exception {
        String badToken = "invalid-token";
        when(googleTokenVerifier.verify(badToken))
                .thenThrow(new InvalidGoogleTokenException("Cryptographic verification failed: invalid signature"));

        GoogleAuthRequest request = new GoogleAuthRequest(badToken);

        mockMvc.perform(post("/api/auth/google")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Forgot Password: Anti-enumeration generic 200 OK for both existing and non-existing email")
    void shouldReturnGeneric200ForForgotEmail() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(
                "exists@annauniv.edu", "Password123!", "Exists Student",
                "Anna University", "CEG", "CSE", "2021", 2021, "111421104005"
        );
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isCreated());

        // 1. Existing email
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("exists@annauniv.edu"))))
                .andExpect(status().isOk());

        // 2. Non-existing email must also return 200 OK (prevent enumeration)
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("unknown@annauniv.edu"))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Forgot Password: Fast resend returns 200 OK with silent suppression to prevent account enumeration")
    void shouldReturn200WithSilentSuppressionOnCooldown() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(
                "cooldown@annauniv.edu", "Password123!", "Cooldown Student",
                "Anna University", "CEG", "CSE", "2021", 2021, "111421104006"
        );
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isCreated());

        // First request OK
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("cooldown@annauniv.edu"))))
                .andExpect(status().isOk());

        // Immediate second request must return 200 OK (suppressed internally) so attacker cannot distinguish
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("cooldown@annauniv.edu"))))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Forgot Password: IP rate limiter enforces 429 Too Many Requests after 20 requests in a minute")
    void shouldReturn429WhenIpRateLimitExceeded() throws Exception {
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(post("/api/auth/forgot-password")
                            .contentType(MediaType.APPLICATION_JSON)
                            .with(request -> {
                                request.setRemoteAddr("10.0.0.1");
                                return request;
                            })
                            .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("probe" + i + "@annauniv.edu"))))
                    .andExpect(status().isOk());
        }

        // 21st request from same IP within the minute must be rejected
        // with 429 (interceptor burst cap; sustained cap is 30/10 min)
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .with(request -> {
                            request.setRemoteAddr("10.0.0.1");
                            return request;
                        })
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest("probe20@annauniv.edu"))))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("Email normalization: register stores lowercase, login is case-insensitive, duplicate case-variant rejected")
    void shouldNormalizeEmailOnRegisterAndLogin() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(
                "MixedCase@AnnaUniv.EDU", "Password123!", "Mixed Case",
                "Anna University", "CEG", "CSE", "2021", 2021, "111421104007"
        );
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("mixedcase@annauniv.edu"));

        // Login with a different case must find the same account.
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("MIXEDCASE@annauniv.edu", "Password123!"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("mixedcase@annauniv.edu"));

        // Registering a case-variant of the same address is a duplicate.
        RegisterRequest duplicate = new RegisterRequest(
                "mixedcase@ANNAUNIV.edu", "Password123!", "Mixed Case",
                "Anna University", "CEG", "CSE", "2021", 2021, "111421104008"
        );
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicate)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Legacy mixed-case stored email can still log in and blocks re-registration")
    void shouldLoginLegacyMixedCaseAccount() throws Exception {
        UserEntity legacy = new UserEntity();
        legacy.setEmail("Legacy@AnnaUniv.edu");
        legacy.setPasswordHash(passwordEncoder.encode("Password123!"));
        legacy.setFullName("Legacy Student");
        userRepository.save(legacy);

        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new LoginRequest("legacy@annauniv.edu", "Password123!"))))
                .andExpect(status().isOk());

        RegisterRequest duplicate = new RegisterRequest(
                "legacy@annauniv.edu", "Password123!", "Legacy Student",
                "Anna University", "CEG", "CSE", "2021", 2021, "111421104009"
        );
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(duplicate)))
                .andExpect(status().isConflict());
    }

    @Test
    @DisplayName("Forgot Password: OTP delivery failure still returns generic 200 (no 503 leak) and invalidates the OTP")
    void shouldReturnGeneric200WhenOtpDeliveryFails() throws Exception {
        RegisterRequest regRequest = new RegisterRequest(
                "deliveryfail@annauniv.edu", "Password123!", "Delivery Fail",
                "Anna University", "CEG", "CSE", "2021", 2021, "111421104010"
        );
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(regRequest)))
                .andExpect(status().isCreated());

        doThrow(new EmailDeliveryException("Failed to deliver password reset email."))
                .when(emailService).sendPasswordResetOtp(anyString(), anyString());

        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ForgotPasswordRequest("deliveryfail@annauniv.edu"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value(
                        "If that email address exists in our system, a password reset code has been dispatched."));

        assertTrue(tokenRepository.findAll().stream().allMatch(t -> t.isUsed()),
                "Undelivered OTP must be invalidated");
    }
}
