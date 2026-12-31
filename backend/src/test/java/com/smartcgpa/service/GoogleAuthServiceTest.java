package com.smartcgpa.service;

import com.smartcgpa.dto.AuthResponse;
import com.smartcgpa.dto.GoogleAuthRequest;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.exception.InvalidGoogleTokenException;
import com.smartcgpa.repository.UserRepository;
import com.smartcgpa.security.JwtUtils;
import com.smartcgpa.security.LoginAttemptLimiter;
import com.smartcgpa.security.google.GoogleTokenVerifier;
import com.smartcgpa.security.google.GoogleUserClaims;
import com.smartcgpa.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GoogleAuthServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private GoogleTokenVerifier googleTokenVerifier;

    private PasswordEncoder passwordEncoder;
    private JwtUtils jwtUtils;
    private AuthServiceImpl authService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        jwtUtils = new JwtUtils("404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970", 3600000);
        authService = new AuthServiceImpl(userRepository, passwordEncoder, jwtUtils, googleTokenVerifier, new LoginAttemptLimiter());
    }

    @Test
    @DisplayName("New Google user: Should safely create user account with verified email, name and googleSub")
    void shouldCreateNewAccountForNewGoogleUser() {
        String idToken = "valid-google-id-token";
        GoogleUserClaims claims = new GoogleUserClaims(
                "sub-google-1001",
                "newstudent@annauniv.edu",
                true,
                "New Student",
                null
        );

        when(googleTokenVerifier.verify(idToken)).thenReturn(claims);
        when(userRepository.findByGoogleSub("sub-google-1001")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("newstudent@annauniv.edu")).thenReturn(Optional.empty());

        UUID generatedId = UUID.randomUUID();
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> {
            UserEntity entity = invocation.getArgument(0);
            entity.setId(generatedId);
            return entity;
        });

        AuthResponse response = authService.authenticateGoogle(new GoogleAuthRequest(idToken));

        assertThat(response).isNotNull();
        assertThat(response.token()).isNotEmpty();
        assertThat(jwtUtils.validateToken(response.token())).isTrue();
        assertThat(jwtUtils.getUserIdFromToken(response.token())).isEqualTo(generatedId);
        assertThat(response.email()).isEqualTo("newstudent@annauniv.edu");
        assertThat(response.fullName()).isEqualTo("New Student");

        ArgumentCaptor<UserEntity> captor = ArgumentCaptor.forClass(UserEntity.class);
        verify(userRepository).save(captor.capture());
        UserEntity savedUser = captor.getValue();
        assertThat(savedUser.getGoogleSub()).isEqualTo("sub-google-1001");
        assertThat(savedUser.getEmail()).isEqualTo("newstudent@annauniv.edu");
        assertThat(savedUser.getPasswordHash()).isNull();
    }

    @Test
    @DisplayName("Existing Google user: Should authenticate existing user by sub without duplicate account creation")
    void shouldAuthenticateExistingGoogleUserBySub() {
        String idToken = "valid-google-id-token";
        GoogleUserClaims claims = new GoogleUserClaims(
                "sub-google-1002",
                "existing@annauniv.edu",
                true,
                "Existing Student",
                null
        );

        UserEntity existingUser = new UserEntity();
        UUID userId = UUID.randomUUID();
        existingUser.setId(userId);
        existingUser.setEmail("existing@annauniv.edu");
        existingUser.setFullName("Existing Student");
        existingUser.setGoogleSub("sub-google-1002");

        when(googleTokenVerifier.verify(idToken)).thenReturn(claims);
        when(userRepository.findByGoogleSub("sub-google-1002")).thenReturn(Optional.of(existingUser));
        when(userRepository.save(existingUser)).thenReturn(existingUser);

        AuthResponse response = authService.authenticateGoogle(new GoogleAuthRequest(idToken));

        assertThat(response.token()).isNotEmpty();
        assertThat(jwtUtils.validateToken(response.token())).isTrue();
        assertThat(response.userId()).isEqualTo(userId);
        verify(userRepository, never()).findByEmail(any());
    }

    @Test
    @DisplayName("Account linking: Should safely link Google sub to existing email/password account if sub was unlinked")
    void shouldSafelyLinkExistingEmailUserWhenGoogleEmailMatchesAndNoSubLinked() {
        String idToken = "valid-google-id-token";
        GoogleUserClaims claims = new GoogleUserClaims(
                "sub-google-1003",
                "registered@annauniv.edu",
                true,
                "Registered User",
                null
        );

        UserEntity existingPasswordUser = new UserEntity();
        UUID userId = UUID.randomUUID();
        existingPasswordUser.setId(userId);
        existingPasswordUser.setEmail("registered@annauniv.edu");
        existingPasswordUser.setFullName("Registered User");
        existingPasswordUser.setGoogleSub(null); // Unlinked originally
        existingPasswordUser.setPasswordHash("bcrypt-hash");

        when(googleTokenVerifier.verify(idToken)).thenReturn(claims);
        when(userRepository.findByGoogleSub("sub-google-1003")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("registered@annauniv.edu")).thenReturn(Optional.of(existingPasswordUser));
        when(userRepository.save(existingPasswordUser)).thenReturn(existingPasswordUser);

        AuthResponse response = authService.authenticateGoogle(new GoogleAuthRequest(idToken));

        assertThat(response.token()).isNotEmpty();
        assertThat(jwtUtils.validateToken(response.token())).isTrue();
        assertThat(existingPasswordUser.getGoogleSub()).isEqualTo("sub-google-1003");
    }

    @Test
    @DisplayName("Prevent unsafe account linking: Should reject when email is already bound to a DIFFERENT Google sub")
    void shouldRejectGoogleLoginWhenEmailIsLinkedToDifferentGoogleSub() {
        String idToken = "valid-google-id-token";
        GoogleUserClaims claims = new GoogleUserClaims(
                "sub-google-ATTACKER",
                "victim@annauniv.edu",
                true,
                "Attacker",
                null
        );

        UserEntity existingUser = new UserEntity();
        existingUser.setId(UUID.randomUUID());
        existingUser.setEmail("victim@annauniv.edu");
        existingUser.setGoogleSub("sub-google-LEGITIMATE-OWNER");

        when(googleTokenVerifier.verify(idToken)).thenReturn(claims);
        when(userRepository.findByGoogleSub("sub-google-ATTACKER")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("victim@annauniv.edu")).thenReturn(Optional.of(existingUser));

        assertThatThrownBy(() -> authService.authenticateGoogle(new GoogleAuthRequest(idToken)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already linked to another Google account");

        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("Token verification rejection: Should propagate InvalidGoogleTokenException when verifier rejects token")
    void shouldRejectWhenTokenVerificationFails() {
        String idToken = "invalid-token";
        when(googleTokenVerifier.verify(idToken))
                .thenThrow(new InvalidGoogleTokenException("Google ID token signature check failed"));

        assertThatThrownBy(() -> authService.authenticateGoogle(new GoogleAuthRequest(idToken)))
                .isInstanceOf(InvalidGoogleTokenException.class)
                .hasMessageContaining("signature check failed");

        verifyNoInteractions(userRepository);
    }

    @Test
    @DisplayName("Email normalization: mixed-case Google email is stored/looked up lowercase")
    void shouldNormalizeGoogleEmailForNewUser() {
        String idToken = "valid-google-id-token";
        GoogleUserClaims claims = new GoogleUserClaims(
                "sub-google-1004",
                "  NewStudent@AnnaUniv.EDU  ",
                true,
                "New Student",
                null
        );

        when(googleTokenVerifier.verify(idToken)).thenReturn(claims);
        when(userRepository.findByGoogleSub("sub-google-1004")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("newstudent@annauniv.edu")).thenReturn(Optional.empty());
        when(userRepository.save(any(UserEntity.class))).thenAnswer(invocation -> {
            UserEntity entity = invocation.getArgument(0);
            entity.setId(UUID.randomUUID());
            return entity;
        });

        AuthResponse response = authService.authenticateGoogle(new GoogleAuthRequest(idToken));

        assertThat(response.email()).isEqualTo("newstudent@annauniv.edu");
    }

    @Test
    @DisplayName("Legacy mixed-case account: Google login links via ignore-case fallback and normalizes email")
    void shouldLinkLegacyMixedCaseAccountViaIgnoreCaseFallback() {
        String idToken = "valid-google-id-token";
        GoogleUserClaims claims = new GoogleUserClaims(
                "sub-google-1005",
                "legacy@annauniv.edu",
                true,
                "Legacy User",
                null
        );

        UserEntity legacyUser = new UserEntity();
        legacyUser.setId(UUID.randomUUID());
        legacyUser.setEmail("Legacy@AnnaUniv.edu");
        legacyUser.setFullName("Legacy User");
        legacyUser.setGoogleSub(null);
        legacyUser.setPasswordHash("bcrypt-hash");

        when(googleTokenVerifier.verify(idToken)).thenReturn(claims);
        when(userRepository.findByGoogleSub("sub-google-1005")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("legacy@annauniv.edu")).thenReturn(Optional.empty());
        when(userRepository.findByEmailIgnoreCase("legacy@annauniv.edu")).thenReturn(Optional.of(legacyUser));
        when(userRepository.save(legacyUser)).thenReturn(legacyUser);

        AuthResponse response = authService.authenticateGoogle(new GoogleAuthRequest(idToken));

        assertThat(legacyUser.getGoogleSub()).isEqualTo("sub-google-1005");
        assertThat(legacyUser.getEmail()).isEqualTo("legacy@annauniv.edu");
        assertThat(response.email()).isEqualTo("legacy@annauniv.edu");
    }
}
