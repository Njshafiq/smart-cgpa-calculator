package com.smartcgpa.security;

import org.apache.catalina.Valve;
import org.apache.catalina.connector.Connector;
import org.apache.catalina.connector.Request;
import org.apache.catalina.connector.Response;
import org.apache.catalina.valves.RemoteIpValve;
import org.apache.catalina.valves.ValveBase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ClientIpResolverTest {

    private static final String TRUSTED_PROXIES_REGEX =
            "10\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|192\\.168\\.\\d{1,3}\\.\\d{1,3}|172\\.(1[6-9]|2\\d|3[01])\\.\\d{1,3}\\.\\d{1,3}|127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}|0:0:0:0:0:0:0:1|::1";

    private final ClientIpResolver resolver = new ClientIpResolver();

    @Test
    @DisplayName("Should return UNKNOWN_IP when request is null")
    void shouldReturnUnknownIpWhenRequestIsNull() {
        assertEquals("UNKNOWN_IP", resolver.resolveClientIp(null));
    }

    @Test
    @DisplayName("Should return UNKNOWN_IP when remote address is blank")
    void shouldReturnUnknownIpWhenRemoteAddrIsBlank() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("   ");
        assertEquals("UNKNOWN_IP", resolver.resolveClientIp(request));
    }

    @Test
    @DisplayName("Should return direct client IP when connecting without reverse proxy")
    void shouldReturnDirectClientIp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.168.1.15");
        assertEquals("192.168.1.15", resolver.resolveClientIp(request));
    }

    @Test
    @DisplayName("Should ignore spoofed X-Forwarded-For header on direct socket request")
    void shouldIgnoreSpoofedForwardedHeaderOnDirectRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("198.51.100.99");
        request.addHeader("X-Forwarded-For", "8.8.8.8");
        request.addHeader("X-Forwarded-Proto", "https");

        // The resolver relies on remote address, ignoring unverified client-supplied headers
        assertEquals("198.51.100.99", resolver.resolveClientIp(request));
    }

    @Test
    @DisplayName("RemoteIpValve should resolve client IP when request arrives from trusted internal proxy")
    void shouldResolveForwardedClientIpFromTrustedProxy() throws Exception {
        RemoteIpValve valve = new RemoteIpValve();
        valve.setInternalProxies(TRUSTED_PROXIES_REGEX);
        valve.setRemoteIpHeader("x-forwarded-for");
        valve.setProtocolHeader("x-forwarded-proto");

        final boolean[] valveInvoked = {false};
        valve.setNext(new ValveBase() {
            @Override
            public void invoke(Request req, Response res) {
                valveInvoked[0] = true;
                // Downstream in the pipeline (where controllers/interceptors execute), remoteAddr is the forwarded client IP
                assertEquals("203.0.113.195", req.getRemoteAddr());
                assertEquals("203.0.113.195", resolver.resolveClientIp(req));
            }
        });

        org.apache.coyote.Request coyoteRequest = new org.apache.coyote.Request();
        coyoteRequest.remoteAddr().setString("10.0.0.1"); // Trusted private proxy socket IP
        coyoteRequest.getMimeHeaders().addValue("x-forwarded-for").setString("203.0.113.195");
        coyoteRequest.getMimeHeaders().addValue("x-forwarded-proto").setString("https");

        Connector connector = new Connector();
        Request request = new Request(connector);
        request.setCoyoteRequest(coyoteRequest);

        valve.invoke(request, new Response());
        org.junit.jupiter.api.Assertions.assertTrue(valveInvoked[0], "Downstream valve should have been invoked");
    }

    @Test
    @DisplayName("RemoteIpValve should reject spoofed X-Forwarded-For from untrusted public client")
    void shouldRejectSpoofedForwardedIpFromUntrustedPublicClient() throws Exception {
        RemoteIpValve valve = new RemoteIpValve();
        valve.setInternalProxies(TRUSTED_PROXIES_REGEX);
        valve.setRemoteIpHeader("x-forwarded-for");
        valve.setProtocolHeader("x-forwarded-proto");

        final boolean[] valveInvoked = {false};
        valve.setNext(new ValveBase() {
            @Override
            public void invoke(Request req, Response res) {
                valveInvoked[0] = true;
                // Downstream, because 198.51.100.22 does not match internalProxies, the valve ignores X-Forwarded-For
                assertEquals("198.51.100.22", req.getRemoteAddr());
                assertEquals("198.51.100.22", resolver.resolveClientIp(req));
            }
        });

        org.apache.coyote.Request coyoteRequest = new org.apache.coyote.Request();
        coyoteRequest.remoteAddr().setString("198.51.100.22"); // Untrusted public client socket IP
        coyoteRequest.getMimeHeaders().addValue("x-forwarded-for").setString("8.8.8.8"); // Attacker's spoofed header
        coyoteRequest.getMimeHeaders().addValue("x-forwarded-proto").setString("https");

        Connector connector = new Connector();
        Request request = new Request(connector);
        request.setCoyoteRequest(coyoteRequest);

        valve.invoke(request, new Response());
        org.junit.jupiter.api.Assertions.assertTrue(valveInvoked[0], "Downstream valve should have been invoked");
    }
}

