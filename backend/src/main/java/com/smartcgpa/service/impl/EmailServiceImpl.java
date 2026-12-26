package com.smartcgpa.service.impl;

import com.smartcgpa.exception.EmailDeliveryException;
import com.smartcgpa.service.EmailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

@Service
public class EmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);

    private final JavaMailSender mailSender;
    private final Environment environment;

    @Value("${app.auth.password-reset.from-email:noreply@smartcgpa.edu}")
    private String fromEmail;

    @Value("${app.auth.password-reset.dev-mode:false}")
    private boolean devMode;

    @Value("${spring.mail.host:}")
    private String mailHost;

    // Brevo HTTPS API (port 443): Render free tier blocks outbound SMTP,
    // so OTP delivery in production goes through Brevo when configured.
    @Value("${BREVO_API_KEY:}")
    private String brevoApiKey;

    @Value("${BREVO_SENDER_EMAIL:}")
    private String brevoSenderEmail;

    @Value("${BREVO_SENDER_NAME:Smart CGPA}")
    private String brevoSenderName;

    public EmailServiceImpl(@Autowired(required = false) JavaMailSender mailSender,
                            Environment environment) {
        this.mailSender = mailSender;
        this.environment = environment;
    }

    @PostConstruct
    void warnIfMailUnconfigured() {
        // Mail is optional for startup: the app must boot (and serve extraction)
        // even without SMTP. Only password-reset delivery degrades.
        boolean brevoConfigured = brevoApiKey != null && !brevoApiKey.isBlank()
                && brevoSenderEmail != null && !brevoSenderEmail.isBlank();
        if (!brevoConfigured && (mailSender == null || mailHost == null || mailHost.isBlank())) {
            log.warn("No email transport configured (set BREVO_API_KEY + BREVO_SENDER_EMAIL, "
                    + "or SPRING_MAIL_HOST/USERNAME/PASSWORD); password-reset emails cannot be delivered. "
                    + "The rest of the application is unaffected.");
        }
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
            log.info("[LOCAL DEV ONLY] Password reset OTP for {} is: {} (Expires in 10 minutes)", toEmail, otp);
        }

        // Preferred transport: Brevo HTTPS API (works where SMTP ports are blocked).
        if (brevoApiKey != null && !brevoApiKey.isBlank()
                && brevoSenderEmail != null && !brevoSenderEmail.isBlank()) {
            sendViaBrevo(toEmail, otp, devProfile, devMode);
            return;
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
                    + "This code is valid for exactly 10 minutes and can only be used once.\n\n"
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

    private void sendViaBrevo(String toEmail, String otp, boolean devProfile, boolean devMode) {
        String subject = "Your Smart CGPA Password Reset Verification Code";
        String text = "Hello,\n\n"
                + "Your password reset verification code is: " + otp + "\n\n"
                + "This code is valid for exactly 10 minutes and can only be used once.\n\n"
                + "If you did not initiate this request, you can safely ignore this email.\n\n"
                + "Smart CGPA Academic Platform";
        String json = "{\"sender\":{\"name\":\"" + jsonEscape(brevoSenderName)
                + "\",\"email\":\"" + jsonEscape(brevoSenderEmail)
                + "\"},\"to\":[{\"email\":\"" + jsonEscape(toEmail)
                + "\"}],\"subject\":\"" + jsonEscape(subject)
                + "\",\"textContent\":\"" + jsonEscape(text) + "\"}";
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.brevo.com/v3/smtp/email"))
                    .timeout(Duration.ofSeconds(15))
                    .header("api-key", brevoApiKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> response = HttpClient.newHttpClient()
                    .send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                log.info("Password reset OTP email dispatched via Brevo to {}", toEmail);
                return;
            }
            log.error("Brevo rejected OTP email to {}: HTTP {}", toEmail, response.statusCode());
            if (devProfile && devMode) return;
            throw new EmailDeliveryException("Failed to deliver password reset email.");
        } catch (EmailDeliveryException e) {
            throw e;
        } catch (Exception e) {
            if (devProfile && devMode) {
                log.warn("Brevo dispatch failed in local dev mode: {}", e.getMessage());
                return;
            }
            log.error("Failed to deliver password reset email via Brevo to {}: {}", toEmail, e.getMessage());
            throw new EmailDeliveryException("Failed to deliver password reset email.", e);
        }
    }

    private static String jsonEscape(String value) {
        if (value == null) return "";
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }
}
