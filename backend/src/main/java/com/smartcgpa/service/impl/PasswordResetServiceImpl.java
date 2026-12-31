package com.smartcgpa.service.impl;

import com.smartcgpa.dto.ForgotPasswordRequest;
import com.smartcgpa.dto.ResetPasswordRequest;
import com.smartcgpa.entity.PasswordResetTokenEntity;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.exception.EmailDeliveryException;
import com.smartcgpa.repository.PasswordResetTokenRepository;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.service.EmailService;
import com.smartcgpa.service.PasswordResetService;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

@Service
public class PasswordResetServiceImpl implements PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetServiceImpl.class);

    private static final int OTP_EXPIRY_MINUTES = 10;
    private static final int COOLDOWN_SECONDS = 30;
    private static final int MAX_REQUESTS_IN_WINDOW = 3;
    private static final int RATE_WINDOW_MINUTES = 10;
    private static final int MAX_VERIFICATION_ATTEMPTS = 5;

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final Environment environment;
    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${app.auth.password-reset.hmac-secret:}")
    private String hmacSecret;

    public PasswordResetServiceImpl(UserRepository userRepository,
                                    PasswordResetTokenRepository tokenRepository,
                                    PasswordEncoder passwordEncoder,
                                    EmailService emailService,
                                    Environment environment) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailService = emailService;
        this.environment = environment;
    }

    @PostConstruct
    void init() {
        boolean isDevEnvironment = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> p.equalsIgnoreCase("dev") || p.equalsIgnoreCase("local") || p.equalsIgnoreCase("test"));

        if (hmacSecret == null || hmacSecret.trim().length() < 32) {
            if (!isDevEnvironment) {
                throw new IllegalStateException("Production deployment requires APP_AUTH_PASSWORD_RESET_HMAC_SECRET with at least 32 characters.");
            }
            // Safe fallback exclusively for development / testing profiles
            this.hmacSecret = "dev-insecure-hmac-secret-min-32-chars-long-test";
            log.warn("[SECURITY WARN] Using default development HMAC secret. Do not deploy to production!");
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void requestPasswordReset(ForgotPasswordRequest request) {
        if (request == null || request.email() == null || request.email().isBlank()) {
            return;
        }

        Optional<UserEntity> userOpt = findByNormalizedEmail(normalizeEmail(request.email()));
        if (userOpt.isEmpty()) {
            // Anti-enumeration: silently return so response behavior is identical to registered emails
            return;
        }

        UserEntity user = userOpt.get();
        OffsetDateTime now = OffsetDateTime.now();

        // 1. Cooldown check: 30 seconds
        Optional<PasswordResetTokenEntity> latestToken = tokenRepository.findTopByUserOrderByCreatedAtDesc(user);
        if (latestToken.isPresent()) {
            OffsetDateTime cooldownThreshold = now.minusSeconds(COOLDOWN_SECONDS);
            if (latestToken.get().getCreatedAt() != null && latestToken.get().getCreatedAt().isAfter(cooldownThreshold)) {
                log.warn("Password reset cooldown active for user {}", user.getEmail());
                return; // Silently return: do not generate OTP, do not send email, preserve anti-enumeration
            }
        }

        // 2. Maximum requests check: 3 within 10 minutes
        OffsetDateTime windowStart = now.minusMinutes(RATE_WINDOW_MINUTES);
        long recentRequestCount = tokenRepository.countByUserAndCreatedAtAfter(user, windowStart);
        if (recentRequestCount >= MAX_REQUESTS_IN_WINDOW) {
            log.warn("Password reset request window limit reached for user {}", user.getEmail());
            return; // Silently return: do not generate OTP, do not send email, preserve anti-enumeration
        }

        // 3. Invalidate previous OTPs for this user
        List<PasswordResetTokenEntity> activeTokens = tokenRepository.findAllByUserAndUsedFalse(user);
        for (PasswordResetTokenEntity active : activeTokens) {
            active.setUsed(true);
            tokenRepository.save(active);
        }

        // 4. Generate cryptographically secure 6-digit numeric OTP and compute HMAC-SHA-256
        String rawOtp = String.format("%06d", secureRandom.nextInt(1_000_000));
        String hashedOtp = computeHmac(rawOtp);

        // 5. Persist token with exact 10 minutes expiry
        PasswordResetTokenEntity resetToken = new PasswordResetTokenEntity();
        resetToken.setUser(user);
        resetToken.setToken(hashedOtp);
        resetToken.setExpiresAt(now.plusMinutes(OTP_EXPIRY_MINUTES));
        resetToken.setUsed(false);
        resetToken.setAttemptCount(0);
        resetToken.setCreatedAt(now);

        tokenRepository.save(resetToken);

        // 6. Deliver OTP via email. A delivery failure must NOT propagate:
        // surfacing it (e.g. as a 503) only for registered emails would leak
        // account existence and break anti-enumeration. Log it, invalidate
        // the just-created token so no undelivered OTP stays usable, and
        // return normally so the caller answers with the generic response.
        // Catching here also keeps the transaction committable, so the
        // invalidation (and the earlier invalidation of previous OTPs)
        // actually persists instead of rolling back.
        try {
            emailService.sendPasswordResetOtp(user.getEmail(), rawOtp);
        } catch (EmailDeliveryException e) {
            log.error("Password reset OTP delivery failed for user {}: {}", user.getEmail(), e.getMessage());
            resetToken.setUsed(true);
            tokenRepository.save(resetToken);
        }
    }

    @Override
    @Transactional(noRollbackFor = IllegalArgumentException.class)
    public void completePasswordReset(ResetPasswordRequest request) {
        String rawToken = request.token() != null ? request.token().trim() : "";
        if (rawToken.isBlank()) {
            throw new IllegalArgumentException("Verification code cannot be blank");
        }

        PasswordResetTokenEntity resetToken;

        // Atomic row-level locking (PESSIMISTIC_WRITE) prevents concurrent consumption or race conditions
        if (request.email() != null && !request.email().isBlank()) {
            UserEntity user = findByNormalizedEmail(normalizeEmail(request.email()))
                    .orElseThrow(() -> new IllegalArgumentException("Invalid email or verification code"));

            List<PasswordResetTokenEntity> lockedTokens = tokenRepository.findLatestByUserForUpdate(user, PageRequest.of(0, 1));
            if (lockedTokens.isEmpty()) {
                throw new IllegalArgumentException("No verification code found for this user");
            }
            resetToken = lockedTokens.get(0);
        } else {
            String submittedHmac = computeHmac(rawToken);
            List<PasswordResetTokenEntity> lockedTokens = tokenRepository.findByTokenForUpdate(submittedHmac);
            if (lockedTokens.isEmpty()) {
                throw new IllegalArgumentException("Invalid verification code");
            }
            resetToken = lockedTokens.get(0);
        }

        // Verify single-use
        if (resetToken.isUsed()) {
            throw new IllegalArgumentException("Verification code has already been used");
        }

        // Verify expiry: reject when expiry timestamp is equal to or earlier than current time
        OffsetDateTime now = OffsetDateTime.now();
        if (!resetToken.getExpiresAt().isAfter(now)) {
            resetToken.setUsed(true);
            tokenRepository.save(resetToken);
            throw new IllegalArgumentException("Verification code has expired");
        }

        // Verify attempt threshold (max 5)
        if (resetToken.getAttemptCount() >= MAX_VERIFICATION_ATTEMPTS) {
            resetToken.setUsed(true);
            tokenRepository.save(resetToken);
            throw new IllegalArgumentException("Maximum verification attempts exceeded. Please request a new code.");
        }

        // Constant-time HMAC comparison
        String submittedHmac = computeHmac(rawToken);
        if (!constantTimeEquals(resetToken.getToken(), submittedHmac)) {
            resetToken.incrementAttemptCount();
            int remaining = MAX_VERIFICATION_ATTEMPTS - resetToken.getAttemptCount();
            if (resetToken.getAttemptCount() >= MAX_VERIFICATION_ATTEMPTS) {
                resetToken.setUsed(true);
                tokenRepository.save(resetToken);
                throw new IllegalArgumentException("Maximum verification attempts exceeded. Please request a new code.");
            }
            tokenRepository.save(resetToken);
            throw new IllegalArgumentException("Invalid verification code. " + remaining + " attempts remaining.");
        }

        // Update password with BCrypt in the same atomic transaction.
        // Bumping the token version invalidates every JWT issued before
        // this reset (JwtAuthFilter rejects a stale "tv" claim), so a
        // stolen/old session cannot survive a password change. Signing
        // in with the new password issues a token at the new version.
        UserEntity user = resetToken.getUser();
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.setTokenVersion(user.getTokenVersion() + 1);
        userRepository.save(user);

        // Mark OTP as consumed
        resetToken.setUsed(true);
        tokenRepository.save(resetToken);
    }

    private String computeHmac(String rawOtp) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKey = new SecretKeySpec(hmacSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKey);
            byte[] hmacBytes = mac.doFinal(rawOtp.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hmacBytes);
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("Failed to calculate HMAC-SHA-256", e);
        }
    }

    private boolean constantTimeEquals(String expectedHash, String actualHash) {
        if (expectedHash == null || actualHash == null) {
            return false;
        }
        return MessageDigest.isEqual(
                expectedHash.getBytes(StandardCharsets.UTF_8),
                actualHash.getBytes(StandardCharsets.UTF_8)
        );
    }

    /** Emails are stored and looked up lowercase+trimmed, everywhere. */
    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Exact lookup on the normalized address first; the ignore-case fallback
     * keeps legacy rows stored with mixed case (before normalization) able
     * to reset their password.
     */
    private Optional<UserEntity> findByNormalizedEmail(String normalizedEmail) {
        return userRepository.findByEmail(normalizedEmail)
                .or(() -> userRepository.findByEmailIgnoreCase(normalizedEmail));
    }
}
