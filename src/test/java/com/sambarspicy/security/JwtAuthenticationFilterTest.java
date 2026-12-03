package com.sambarspicy.security;

import com.sambarspicy.enums.UserRole;
import com.sambarspicy.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterTest {
    @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }

    @Test void usesCurrentAccountRoleAndRejectsDeactivatedAccounts() throws Exception {
        JwtTokenProvider tokens = mock(JwtTokenProvider.class);
        CustomUserDetailsService users = mock(CustomUserDetailsService.class);
        var oldClaims = new CustomUserDetails(1, "admin", "Admin", UserRole.ADMIN, true);
        var current = new CustomUserDetails(new User(1, UserRole.READ_ONLY, "admin", "Admin", "hash"));
        when(tokens.getUserDetailsFromToken("valid")).thenReturn(oldClaims);
        when(users.loadUserById(1)).thenReturn(current).thenThrow(new DisabledException("disabled"));
        var filter = new JwtAuthenticationFilter(tokens, users);
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer valid");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
        assertTrue(SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .anyMatch(role -> role.getAuthority().equals("ROLE_READ_ONLY")));
        SecurityContextHolder.clearContext();
        var next = new MockHttpServletRequest();
        next.addHeader("Authorization", "Bearer valid");
        filter.doFilter(next, new MockHttpServletResponse(), new MockFilterChain());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }
}
