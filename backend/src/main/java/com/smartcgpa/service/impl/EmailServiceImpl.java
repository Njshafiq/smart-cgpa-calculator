package com.smartcgpa.service.impl;

import com.smartcgpa.exception.EmailDeliveryException;
import com.smartcgpa.service.EmailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.util.Arrays;

@Service
public class EmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);

    private final JavaMailSender mailSender;
    private final Environment environment;

    @Value("${app.auth.password-reset.from-email:noreply@smartcgpa.edu}")
    private String fromEmail;

    @Value("${app.auth.password-reset.dev-mode:false}")
    private boolean devMode;

    public EmailServiceImpl(@Autowired(required = false) JavaMailSender mailSender,
                            Environment environment) {
        this.mailSender = mailSender;
        this.environment = environment;
    }

    private boolean isDevelopmentEnvironment() {
        String[] profiles = environment.getActiveProfiles();
        if (profiles == null || profiles.length == 0) {
            return false; // Safe default: treat unconfigured profile as production
        }
        return Arrays.stream(profiles)
                .anyMatch(p -> p.equalsIgnoreCase("dev") || p.equalsIgnoreCase("local") || p.equalsIgnoreCase("test"));
    }

    @Override
    public void sendPasswordResetOtp(String toEmail, String otp) {
        // Security rule: raw OTP logging is STRICTLY permitted only when the active profile
        // is explicitly dev/local/test AND devMode is enabled. Production NEVER logs raw OTPs.
        boolean devProfile = isDevelopmentEnvironment();
        if (devProfile && devMode) {
            log.info("[LOCAL DEV ONLY] Password reset OTP for {} is: {} (Expires in 2 minutes)", toEmail, otp);
        }

        // Production failure handling: do not silently ignore missing SMTP configuration
        if (mailSender == null) {
            if (!devProfile) {
                log.error("SMTP JavaMailSender is not configured in production. Password reset email cannot be delivered.");
                throw new EmailDeliveryException("Email service is unavailable.");
            }
            // In dev/test profile without live SMTP, allow mock dispatch without storing plaintext OTPs
            return;
        }

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(toEmail);
            message.setSubject("Your Smart CGPA Password Reset Verification Code");
            message.setText("Hello,\n\n"
                    + "Your password reset verification code is: " + otp + "\n\n"
                    + "This code is valid for exactly 2 minutes and can only be used once.\n\n"
                    + "If you did not initiate this request, you can safely ignore this email.\n\n"
                    + "Smart CGPA Academic Platform");

            mailSender.send(message);
            log.info("Password reset OTP email dispatched successfully to {}", toEmail);
        } catch (MailException e) {
            if (devProfile && devMode) {
                log.warn("SMTP mail dispatch failed in local development mode (credentials unconfigured or SMTP unreachable). Using logged OTP: {}", e.getMessage());
                return;
            }
            log.error("Failed to deliver password reset email to {}: {}", toEmail, e.getMessage());
            throw new EmailDeliveryException("Failed to deliver password reset email.", e);
        }
    }
}
