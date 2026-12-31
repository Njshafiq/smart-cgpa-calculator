package com.smartcgpa.service;

import com.smartcgpa.dto.AuthResponse;
import com.smartcgpa.dto.GoogleAuthRequest;
import com.smartcgpa.dto.LoginRequest;
import com.smartcgpa.dto.RegisterRequest;

public interface AuthService {
    AuthResponse register(RegisterRequest request);
    AuthResponse login(LoginRequest request);

    /**
     * Login with the caller's IP, so failed attempts can be throttled
     * per (account, IP) pair -- never per IP alone (college WiFi) and
     * never as a permanent account lockout.
     */
    AuthResponse login(LoginRequest request, String clientIp);
    AuthResponse authenticateGoogle(GoogleAuthRequest request);
}

