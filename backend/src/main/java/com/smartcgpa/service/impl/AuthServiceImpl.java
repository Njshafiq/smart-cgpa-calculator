package com.smartcgpa.service.impl;

import com.smartcgpa.dto.AuthResponse;
import com.smartcgpa.dto.GoogleAuthRequest;
import com.smartcgpa.dto.LoginRequest;
import com.smartcgpa.dto.RegisterRequest;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.security.JwtUtils;
import com.smartcgpa.security.google.GoogleTokenVerifier;
import com.smartcgpa.security.google.GoogleUserClaims;
import com.smartcgpa.service.AuthService;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final GoogleTokenVerifier googleTokenVerifier;

    public AuthServiceImpl(UserRepository userRepository,
                           PasswordEncoder passwordEncoder,
                           JwtUtils jwtUtils,
                           GoogleTokenVerifier googleTokenVerifier) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtils = jwtUtils;
        this.googleTokenVerifier = googleTokenVerifier;
    }

    @Override
    @Transactional
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.email())) {
            throw new IllegalArgumentException("Email already in use: " + request.email());
        }

        UserEntity user = new UserEntity();
        user.setEmail(request.email());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setFullName(request.fullName());
        user.setUniversityName(request.university());
        user.setCollegeName(request.college());
        user.setDepartmentName(request.department());
        user.setRegulationYear(request.regulation());
        user.setAdmissionYear(request.admissionYear());
        user.setRegisterNumber(request.registerNumber());

        UserEntity saved = userRepository.save(user);
        String token = jwtUtils.generateToken(saved.getId(), saved.getEmail());

        return new AuthResponse(token, saved.getId(), saved.getEmail(), saved.getFullName());
    }

    @Override
    @Transactional(readOnly = true)
    public AuthResponse login(LoginRequest request) {
        UserEntity user = userRepository.findByEmail(request.email())
                .orElseThrow(() -> new BadCredentialsException("Invalid email or password"));

        if (user.getPasswordHash() == null || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BadCredentialsException("Invalid email or password");
        }

        String token = jwtUtils.generateToken(user.getId(), user.getEmail());
        return new AuthResponse(token, user.getId(), user.getEmail(), user.getFullName());
    }

    @Override
    @Transactional
    public AuthResponse authenticateGoogle(GoogleAuthRequest request) {
        // Cryptographically verify Google ID Token signature, issuer, audience and expiration
        GoogleUserClaims claims = googleTokenVerifier.verify(request.idToken());

        // 1. Check if an account already exists with this verified Google 'sub'
        Optional<UserEntity> userBySub = userRepository.findByGoogleSub(claims.sub());
        if (userBySub.isPresent()) {
            UserEntity user = userBySub.get();
            // Sync email if primary Google email updated
            if (!user.getEmail().equalsIgnoreCase(claims.email())) {
                Optional<UserEntity> conflictingUser = userRepository.findByEmail(claims.email());
                if (conflictingUser.isPresent() && !conflictingUser.get().getId().equals(user.getId())) {
                    throw new IllegalStateException("Email " + claims.email() + " is already in use by another account");
                }
                user.setEmail(claims.email());
            }
            if (claims.name() != null && !claims.name().isBlank() && (user.getFullName() == null || user.getFullName().isBlank())) {
                user.setFullName(claims.name());
            }
            UserEntity saved = userRepository.save(user);
            String token = jwtUtils.generateToken(saved.getId(), saved.getEmail());
            return new AuthResponse(token, saved.getId(), saved.getEmail(), saved.getFullName());
        }

        // 2. Check if an account already exists with this verified email
        Optional<UserEntity> userByEmail = userRepository.findByEmail(claims.email());
        if (userByEmail.isPresent()) {
            UserEntity existingUser = userByEmail.get();

            // Prevent unsafe account takeover/linking:
            // If the account is already bound to a different Google 'sub', reject immediately!
            if (existingUser.getGoogleSub() != null && !existingUser.getGoogleSub().equals(claims.sub())) {
                throw new IllegalStateException("An account with email " + claims.email() + " is already linked to another Google account");
            }

            // Safely link Google sub identity to existing email/password account
            existingUser.setGoogleSub(claims.sub());
            if (claims.name() != null && !claims.name().isBlank() && (existingUser.getFullName() == null || existingUser.getFullName().isBlank())) {
                existingUser.setFullName(claims.name());
            }
            UserEntity saved = userRepository.save(existingUser);
            String token = jwtUtils.generateToken(saved.getId(), saved.getEmail());
            return new AuthResponse(token, saved.getId(), saved.getEmail(), saved.getFullName());
        }

        // 3. New Google user registration
        UserEntity newUser = new UserEntity();
        newUser.setEmail(claims.email());
        newUser.setFullName(claims.name() != null && !claims.name().isBlank() ? claims.name() : claims.email().split("@")[0]);
        newUser.setGoogleSub(claims.sub());
        newUser.setPasswordHash(null);

        UserEntity saved = userRepository.save(newUser);
        String token = jwtUtils.generateToken(saved.getId(), saved.getEmail());
        return new AuthResponse(token, saved.getId(), saved.getEmail(), saved.getFullName());
    }
}
