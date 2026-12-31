package com.smartcgpa.service.impl;

import com.smartcgpa.dto.AuthResponse;
import com.smartcgpa.dto.GoogleAuthRequest;
import com.smartcgpa.dto.LoginRequest;
import com.smartcgpa.dto.RegisterRequest;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.security.JwtUtils;
import com.smartcgpa.security.LoginAttemptLimiter;
import com.smartcgpa.security.google.GoogleTokenVerifier;
import com.smartcgpa.security.google.GoogleUserClaims;
import com.smartcgpa.service.AuthService;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Optional;

@Service
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final GoogleTokenVerifier googleTokenVerifier;
    private final LoginAttemptLimiter loginAttemptLimiter;

    public AuthServiceImpl(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           JwtUtils jwtUtils,
                           GoogleTokenVerifier googleTokenVerifier,
                           LoginAttemptLimiter loginAttemptLimiter) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtils = jwtUtils;
        this.googleTokenVerifier = googleTokenVerifier;
        this.loginAttemptLimiter = loginAttemptLimiter;
    }

    @Override
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String email = normalizeEmail(request.email());
        // IgnoreCase so a legacy mixed-case row also blocks a duplicate:
        // 'Foo@x.edu' and 'foo@x.edu' must be one account, not two.
        if (userRepository.existsByEmailIgnoreCase(email)) {
            throw new IllegalArgumentException("An account with this email is already in use. "
                    + "Please sign in instead, or use \"Forgot password\" if you don't remember your password.");
        }

        UserEntity user = new UserEntity();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setFullName(request.fullName());
        user.setUniversityName(request.university());
        user.setCollegeName(request.college());
        user.setDepartmentName(request.department());
        user.setRegulationYear(request.regulation());
        user.setAdmissionYear(request.admissionYear());
        user.setRegisterNumber(request.registerNumber());

        UserEntity saved = userRepository.save(user);
        String token = jwtUtils.generateToken(saved.getId(), saved.getEmail(), saved.getTokenVersion());

        return new AuthResponse(token, saved.getId(), saved.getEmail(), saved.getFullName());
    }

    @Override
    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        return login(request, null);
    }

    @Override
    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request, String clientIp) {
        String email = normalizeEmail(request.email());
        // Progressive temporary cooldown per (account, IP) pair after
        // repeated failures; throws a friendly 429 with Retry-After.
        // The generic invalid-credentials message below is unchanged, and
        // failures count for unknown emails too, so nothing here reveals
        // whether the account exists.
        loginAttemptLimiter.checkNotInCooldown(email, clientIp);

        UserEntity user = findByNormalizedEmail(email).orElse(null);
        if (user == null || user.getPasswordHash() == null
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            loginAttemptLimiter.recordFailure(email, clientIp);
            throw new BadCredentialsException("Invalid email or password");
        }

        loginAttemptLimiter.recordSuccess(email, clientIp);
        String token = jwtUtils.generateToken(user.getId(), user.getEmail(), user.getTokenVersion());
        return new AuthResponse(token, user.getId(), user.getEmail(), user.getFullName());
    }

    @Override
    @Transactional
    public AuthResponse authenticateGoogle(GoogleAuthRequest request) {
        // Cryptographically verify Google ID Token signature, issuer, audience and expiration
        GoogleUserClaims claims = googleTokenVerifier.verify(request.idToken());
        String email = normalizeEmail(claims.email());

        // 1. Check if an account already exists with this verified Google 'sub'
        Optional<UserEntity> userBySub = userRepository.findByGoogleSub(claims.sub());
        if (userBySub.isPresent()) {
            UserEntity user = userBySub.get();
            // Sync email if primary Google email updated. Also normalizes a
            // legacy mixed-case stored email when it is the same address.
            if (!user.getEmail().equals(email)) {
                // Conflict check also covers normalizing a legacy mixed-case
                // row when another row already holds the normalized address.
                Optional<UserEntity> conflictingUser = findByNormalizedEmail(email);
                if (conflictingUser.isPresent() && !conflictingUser.get().getId().equals(user.getId())) {
                    throw new IllegalStateException("Email " + email + " is already in use by another account");
                }
                user.setEmail(email);
            }
            if (claims.name() != null && !claims.name().isBlank() && (user.getFullName() == null || user.getFullName().isBlank())) {
                user.setFullName(claims.name());
            }
            UserEntity saved = userRepository.save(user);
            String token = jwtUtils.generateToken(saved.getId(), saved.getEmail(), saved.getTokenVersion());
            return new AuthResponse(token, saved.getId(), saved.getEmail(), saved.getFullName());
        }

        // 2. Check if an account already exists with this verified email
        Optional<UserEntity> userByEmail = findByNormalizedEmail(email);
        if (userByEmail.isPresent()) {
            UserEntity existingUser = userByEmail.get();

            // Prevent unsafe account takeover/linking:
            // If the account is already bound to a different Google 'sub', reject immediately!
            if (existingUser.getGoogleSub() != null && !existingUser.getGoogleSub().equals(claims.sub())) {
                throw new IllegalStateException("An account with email " + email + " is already linked to another Google account");
            }

            // Safely link Google sub identity to existing email/password account.
            // Normalizing here is safe: the exact-match lookup above found no
            // other row already holding the normalized address.
            existingUser.setEmail(email);
            existingUser.setGoogleSub(claims.sub());
            if (claims.name() != null && !claims.name().isBlank() && (existingUser.getFullName() == null || existingUser.getFullName().isBlank())) {
                existingUser.setFullName(claims.name());
            }
            UserEntity saved = userRepository.save(existingUser);
            String token = jwtUtils.generateToken(saved.getId(), saved.getEmail(), saved.getTokenVersion());
            return new AuthResponse(token, saved.getId(), saved.getEmail(), saved.getFullName());
        }

        // 3. New Google user registration
        UserEntity newUser = new UserEntity();
        newUser.setEmail(email);
        newUser.setFullName(claims.name() != null && !claims.name().isBlank() ? claims.name() : email.split("@")[0]);
        newUser.setGoogleSub(claims.sub());
        newUser.setPasswordHash(null);

        UserEntity saved = userRepository.save(newUser);
        String token = jwtUtils.generateToken(saved.getId(), saved.getEmail(), saved.getTokenVersion());
        return new AuthResponse(token, saved.getId(), saved.getEmail(), saved.getFullName());
    }

    /** Emails are stored and looked up lowercase+trimmed, everywhere. */
    static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Exact lookup on the normalized address first; the ignore-case fallback
     * keeps legacy rows stored with mixed case (before normalization) able
     * to log in / link instead of looking like a brand-new account.
     */
    private Optional<UserEntity> findByNormalizedEmail(String normalizedEmail) {
        return userRepository.findByEmail(normalizedEmail)
                .or(() -> userRepository.findByEmailIgnoreCase(normalizedEmail));
    }
}
