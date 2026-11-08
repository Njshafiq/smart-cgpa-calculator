package com.smartcgpa.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

@Component
public class ClientIpResolver {

    /**
     * Resolves the effective client IP address from the given request.
     * With server.forward-headers-strategy: framework configured,
     * Spring's ForwardedHeaderFilter safely handles forwarded headers
     * from trusted reverse proxies so request.getRemoteAddr() returns
     * the authentic client IP.
     * Manually reading arbitrary client-supplied X-Forwarded-For headers is
     * avoided in application code to prevent spoofing.
     */
    public String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "UNKNOWN_IP";
        }
        String remoteAddr = request.getRemoteAddr();
        if (remoteAddr == null || remoteAddr.isBlank()) {
            return "UNKNOWN_IP";
        }
        return remoteAddr.trim();
    }
}

