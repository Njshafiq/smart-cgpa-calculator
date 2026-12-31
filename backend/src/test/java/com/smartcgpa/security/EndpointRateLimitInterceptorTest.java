package com.smartcgpa.security;

import com.smartcgpa.exception.RateLimitException;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Collections;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Bucket wiring for {@link EndpointRateLimitInterceptor}: college-WiFi-friendly
 * per-IP caps, plus stricter per-user / per-client / combined IP+client
 * buckets on extraction (per-minute burst and per-hour sustained) that are
 * checked first so a rejection there does not consume the shared per-IP
 * buckets.
 */
@ExtendWith(MockitoExtension.class)
class EndpointRateLimitInterceptorTest {

    private static final String IP = "198.51.100.10";

    @Mock
    private ClientIpRateLimiter rateLimiter;

    @Mock
    private ClientIpResolver ipResolver;

    @Mock
    private HttpServletRequest request;

    private EndpointRateLimitInterceptor interceptor;

    @BeforeEach
    void setUp() {
        interceptor = new EndpointRateLimitInterceptor(rateLimiter, ipResolver);
        org.mockito.Mockito.lenient().when(ipResolver.resolveClientIp(request)).thenReturn(IP);
        when(request.getMethod()).thenReturn("POST");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void uri(String uri) {
        when(request.getRequestURI()).thenReturn(uri);
    }

    @Test
    @DisplayName("Auth endpoints: raised per-IP limits (login 30, register 20, google 30, forgot 20, reset 20 per minute)")
    void authEndpointsUseRaisedPerIpLimits() {
        uri("/api/auth/login");
        assertTrue(interceptor.preHandle(request, null, null));
        verify(rateLimiter).checkRateLimit(eq("login:" + IP), eq(30), eq(60L), anyString());

        uri("/api/auth/register");
        assertTrue(interceptor.preHandle(request, null, null));
        verify(rateLimiter).checkRateLimit(eq("register:" + IP), eq(20), eq(60L), anyString());

        uri("/api/auth/google");
        assertTrue(interceptor.preHandle(request, null, null));
        verify(rateLimiter).checkRateLimit(eq("google_auth:" + IP), eq(30), eq(60L), anyString());

        uri("/api/auth/forgot-password");
        assertTrue(interceptor.preHandle(request, null, null));
        verify(rateLimiter).checkRateLimit(eq("forgot_password:" + IP), eq(20), eq(60L), anyString());

        uri("/api/auth/reset-password");
        assertTrue(interceptor.preHandle(request, null, null));
        verify(rateLimiter).checkRateLimit(eq("reset_password:" + IP), eq(20), eq(60L), anyString());
    }

    @Test
    @DisplayName("Upload authenticated: per-user hour+minute checked before per-IP hour+minute")
    void uploadAuthenticatedChecksUserBucketBeforeIpBucket() {
        UUID userId = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId.toString(), null, Collections.emptyList()));
        uri("/api/marksheet/upload");

        assertTrue(interceptor.preHandle(request, null, null));

