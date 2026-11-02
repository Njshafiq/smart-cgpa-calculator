package com.smartcgpa.service;

import com.smartcgpa.dto.ForgotPasswordRequest;
import com.smartcgpa.dto.ResetPasswordRequest;

public interface PasswordResetService {
    String requestPasswordReset(ForgotPasswordRequest request);
    void completePasswordReset(ResetPasswordRequest request);
}

