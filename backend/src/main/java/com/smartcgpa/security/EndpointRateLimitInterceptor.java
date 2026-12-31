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
    static final int FORGOT_PASSWORD_PER_IP_PER_MINUTE = 20;
    static final int RESET_PASSWORD_PER_IP_PER_MINUTE = 20;
    static final int EXTRACTION_PER_IP_PER_MINUTE = 30;
    static final int EXTRACTION_PER_USER_OR_CLIENT_PER_MINUTE = 10;

    /**
     * Hourly extraction caps: the invisible backstop that bounds abuse
     * cost over time (a slow drip under the per-minute caps) while staying
     * far above anything a normal student does -- a few marksheets with
     * retries is single digits per hour. The per-IP hour cap is sized for
     * a whole college-WiFi NAT address, not one student.
     *
     * Guests get three hour buckets: per-client (60/h), combined
     * IP+client (30/h, the binding cap for one browser on one connection),
     * and per-IP (240/h, the real limit when client ids are rotated --
     * the X-Client-Id header is spoofable, the IP is not). No visible
     * CAPTCHA or extra step is added for anyone.
     */
    static final int GUEST_EXTRACTION_PER_CLIENT_PER_HOUR = 60;
    static final int GUEST_EXTRACTION_PER_IP_AND_CLIENT_PER_HOUR = 30;
    static final int EXTRACTION_PER_USER_PER_HOUR = 60;
    static final int EXTRACTION_PER_IP_PER_HOUR = 240;

    private static final long WINDOW_SECONDS = 60;
    private static final long HOUR_WINDOW_SECONDS = 3600;
    private static final String CLIENT_ID_HEADER = "X-Client-Id";
    // Only accept a client id that is safe to use verbatim as a bucket key:
    // no separators/whitespace that could collide with other bucket namespaces.
    private static final Pattern SAFE_CLIENT_ID = Pattern.compile("[A-Za-z0-9-]{8,64}");

    static final String EXTRACTION_LIMIT_MESSAGE =
            "You've uploaded quite a few marksheets in a short time. Please wait a bit and try again "
                    + "-- you can still enter subjects manually meanwhile.";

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
        } else if (uri.endsWith("/api/auth/forgot-password")) {
            // Generous burst cap per IP (a campus NAT may have several
            // students resetting at once). The controller's sustained
            // per-IP cap and the service's per-account cooldown/attempt
            // limits still apply; the anti-enumeration response for
            // allowed requests is unchanged.
            rateLimiter.checkRateLimit("forgot_password:" + clientIp, FORGOT_PASSWORD_PER_IP_PER_MINUTE, WINDOW_SECONDS,
                    "Too many password reset requests. Please wait a minute and try again.");
        } else if (uri.endsWith("/api/auth/reset-password")) {
            rateLimiter.checkRateLimit("reset_password:" + clientIp, RESET_PASSWORD_PER_IP_PER_MINUTE, WINDOW_SECONDS, "Too many password reset verification attempts. Please try again later.");
        } else if (uri.endsWith("/api/marksheet/upload")) {
            checkExtractionRateLimit(request, "upload", clientIp);
        } else if (uri.endsWith("/api/marksheet/parse-guest")) {
            checkExtractionRateLimit(request, "parse_guest", clientIp);
        }

        return true;
    }

    /**
     * Extraction is the expensive path, so it gets layered buckets: strict
     * per-user (authenticated) or per-client + combined IP+client (guest,
     * via X-Client-Id) caps, plus the generous shared per-IP caps, each in
     * a per-minute burst window and a per-hour sustained window.
     *
     * Order matters: checkRateLimit records a hit only on success and throws
     * before recording when the bucket is full. Checking the stricter,
     * caller-specific buckets first means a request rejected there does not
     * consume the shared per-IP buckets (which would punish everyone else on
     * the same college WiFi). The converse leak -- a request that passes the
     * strict buckets but is rejected by an IP bucket has consumed strict
     * slots -- is unavoidable without a two-phase limiter and only affects
     * the caller themselves.
     *
     * Guests that send no (or an unsafe) X-Client-Id are bounded by the
     * per-IP buckets alone.
     */
    private void checkExtractionRateLimit(HttpServletRequest request, String endpointKey, String clientIp) {
        UUID userId = SecurityUtils.getCurrentUserId();
        if (userId != null) {
            rateLimiter.checkRateLimit(endpointKey + ":user-hour:" + userId,
                    EXTRACTION_PER_USER_PER_HOUR, HOUR_WINDOW_SECONDS, EXTRACTION_LIMIT_MESSAGE);
            rateLimiter.checkRateLimit(endpointKey + ":user:" + userId,
                    EXTRACTION_PER_USER_OR_CLIENT_PER_MINUTE, WINDOW_SECONDS, EXTRACTION_LIMIT_MESSAGE);
        } else {
            String clientId = request.getHeader(CLIENT_ID_HEADER);
            if (clientId != null && SAFE_CLIENT_ID.matcher(clientId).matches()) {
                rateLimiter.checkRateLimit(endpointKey + ":ip-client-hour:" + clientIp + ":" + clientId,
                        GUEST_EXTRACTION_PER_IP_AND_CLIENT_PER_HOUR, HOUR_WINDOW_SECONDS, EXTRACTION_LIMIT_MESSAGE);
                rateLimiter.checkRateLimit(endpointKey + ":client-hour:" + clientId,
                        GUEST_EXTRACTION_PER_CLIENT_PER_HOUR, HOUR_WINDOW_SECONDS, EXTRACTION_LIMIT_MESSAGE);
                rateLimiter.checkRateLimit(endpointKey + ":client:" + clientId,
                        EXTRACTION_PER_USER_OR_CLIENT_PER_MINUTE, WINDOW_SECONDS, EXTRACTION_LIMIT_MESSAGE);
            }
        }
        rateLimiter.checkRateLimit(endpointKey + ":ip-hour:" + clientIp,
                EXTRACTION_PER_IP_PER_HOUR, HOUR_WINDOW_SECONDS, EXTRACTION_LIMIT_MESSAGE);
        rateLimiter.checkRateLimit(endpointKey + ":" + clientIp,
                EXTRACTION_PER_IP_PER_MINUTE, WINDOW_SECONDS, EXTRACTION_LIMIT_MESSAGE);
    }
}
