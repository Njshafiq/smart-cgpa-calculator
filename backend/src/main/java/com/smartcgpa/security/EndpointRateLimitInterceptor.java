package com.smartcgpa.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.UUID;
import java.util.regex.Pattern;

@Component
public class EndpointRateLimitInterceptor implements HandlerInterceptor {

    /**
     * Per-IP limits are deliberately generous: many real users share one
     * college-WiFi / NAT address, so a tight per-IP cap locks out a whole
     * campus. Abuse is bounded instead by the stricter per-user / per-client
     * buckets on the expensive extraction endpoints (and, for auth, by the
     * per-account cooldown/attempt limits in the services).
     */
    static final int LOGIN_PER_IP_PER_MINUTE = 30;
    static final int REGISTER_PER_IP_PER_MINUTE = 20;
    static final int GOOGLE_PER_IP_PER_MINUTE = 30;
    static final int RESET_PASSWORD_PER_IP_PER_MINUTE = 20;
    static final int EXTRACTION_PER_IP_PER_MINUTE = 30;
    static final int EXTRACTION_PER_USER_OR_CLIENT_PER_MINUTE = 10;

    private static final long WINDOW_SECONDS = 60;
    private static final String CLIENT_ID_HEADER = "X-Client-Id";
    // Only accept a client id that is safe to use verbatim as a bucket key:
    // no separators/whitespace that could collide with other bucket namespaces.
    private static final Pattern SAFE_CLIENT_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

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
            rateLimiter.checkRateLimit("login:" + clientIp, LOGIN_PER_IP_PER_MINUTE, WINDOW_SECONDS, "Too many login attempts. Please try again later.");
        } else if (uri.endsWith("/api/auth/register")) {
            rateLimiter.checkRateLimit("register:" + clientIp, REGISTER_PER_IP_PER_MINUTE, WINDOW_SECONDS, "Too many registration attempts. Please try again later.");
        } else if (uri.endsWith("/api/auth/google")) {
            rateLimiter.checkRateLimit("google_auth:" + clientIp, GOOGLE_PER_IP_PER_MINUTE, WINDOW_SECONDS, "Too many Google sign-in attempts. Please try again later.");
        } else if (uri.endsWith("/api/auth/reset-password")) {
            rateLimiter.checkRateLimit("reset_password:" + clientIp, RESET_PASSWORD_PER_IP_PER_MINUTE, WINDOW_SECONDS, "Too many password reset verification attempts. Please try again later.");
        } else if (uri.endsWith("/api/marksheet/upload")) {
            checkExtractionRateLimit(request, "upload", clientIp,
                    "Too many marksheet upload attempts. Please try again later.");
        } else if (uri.endsWith("/api/marksheet/parse-guest")) {
            checkExtractionRateLimit(request, "parse_guest", clientIp,
                    "Too many guest marksheet extraction attempts. Please try again later.");
        }

        return true;
    }

    /**
     * Extraction is the expensive path, so it gets two buckets: a strict
     * per-user (authenticated) or per-client (guest, via X-Client-Id) cap,
     * plus the generous shared per-IP cap.
     *
     * Order matters: checkRateLimit records a hit only on success and throws
     * before recording when the bucket is full. Checking the stricter
     * per-user/client bucket first means a request rejected there does not
     * consume the shared per-IP bucket (which would punish everyone else on
     * the same college WiFi). The converse leak — a request that passes the
     * strict bucket but is rejected by the IP bucket has consumed one strict
     * slot — is unavoidable without a two-phase limiter and only affects the
     * caller themselves.
     *
     * Guests that send no (or an unsafe) X-Client-Id are bounded by the
     * per-IP bucket alone.
     */
    private void checkExtractionRateLimit(HttpServletRequest request, String endpointKey,
                                          String clientIp, String errorMessage) {
        UUID userId = SecurityUtils.getCurrentUserId();
        if (userId != null) {
            rateLimiter.checkRateLimit(endpointKey + ":user:" + userId,
                    EXTRACTION_PER_USER_OR_CLIENT_PER_MINUTE, WINDOW_SECONDS, errorMessage);
        } else {
            String clientId = request.getHeader(CLIENT_ID_HEADER);
            if (clientId != null && SAFE_CLIENT_ID.matcher(clientId).matches()) {
                rateLimiter.checkRateLimit(endpointKey + ":client:" + clientId,
                        EXTRACTION_PER_USER_OR_CLIENT_PER_MINUTE, WINDOW_SECONDS, errorMessage);
            }
        }
        rateLimiter.checkRateLimit(endpointKey + ":" + clientIp,
                EXTRACTION_PER_IP_PER_MINUTE, WINDOW_SECONDS, errorMessage);
    }
}
