package com.smartcgpa.service;

import com.smartcgpa.dto.ForgotPasswordRequest;
import com.smartcgpa.dto.ResetPasswordRequest;
import com.smartcgpa.entity.UserEntity;
import com.smartcgpa.repository.PasswordResetTokenRepository;
import com.smartcgpa.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles("test")
class PasswordResetServiceTest {

    @Autowired
    private PasswordResetService passwordResetService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordResetTokenRepository tokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void setUp() {
        tokenRepository.deleteAll();
        userRepository.deleteAll();

        UserEntity user = new UserEntity();
        user.setEmail("reset@annauniv.edu");
        user.setPasswordHash(passwordEncoder.encode("OldPassword123!"));
        user.setFullName("Reset Student");
        userRepository.save(user);
    }

    @Test
    @DisplayName("Should generate reset token and update password on valid verification")
    void shouldCompletePasswordResetSuccessfully() {
        String token = passwordResetService.requestPasswordReset(new ForgotPasswordRequest("reset@annauniv.edu"));
        assertNotNull(token);

        passwordResetService.completePasswordReset(new ResetPasswordRequest(token, "NewPassword123!"));

        UserEntity updated = userRepository.findByEmail("reset@annauniv.edu").orElseThrow();
        assertTrue(passwordEncoder.matches("NewPassword123!", updated.getPasswordHash()));
        assertFalse(passwordEncoder.matches("OldPassword123!", updated.getPasswordHash()));

        // Second attempt with same token should fail
        assertThrows(IllegalArgumentException.class, () ->
                passwordResetService.completePasswordReset(new ResetPasswordRequest(token, "AnotherPassword!")));
    }
}

