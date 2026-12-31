package com.smartcgpa.service;

import com.smartcgpa.dto.ForgotPasswordRequest;
import com.smartcgpa.dto.ResetPasswordRequest;
import com.smartcgpa.entity.PasswordResetTokenEntity;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.exception.EmailDeliveryException;
import com.smartcgpa.exception.RateLimitException;
import com.smartcgpa.repository.PasswordResetTokenRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.security.ClientIpRateLimiter;
import com.smartcgpa.service.impl.EmailServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
@Import(PasswordResetServiceTest.TestEmailConfig.class)
class PasswordResetServiceTest {

    @TestConfiguration
    static class TestEmailConfig {
        @Bean
        @Primary
        public TestEmailService testEmailService() {
            return new TestEmailService();
        }
    }

    public static class TestEmailService implements EmailService {
        private final java.util.Map<String, String> latestDispatchedOtps = new ConcurrentHashMap<>();
        private volatile boolean simulateDeliveryFailure = false;

        @Override
        public void sendPasswordResetOtp(String toEmail, String otp) {
            if (simulateDeliveryFailure) {
                throw new EmailDeliveryException("Failed to deliver password reset email due to network error.");
            }
            latestDispatchedOtps.put(toEmail, otp);
        }

        public String getLatestDispatchedOtp(String toEmail) {
            return latestDispatchedOtps.get(toEmail);
        }

        public void setSimulateDeliveryFailure(boolean simulateDeliveryFailure) {
            this.simulateDeliveryFailure = simulateDeliveryFailure;
        }

        public void clear() {
            latestDispatchedOtps.clear();
            simulateDeliveryFailure = false;
        }
    }

    @Autowired
    private PasswordResetService passwordResetService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordResetTokenRepository tokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private TestEmailService emailService;

    @Autowired
    private ClientIpRateLimiter clientIpRateLimiter;

    @BeforeEach
    void setUp() {
        emailService.clear();
        tokenRepository.deleteAll();
        userRepository.deleteAll();
        clientIpRateLimiter.reset();

        UserEntity user = new UserEntity();
        user.setEmail("reset@annauniv.edu");
        user.setPasswordHash(passwordEncoder.encode("OldPassword123!"));
        user.setFullName("Reset Student");
        userRepository.save(user);
    }

