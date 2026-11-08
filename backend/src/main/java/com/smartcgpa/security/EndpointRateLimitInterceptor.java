package com.smartcgpa.security;

import com.smartcgpa.exception.RateLimitException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class EndpointRateLimitInterceptor implements HandlerInterceptor {

    private final ClientIpRateLimiter rateLimiter;
    private final ClientIpResolver ipResolver;

    public EndpointRateLimitInterceptor(ClientIpRateLimiter rateLimiter, ClientIpResolver ipResolver) {
        this.rateLimiter = rateLimiter;
        this.ipResolver = ipResolver;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String uri = request.getRequestURI();
        String clientIp = ipResolver.resolveClientIp(request);

        if (uri.endsWith("/api/auth/login")) {
            rateLimiter.checkRateLimit("login:" + clientIp, 10, 60, "Too many login attempts. Please try again later.");
        } else if (uri.endsWith("/api/auth/register")) {
            rateLimiter.checkRateLimit("register:" + clientIp, 5, 60, "Too many registration attempts. Please try again later.");
        } else if (uri.endsWith("/api/auth/google")) {
            rateLimiter.checkRateLimit("google_auth:" + clientIp, 10, 60, "Too many Google sign-in attempts. Please try again later.");
        } else if (uri.endsWith("/api/auth/reset-password")) {
            rateLimiter.checkRateLimit("reset_password:" + clientIp, 10, 60, "Too many password reset verification attempts. Please try again later.");
        } else if (uri.endsWith("/api/marksheet/upload")) {
            rateLimiter.checkRateLimit("upload:" + clientIp, 5, 60, "Too many marksheet upload attempts. Please try again later.");
        } else if (uri.endsWith("/api/marksheet/parse-guest")) {
            rateLimiter.checkRateLimit("parse_guest:" + clientIp, 5, 60, "Too many guest marksheet extraction attempts. Please try again later.");
        }

        return true;
    }
}

