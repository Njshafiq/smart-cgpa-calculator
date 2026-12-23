package com.smartcgpa.service;

import com.smartcgpa.exception.EmailDeliveryException;
import com.smartcgpa.service.impl.EmailServiceImpl;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mock.env.MockEnvironment;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmailServiceSecurityTest {

    @Test
    @DisplayName("Unspecified profile defaults to production-safe: throws EmailDeliveryException when mailSender is null")
    void unspecifiedProfileDefaultsToProductionSafe() {
        MockEnvironment env = new MockEnvironment(); // No active profiles
        EmailServiceImpl emailService = new EmailServiceImpl(null, env);

        assertThrows(EmailDeliveryException.class, () ->
                emailService.sendPasswordResetOtp("student@example.edu", "123456")
        );
    }

    @Test
    @DisplayName("Explicit production profile throws EmailDeliveryException when mailSender is null")
    void productionProfileRejectsNullMailSender() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        EmailServiceImpl emailService = new EmailServiceImpl(null, env);

        assertThrows(EmailDeliveryException.class, () ->
                emailService.sendPasswordResetOtp("student@example.edu", "123456")
        );
    }

    @Test
    @DisplayName("Explicit development profile allows graceful local mock when mailSender is null")
    void devProfileAllowsMockDispatch() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("dev");
        EmailServiceImpl emailService = new EmailServiceImpl(null, env);

        // Does not throw in dev profile
        assertDoesNotThrow(() ->
                emailService.sendPasswordResetOtp("student@example.edu", "123456")
        );
    }

    @Test
    @DisplayName("Dispatches email via JavaMailSender when SMTP is properly configured")
    void dispatchesEmailWhenMailSenderConfigured() {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles("prod");
        JavaMailSender mockMailSender = Mockito.mock(JavaMailSender.class);
        EmailServiceImpl emailService = new EmailServiceImpl(mockMailSender, env);

        emailService.sendPasswordResetOtp("student@example.edu", "654321");

        org.mockito.ArgumentCaptor<SimpleMailMessage> captor =
                org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mockMailSender, times(1)).send(captor.capture());
        assertTrue(captor.getValue().getText().contains("valid for exactly 10 minutes"),
                "Email must state the 10-minute OTP validity");
        assertFalse(captor.getValue().getText().contains("2 minutes"));
    }
}