        InOrder order = inOrder(rateLimiter);
        order.verify(rateLimiter).checkRateLimit(eq("upload:user-hour:" + userId), eq(60), eq(3600L), anyString());
        order.verify(rateLimiter).checkRateLimit(eq("upload:user:" + userId), eq(10), eq(60L), anyString());
        order.verify(rateLimiter).checkRateLimit(eq("upload:ip-hour:" + IP), eq(240), eq(3600L), anyString());
        order.verify(rateLimiter).checkRateLimit(eq("upload:" + IP), eq(30), eq(60L), anyString());
    }

    @Test
    @DisplayName("Parse-guest with safe X-Client-Id: combined IP+client hour, client hour+minute, then IP hour+minute")
    void parseGuestWithClientIdChecksClientBucketsBeforeIpBuckets() {
        uri("/api/marksheet/parse-guest");
        when(request.getHeader("X-Client-Id")).thenReturn("client-abc-123");

        assertTrue(interceptor.preHandle(request, null, null));

        InOrder order = inOrder(rateLimiter);
        order.verify(rateLimiter).checkRateLimit(
                eq("parse_guest:ip-client-hour:" + IP + ":client-abc-123"), eq(30), eq(3600L), anyString());
        order.verify(rateLimiter).checkRateLimit(eq("parse_guest:client-hour:client-abc-123"), eq(60), eq(3600L), anyString());
        order.verify(rateLimiter).checkRateLimit(eq("parse_guest:client:client-abc-123"), eq(10), eq(60L), anyString());
        order.verify(rateLimiter).checkRateLimit(eq("parse_guest:ip-hour:" + IP), eq(240), eq(3600L), anyString());
        order.verify(rateLimiter).checkRateLimit(eq("parse_guest:" + IP), eq(30), eq(60L), anyString());
    }

    @Test
    @DisplayName("Stricter-bucket rejection does not consume the shared per-IP buckets")
    void stricterBucketRejectionSkipsIpBucket() {
        uri("/api/marksheet/parse-guest");
        when(request.getHeader("X-Client-Id")).thenReturn("client-abc-123");
        doThrow(new RateLimitException(EndpointRateLimitInterceptor.EXTRACTION_LIMIT_MESSAGE, 60))
                .when(rateLimiter).checkRateLimit(
                        eq("parse_guest:ip-client-hour:" + IP + ":client-abc-123"), anyInt(), anyLong(), anyString());

        assertThrows(RateLimitException.class, () -> interceptor.preHandle(request, null, null));

        verify(rateLimiter, never()).checkRateLimit(eq("parse_guest:ip-hour:" + IP), anyInt(), anyLong(), anyString());
        verify(rateLimiter, never()).checkRateLimit(eq("parse_guest:" + IP), anyInt(), anyLong(), anyString());
    }

    @Test
    @DisplayName("Parse-guest without a client id is bounded by the per-IP buckets alone")
    void parseGuestWithoutClientIdUsesIpBucketsOnly() {
        uri("/api/marksheet/parse-guest");
        when(request.getHeader("X-Client-Id")).thenReturn(null);

        assertTrue(interceptor.preHandle(request, null, null));

        verify(rateLimiter).checkRateLimit(eq("parse_guest:ip-hour:" + IP), eq(240), eq(3600L), anyString());
        verify(rateLimiter).checkRateLimit(eq("parse_guest:" + IP), eq(30), eq(60L), anyString());
        verify(rateLimiter, never()).checkRateLimit(
                org.mockito.ArgumentMatchers.startsWith("parse_guest:client"), anyInt(), anyLong(), anyString());
        verify(rateLimiter, never()).checkRateLimit(
                org.mockito.ArgumentMatchers.startsWith("parse_guest:ip-client"), anyInt(), anyLong(), anyString());
    }

    @Test
    @DisplayName("Unsafe X-Client-Id values are ignored (too short, illegal chars, too long)")
    void unsafeClientIdsAreIgnored() {
        uri("/api/marksheet/parse-guest");

        for (String bad : new String[]{"short", "has space in it", "semi;colon-1234", "a".repeat(65), "../etc/passwd"}) {
            when(request.getHeader("X-Client-Id")).thenReturn(bad);
            assertTrue(interceptor.preHandle(request, null, null));
        }

        // Only the per-IP buckets were checked, once per request.
        verify(rateLimiter, times(5))
                .checkRateLimit(eq("parse_guest:ip-hour:" + IP), eq(240), eq(3600L), anyString());
        verify(rateLimiter, times(5))
                .checkRateLimit(eq("parse_guest:" + IP), eq(30), eq(60L), anyString());
        verify(rateLimiter, never()).checkRateLimit(
                org.mockito.ArgumentMatchers.startsWith("parse_guest:client"), anyInt(), anyLong(), anyString());
    }

    @Test
    @DisplayName("Authenticated user id wins over X-Client-Id on parse-guest")
    void authenticatedUserBucketWinsOverClientId() {
        UUID userId = UUID.randomUUID();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(userId.toString(), null, Collections.emptyList()));
        uri("/api/marksheet/parse-guest");

        assertTrue(interceptor.preHandle(request, null, null));

        verify(rateLimiter).checkRateLimit(eq("parse_guest:user-hour:" + userId), eq(60), eq(3600L), anyString());
        verify(rateLimiter).checkRateLimit(eq("parse_guest:user:" + userId), eq(10), eq(60L), anyString());
        verify(rateLimiter).checkRateLimit(eq("parse_guest:ip-hour:" + IP), eq(240), eq(3600L), anyString());
        verify(rateLimiter).checkRateLimit(eq("parse_guest:" + IP), eq(30), eq(60L), anyString());
    }

    @Test
    @DisplayName("Non-POST requests are not rate-limited")
    void nonPostRequestsPassThrough() {
        when(request.getMethod()).thenReturn("GET");

        assertTrue(interceptor.preHandle(request, null, null));

        verifyNoInteractions(rateLimiter);
    }
}
