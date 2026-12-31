package com.smartcgpa.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartcgpa.dto.ForgotPasswordRequest;
import com.smartcgpa.dto.LoginRequest;
import com.smartcgpa.dto.RegisterRequest;
import com.smartcgpa.dto.ResetPasswordRequest;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.EmailService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Friendly security hardening, end to end: password reset invalidates old
 * tokens (legacy tokens survive the upgrade itself), min-8 passwords only
 * on register/reset, pair-scoped login cooldown, generous guest/forgot
 * limits, helpful duplicate-email message, team-pinned CORS previews.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SecurityHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private com.smartcgpa.repository.PasswordResetTokenRepository tokenRepository;

    @Autowired
    private ClientIpRateLimiter clientIpRateLimiter;

    @Autowired
    private LoginAttemptLimiter loginAttemptLimiter;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockBean
    private EmailService emailService;

    @BeforeEach
    void setUp() {
        tokenRepository.deleteAll();
        userRepository.deleteAll();
        clientIpRateLimiter.reset();
        loginAttemptLimiter.reset();
    }

    private String registerAndGetToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(
                                email, password, "Test Student", "Anna University", "CEG",
                                "CSE", "2021", 2021, "111421104001"))))
                .andExpect(status().isCreated())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    private String loginAndGetToken(String email, String password, String ip) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr(ip); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, password))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    @DisplayName("Password reset invalidates the old token; new login token works")
    void passwordResetInvalidatesOldToken() throws Exception {
        String email = "resetinvalidate@annauniv.edu";
        String oldToken = registerAndGetToken(email, "Password123!");

        // Old token works before the reset.
        mockMvc.perform(get("/api/records/semesters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldToken))
                .andExpect(status().isOk());

        // Forgot + reset with the OTP captured from the (mocked) email.
        mockMvc.perform(post("/api/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(email))))
                .andExpect(status().isOk());
        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService, atLeastOnce()).sendPasswordResetOtp(anyString(), otpCaptor.capture());

        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest(otpCaptor.getValue(), "NewPassword456!", email))))
                .andExpect(status().isOk());

        // The pre-reset token is now rejected...
        mockMvc.perform(get("/api/records/semesters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldToken))
                .andExpect(status().isUnauthorized());

        // ...the old password no longer logs in...
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, "Password123!"))))
                .andExpect(status().isUnauthorized());

        // ...and a fresh login with the new password issues a working token.
        String newToken = loginAndGetToken(email, "NewPassword456!", "198.51.100.30");
        mockMvc.perform(get("/api/records/semesters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + newToken))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Legacy token without a tv claim still works for a version-0 user (no forced re-login)")
    void legacyTokenWithoutVersionClaimStillWorks() throws Exception {
        UserEntity user = new UserEntity();
        user.setEmail("legacy@annauniv.edu");
        user.setPasswordHash(passwordEncoder.encode("Password123!"));
        user.setFullName("Legacy Student");
        user = userRepository.save(user);
        assertEquals(0, user.getTokenVersion());

        // Craft a pre-upgrade token: same signing secret as application-test.yml,
        // no "tv" claim.
        String secret = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970";
        Date now = new Date();
        String legacyToken = Jwts.builder()
                .subject(user.getId().toString())
                .claim("email", user.getEmail())
                .issuedAt(now)
                .expiration(new Date(now.getTime() + 3600_000))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();

        mockMvc.perform(get("/api/records/semesters")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyToken))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("Register requires 8+ characters; exactly 8 is fine")
    void registerPasswordMinimumEight() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(
                                "shortpw@annauniv.edu", "1234567", "Short Pw", "Anna University",
                                "CEG", "CSE", "2021", 2021, "111421104002"))))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("at least 8 characters")));

        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(
                                "shortpw@annauniv.edu", "12345678", "Short Pw", "Anna University",
                                "CEG", "CSE", "2021", 2021, "111421104002"))))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("Reset requires 8+ characters (validation), login rule is unchanged for existing short passwords")
    void resetPasswordMinimumEightLoginUnchanged() throws Exception {
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest("123456", "1234567"))))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(containsString("at least 8 characters")));

        // 8 characters passes validation (fails later on the bogus code,
        // with a different message) -- the length rule is the only gate.
        mockMvc.perform(post("/api/auth/reset-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ResetPasswordRequest("123456", "12345678"))))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString("at least 8 characters"))));

        // An existing account whose password predates the rule (6 chars)
        // can still sign in: login has no length rule.
        UserEntity user = new UserEntity();
        user.setEmail("oldshort@annauniv.edu");
        user.setPasswordHash(passwordEncoder.encode("abc123"));
        user.setFullName("Old Short");
        userRepository.save(user);
        loginAndGetToken("oldshort@annauniv.edu", "abc123", "198.51.100.31");
    }

    @Test
    @DisplayName("Duplicate email suggests signing in instead")
    void duplicateEmailSuggestsSignIn() throws Exception {
        registerAndGetToken("dupe@annauniv.edu", "Password123!");
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RegisterRequest(
                                "dupe@annauniv.edu", "Password123!", "Dupe", "Anna University",
                                "CEG", "CSE", "2021", 2021, "111421104003"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("sign in instead")));
    }

    @Test
    @DisplayName("Login cooldown: 5 wrong passwords, then friendly 429 for that account+IP only")
    void loginCooldownIsPairScoped() throws Exception {
        String email = "cooldown@annauniv.edu";
        registerAndGetToken(email, "Password123!");
        String ip = "198.51.100.40";

        for (int i = 0; i < 5; i++) {
            mockMvc.perform(post("/api/auth/login")
                            .with(req -> { req.setRemoteAddr(ip); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new LoginRequest(email, "WrongPass" + i))))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Invalid email or password"));
        }

        // Even the correct password waits briefly from this address...
        mockMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRemoteAddr(ip); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest(email, "Password123!"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.detail").value(containsString("wait about")));

        // ...but the same student from another connection signs in fine:
        // no permanent lockout, no college-WiFi-wide block.
        loginAndGetToken(email, "Password123!", "198.51.100.41");
    }

    @Test
    @DisplayName("Guest extraction: normal single parse allowed, abusive burst blocked with friendly 429")
    void guestExtractionNormalAllowedBurstBlocked() throws Exception {
        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        String ip = "198.51.100.50";

        // One normal guest parse passes the limiter (whatever the parser
        // makes of the dummy file, it is not a 429).
        mockMvc.perform(multipart("/api/marksheet/parse-guest")
                        .file(new MockMultipartFile("file", "marksheet.png", "image/png", png))
                        .header("X-Client-Id", "guest-normal-0001")
                        .with(req -> { req.setRemoteAddr(ip); return req; }))
                .andExpect(status().is(not(429)));

        // A burst from one client hits the per-client minute cap.
        for (int i = 0; i < 10; i++) {
            mockMvc.perform(multipart("/api/marksheet/parse-guest")
                            .file(new MockMultipartFile("file", "marksheet.png", "image/png", png))
                            .header("X-Client-Id", "guest-burst-0001")
                            .with(req -> { req.setRemoteAddr(ip); return req; }))
                    .andExpect(status().is(not(429)));
        }
        mockMvc.perform(multipart("/api/marksheet/parse-guest")
                        .file(new MockMultipartFile("file", "marksheet.png", "image/png", png))
                        .header("X-Client-Id", "guest-burst-0001")
                        .with(req -> { req.setRemoteAddr(ip); return req; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.detail").value(containsString("enter subjects manually")));
    }

    @Test
    @DisplayName("Guest hourly cap: combined IP+client bucket blocks a slow drip past 30/hour")
    void guestHourlyCombinedCapBlocks() throws Exception {
        String ip = "198.51.100.51";
        String clientId = "guest-hourly-0001";
        // Pre-fill the combined IP+client hour bucket to its cap, as 30
        // earlier parses this hour would have.
        for (int i = 0; i < EndpointRateLimitInterceptor.GUEST_EXTRACTION_PER_IP_AND_CLIENT_PER_HOUR; i++) {
            clientIpRateLimiter.checkRateLimit(
                    "parse_guest:ip-client-hour:" + ip + ":" + clientId, 30, 3600, "prefill");
        }

        byte[] png = new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
        mockMvc.perform(multipart("/api/marksheet/parse-guest")
                        .file(new MockMultipartFile("file", "marksheet.png", "image/png", png))
                        .header("X-Client-Id", clientId)
                        .with(req -> { req.setRemoteAddr(ip); return req; }))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));

        // A different guest on the same college-WiFi IP is unaffected.
        mockMvc.perform(multipart("/api/marksheet/parse-guest")
                        .file(new MockMultipartFile("file", "marksheet.png", "image/png", png))
                        .header("X-Client-Id", "guest-hourly-0002")
                        .with(req -> { req.setRemoteAddr(ip); return req; }))
                .andExpect(status().is(not(429)));
    }

    @Test
    @DisplayName("Forgot-password: generous per-IP limit, anti-enumeration response unchanged below it")
    void forgotPasswordIpLimitAndAntiEnumeration() throws Exception {
        String ip = "198.51.100.60";
        // Existing and non-existing emails get the identical generic 200.
        registerAndGetToken("forgotexists@annauniv.edu", "Password123!");
        for (String email : new String[]{"forgotexists@annauniv.edu", "forgotunknown@annauniv.edu"}) {
            mockMvc.perform(post("/api/auth/forgot-password")
                            .with(req -> { req.setRemoteAddr(ip); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new ForgotPasswordRequest(email))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.message").value(
                            "If that email address exists in our system, a password reset code has been dispatched."));
        }
        // Up to 20/minute from one (shared) IP is fine...
        for (int i = 0; i < 18; i++) {
            mockMvc.perform(post("/api/auth/forgot-password")
                            .with(req -> { req.setRemoteAddr(ip); return req; })
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(
                                    new ForgotPasswordRequest("probe" + i + "@annauniv.edu"))))
                    .andExpect(status().isOk());
        }
        // ...the 21st in the minute is a friendly 429 with Retry-After.
        mockMvc.perform(post("/api/auth/forgot-password")
                        .with(req -> { req.setRemoteAddr(ip); return req; })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ForgotPasswordRequest("probe21@annauniv.edu"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER));
    }

    @Test
    @DisplayName("CORS: only this team's Vercel previews are allowed, credentials off (Bearer auth)")
    void corsPreviewPinnedToTeam() throws Exception {
        String teamPreview = "https://smart-cgpa-calculator-frontend-abc123-team-nj3.vercel.app";
        mockMvc.perform(options("/api/auth/login")
                        .header(HttpHeaders.ORIGIN, teamPreview)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, teamPreview))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_CREDENTIALS));

        // Same project name under someone else's team must not match.
        String otherTeam = "https://smart-cgpa-calculator-frontend-abc123-someoneelse.vercel.app";
        mockMvc.perform(options("/api/auth/login")
                        .header(HttpHeaders.ORIGIN, otherTeam)
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
    }
}