    @Test
    @DisplayName("1. Valid OTP verification & password change")
    void shouldCompletePasswordResetSuccessfully() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));

        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");
        assertNotNull(otp);

        passwordResetService.completePasswordReset(new ResetPasswordRequest(otp, "NewPassword123!", "reset@annauniv.edu"));

        UserEntity updated = userRepository.findByEmail("reset@annauniv.edu").orElseThrow();
        assertTrue(passwordEncoder.matches("NewPassword123!", updated.getPasswordHash()));
        assertFalse(passwordEncoder.matches("OldPassword123!", updated.getPasswordHash()));

        PasswordResetTokenEntity tokenEntity = tokenRepository.findAll().get(0);
        assertTrue(tokenEntity.isUsed());
    }

    @Test
    @DisplayName("2. Invalid OTP rejection & attempt increment")
    void shouldRejectInvalidOtpAndCountAttempts() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                passwordResetService.completePasswordReset(new ResetPasswordRequest("000000", "NewPass123!", "reset@annauniv.edu")));
        assertTrue(ex.getMessage().contains("4 attempts remaining"));

        PasswordResetTokenEntity tokenEntity = tokenRepository.findAll().get(0);
        assertEquals(1, tokenEntity.getAttemptCount());
        assertFalse(tokenEntity.isUsed());
    }

    @Test
    @DisplayName("3. Expired OTP rejection (past the 10-minute expiry)")
    void shouldRejectExpiredOtp() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");

        PasswordResetTokenEntity tokenEntity = tokenRepository.findAll().get(0);
        tokenEntity.setExpiresAt(OffsetDateTime.now().minusSeconds(10));
        tokenRepository.save(tokenEntity);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                passwordResetService.completePasswordReset(new ResetPasswordRequest(otp, "NewPass123!", "reset@annauniv.edu")));
        assertTrue(ex.getMessage().contains("expired"));
    }

    @Test
    @DisplayName("4. OTP exactly at expiry boundary rejected")
    void shouldRejectOtpAtExpiryBoundary() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");

        PasswordResetTokenEntity tokenEntity = tokenRepository.findAll().get(0);
        // Set expiry to now (so !isAfter(now) holds)
        tokenEntity.setExpiresAt(OffsetDateTime.now());
        tokenRepository.save(tokenEntity);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                passwordResetService.completePasswordReset(new ResetPasswordRequest(otp, "NewPass123!", "reset@annauniv.edu")));
        assertTrue(ex.getMessage().contains("expired"));
    }

    @Test
    @DisplayName("5. Reused OTP rejection (single-use constraint)")
    void shouldRejectReusedOtp() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");

        passwordResetService.completePasswordReset(new ResetPasswordRequest(otp, "NewPass123!", "reset@annauniv.edu"));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                passwordResetService.completePasswordReset(new ResetPasswordRequest(otp, "AnotherPass!", "reset@annauniv.edu")));
        assertTrue(ex.getMessage().contains("already been used") || ex.getMessage().contains("expired"));
    }

    @Test
    @DisplayName("6. Cryptographically secure 6-digit numeric OTP generation format")
    void shouldGenerateSixDigitNumericOtp() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");

        assertNotNull(otp);
        assertEquals(6, otp.length());
        assertTrue(otp.matches("\\d{6}"), "OTP must be exactly 6 numeric digits");
    }

    @Test
    @DisplayName("7. HMAC-SHA-256 storage verification in DB (not plaintext, not unsalted SHA-256)")
    void shouldStoreHmacSha256InDatabase() throws Exception {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");

        PasswordResetTokenEntity tokenEntity = tokenRepository.findAll().get(0);
        String storedToken = tokenEntity.getToken();

        assertNotEquals(otp, storedToken, "Raw OTP must never be stored");
        assertEquals(64, storedToken.length(), "HMAC-SHA-256 hex string must be 64 characters");

        // Verify it is not a plain unsalted SHA-256 hash
        MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
        String plainSha256 = HexFormat.of().formatHex(sha256.digest(otp.getBytes(StandardCharsets.UTF_8)));
        assertNotEquals(plainSha256, storedToken, "Must use HMAC with secret, not unsalted SHA-256");
    }

    @Test
    @DisplayName("8. Lockout after 5 failed verification attempts")
    void shouldLockoutAfter5FailedAttempts() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");

        for (int i = 1; i <= 4; i++) {
            assertThrows(IllegalArgumentException.class, () ->
                    passwordResetService.completePasswordReset(new ResetPasswordRequest("999999", "NewPass123!", "reset@annauniv.edu")));
        }

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                passwordResetService.completePasswordReset(new ResetPasswordRequest("999999", "NewPass123!", "reset@annauniv.edu")));
        assertTrue(ex.getMessage().contains("Maximum verification attempts exceeded"));

        // Subsequent attempt with correct OTP is rejected
        assertThrows(IllegalArgumentException.class, () ->
                passwordResetService.completePasswordReset(new ResetPasswordRequest(otp, "NewPass123!", "reset@annauniv.edu")));
    }

    @Test
    @DisplayName("9. Invalidate previous OTPs when a new OTP is generated")
    void shouldInvalidatePreviousOtpsOnNewGeneration() {
        UserEntity user = userRepository.findByEmail("reset@annauniv.edu").orElseThrow();

        // Create an existing active OTP from 35 seconds ago
        PasswordResetTokenEntity oldToken = new PasswordResetTokenEntity();
        oldToken.setUser(user);
        oldToken.setToken("oldhmachash000000000000000000000000000000000000000000000000000000");
        oldToken.setExpiresAt(OffsetDateTime.now().plusMinutes(2));
        oldToken.setUsed(false);
        oldToken.setCreatedAt(OffsetDateTime.now().minusSeconds(35));
        tokenRepository.save(oldToken);

        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));

        PasswordResetTokenEntity reloadedOld = tokenRepository.findById(oldToken.getId()).orElseThrow();
        assertTrue(reloadedOld.isUsed(), "Old active OTP must be invalidated when a new one is generated");
    }

    @Test
    @DisplayName("10. 30s cooldown silent suppression")
    void shouldSilentlySuppressOtpDuringCooldown() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        assertEquals(1, tokenRepository.count());

        // Immediate second request: silent suppression to mitigate account enumeration
        assertDoesNotThrow(() ->
                passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu")));

        // Token count remains 1 (no new OTP generated)
        assertEquals(1, tokenRepository.count());
    }

    @Test
    @DisplayName("11. 3-in-10m window silent suppression")
    void shouldSilentlySuppressOtpWhenWindowLimitExceeded() {
        UserEntity user = userRepository.findByEmail("reset@annauniv.edu").orElseThrow();

        // Simulate 3 tokens generated within the last 10 minutes (with >30s gaps)
        OffsetDateTime baseTime = OffsetDateTime.now().minusMinutes(5);
        for (int i = 0; i < 3; i++) {
            PasswordResetTokenEntity token = new PasswordResetTokenEntity();
            token.setUser(user);
            token.setToken("hash" + i + "000000000000000000000000000000000000000000000000000000000000");
            token.setExpiresAt(baseTime.plusMinutes(2));
            token.setUsed(true);
            token.setCreatedAt(baseTime.plusSeconds(i * 35));
            tokenRepository.save(token);
        }

        // 4th request should be silently suppressed
        assertDoesNotThrow(() ->
                passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu")));

        // Token count remains 3
        assertEquals(3, tokenRepository.count());
    }

    @Test
    @DisplayName("12. SMTP unavailable in prod throws EmailDeliveryException")
    void shouldThrowEmailDeliveryExceptionWhenSmtpUnavailableInProduction() {
        MockEnvironment prodEnv = new MockEnvironment();
        prodEnv.setActiveProfiles("prod");

        EmailServiceImpl prodEmailService = new EmailServiceImpl(null, prodEnv);

        assertThrows(EmailDeliveryException.class, () ->
                prodEmailService.sendPasswordResetOtp("student@annauniv.edu", "123456"));
    }

    @Test
    @DisplayName("13. SMTP delivery failure is swallowed (generic response) and the OTP is invalidated")
    void shouldSwallowDeliveryFailureAndInvalidateOtp() {
        emailService.setSimulateDeliveryFailure(true);

        // Must not propagate: a distinct failure for registered emails would
        // leak account existence (anti-enumeration).
        assertDoesNotThrow(() ->
                passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu")));

        // The undelivered OTP must not stay usable.
        List<PasswordResetTokenEntity> tokens = tokenRepository.findAll();
        assertEquals(1, tokens.size());
        assertTrue(tokens.get(0).isUsed(), "OTP must be invalidated when delivery fails");
        assertNull(emailService.getLatestDispatchedOtp("reset@annauniv.edu"));
    }

    @Test
    @DisplayName("19. OTP expiry is 10 minutes from creation")
    void shouldExpireOtpAfterTenMinutes() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));

        PasswordResetTokenEntity token = tokenRepository.findAll().get(0);
        assertFalse(token.getExpiresAt().isBefore(token.getCreatedAt().plusMinutes(10).minusSeconds(1)),
                "OTP must stay valid for (about) 10 minutes");
        assertFalse(token.getExpiresAt().isAfter(token.getCreatedAt().plusMinutes(10).plusSeconds(1)),
                "OTP must expire (about) 10 minutes after creation");
    }

    @Test
    @DisplayName("20. Email normalization: mixed-case/whitespace reset request and completion work")
    void shouldNormalizeEmailForResetRequestAndCompletion() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("  RESET@AnnaUniv.EDU  "));

        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");
        assertNotNull(otp, "OTP must be dispatched for a mixed-case reset request");

        assertDoesNotThrow(() -> passwordResetService.completePasswordReset(
                new ResetPasswordRequest(otp, "NewPassword123!", " Reset@ANNAUNIV.edu ")));
    }

    @Test
    @DisplayName("21. Legacy mixed-case stored email can still request a reset (ignore-case fallback)")
    void shouldResetLegacyMixedCaseAccount() {
        UserEntity legacy = new UserEntity();
        legacy.setEmail("LegacyReset@AnnaUniv.edu");
        legacy.setPasswordHash(passwordEncoder.encode("OldPassword123!"));
        legacy.setFullName("Legacy Student");
        userRepository.save(legacy);

        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("legacyreset@annauniv.edu"));

        assertNotNull(emailService.getLatestDispatchedOtp("LegacyReset@AnnaUniv.edu"),
                "OTP must be dispatched to the legacy mixed-case account");
    }

    @Test
    @DisplayName("14. Unknown email returns silently without error or OTP")
    void shouldSilentlyHandleUnknownEmailWithoutErrorOrTokenCreation() {
        assertDoesNotThrow(() ->
                passwordResetService.requestPasswordReset(new ForgotPasswordRequest("unknown@annauniv.edu")));

        assertEquals(0, tokenRepository.count());
        assertNull(emailService.getLatestDispatchedOtp("unknown@annauniv.edu"));
    }

    @Test
    @DisplayName("15. IP rate limiter returns 429 without account enumeration")
    void shouldEnforceIpRateLimiting() {
        String testIp = "192.168.1.100";

        // 30 requests allowed per 10 minutes (generous for a shared
        // college-WiFi address; per-account limits protect each account)
        for (int i = 0; i < 30; i++) {
            assertDoesNotThrow(() -> clientIpRateLimiter.checkIpRateLimit(testIp));
        }

        // 31st request throws RateLimitException
        RateLimitException ex = assertThrows(RateLimitException.class, () ->
                clientIpRateLimiter.checkIpRateLimit(testIp));
        assertTrue(ex.getMessage().contains("Too many password reset requests from this connection"));
    }

    @Test
    @DisplayName("16. Concurrent verification of the same OTP (only 1 succeeds)")
    void shouldAllowOnlyOneSuccessfulVerificationConcurrently() throws Exception {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");

        int concurrency = 2;
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(concurrency);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);
        List<Throwable> exceptions = Collections.synchronizedList(new ArrayList<>());

        for (int i = 0; i < concurrency; i++) {
            final int index = i;
            executor.submit(() -> {
                try {
                    startLatch.await();
                    passwordResetService.completePasswordReset(
                            new ResetPasswordRequest(otp, "NewPassword" + index + "!", "reset@annauniv.edu")
                    );
                    successCount.incrementAndGet();
                } catch (Exception e) {
                    failureCount.incrementAndGet();
                    exceptions.add(e);
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        boolean completed = doneLatch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertTrue(completed, "Concurrent verification tasks must complete within timeout");
        assertEquals(1, successCount.get(), "Exactly one concurrent verification must succeed");
        assertEquals(1, failureCount.get(), "Concurrent second verification must fail");

        PasswordResetTokenEntity tokenEntity = tokenRepository.findAll().get(0);
        assertTrue(tokenEntity.isUsed(), "OTP must be marked as used");
    }

    @Test
    @DisplayName("17. Concurrent failed-attempt increments (serialized via row lock, no lost updates)")
    void shouldAccuratelyIncrementFailedAttemptsConcurrently() throws Exception {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));

        int concurrency = 3;
        ExecutorService executor = Executors.newFixedThreadPool(concurrency);
        CountDownLatch startLatch = new CountDownLatch(1);
        CountDownLatch doneLatch = new CountDownLatch(concurrency);

        for (int i = 0; i < concurrency; i++) {
            executor.submit(() -> {
                try {
                    startLatch.await();
                    passwordResetService.completePasswordReset(
                            new ResetPasswordRequest("000000", "NewPassword!", "reset@annauniv.edu")
                    );
                } catch (Exception ignored) {
                } finally {
                    doneLatch.countDown();
                }
            });
        }

        startLatch.countDown();
        boolean completed = doneLatch.await(10, TimeUnit.SECONDS);
        executor.shutdown();

        assertTrue(completed, "Concurrent attempt tasks must complete within timeout");

        PasswordResetTokenEntity tokenEntity = tokenRepository.findAll().get(0);
        assertEquals(3, tokenEntity.getAttemptCount(), "Pessimistic locking must prevent lost updates on attempt count");
    }

    @Test
    @DisplayName("18. Atomic transaction consistency: password update + OTP consumption in one atomic transaction")
    void shouldEnsureAtomicTransactionForPasswordUpdateAndOtpConsumption() {
        passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        String otp = emailService.getLatestDispatchedOtp("reset@annauniv.edu");

        passwordResetService.completePasswordReset(new ResetPasswordRequest(otp, "AtomicNewPass123!", "reset@annauniv.edu"));

        UserEntity user = userRepository.findByEmail("reset@annauniv.edu").orElseThrow();
        assertTrue(passwordEncoder.matches("AtomicNewPass123!", user.getPasswordHash()));

        PasswordResetTokenEntity token = tokenRepository.findAll().get(0);
        assertTrue(token.isUsed());
    }
}
