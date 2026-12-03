package com.sambarspicy.security;

import com.sambarspicy.controller.AuthController;
import com.sambarspicy.dto.LoginRequest;
import com.sambarspicy.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoginRateLimiterTest {
    @Test
    void limitsEachPeerAndExpiresTheWindow() {
        MutableClock clock = new MutableClock();
        LoginRateLimiter limiter = new LoginRateLimiter(clock);
        for (int i = 0; i < 10; i++) assertTrue(limiter.allow("peer-a"));
        assertFalse(limiter.allow("peer-a"));
        assertTrue(limiter.allow("peer-b"));
        clock.now = clock.now.plusSeconds(60);
        assertTrue(limiter.allow("peer-a"));
    }

    @Test
    void blockedLoginReturns429WithoutCallingAuthentication() {
        LoginRateLimiter limiter = new LoginRateLimiter(new MutableClock());
        for (int i = 0; i < 10; i++) assertTrue(limiter.allow("127.0.0.1"));
        AuthService auth = mock(AuthService.class);
        AuthController controller = new AuthController(auth, limiter);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "203.0.113.1");
        var response = controller.login(new LoginRequest("admin", "invalid"), request, new MockHttpServletResponse());
        assertEquals(429, response.getStatusCode().value());
        assertEquals("60", response.getHeaders().getFirst("Retry-After"));
        verifyNoInteractions(auth);
    }

    private static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
