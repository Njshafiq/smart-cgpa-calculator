package com.smartcgpa.service;

import com.smartcgpa.dto.AuthResponse;
import com.smartcgpa.dto.GoogleAuthRequest;
import com.smartcgpa.dto.LoginRequest;
import com.smartcgpa.dto.RegisterRequest;

public interface AuthService {
    AuthResponse register(RegisterRequest request);
    AuthResponse login(LoginRequest request);
    AuthResponse authenticateGoogle(GoogleAuthRequest request);
}

