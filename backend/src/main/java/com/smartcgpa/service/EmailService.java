package com.smartcgpa.service;

public interface EmailService {
    void sendPasswordResetOtp(String toEmail, String otp);
}
