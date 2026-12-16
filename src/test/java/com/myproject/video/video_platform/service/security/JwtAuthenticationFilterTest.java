package com.myproject.video.video_platform.service.security;

import com.myproject.video.video_platform.common.enums.user.UserRole;
import com.myproject.video.video_platform.entity.user.Role;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.exception.auth.InvalidTokenException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtAuthenticationFilterTest {

    private static final String TEST_SIGNING_KEY = "12345678901234567890123456789012";

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void jwtCookieSetsUuidPrincipalAndRoleAuthorities() throws Exception {
        JwtProvider jwtProvider = new JwtProvider();
        ReflectionTestUtils.setField(jwtProvider, "jwtSecret", TEST_SIGNING_KEY);
        ReflectionTestUtils.setField(jwtProvider, "jwtExpirationInMillis", 3600000L);

        User user = new User();
        UUID userId = UUID.randomUUID();
        user.setUserId(userId);
        user.setEmail("creator@example.com");
        user.setRoles(Set.of(new Role(1L, UserRole.CREATOR.name())));

        String token = jwtProvider.generateToken(user);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/user/userInfo");
        request.setCookies(new Cookie("JWT_TOKEN", token));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Authentication> authentication = new AtomicReference<>();

        FilterChain chain = (servletRequest, servletResponse) ->
                authentication.set(SecurityContextHolder.getContext().getAuthentication());

        jwtProvider.jwtAuthenticationFilter().doFilter(request, response, chain);

        Authentication auth = authentication.get();
        assertEquals(userId.toString(), auth.getName());
        assertTrue(auth.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_CREATOR")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"malformed", "expired"})
    void rejectsUnusableAccessCookieBeforePrivateRead(String scenario) {
        JwtProvider provider = new JwtProvider();
        ReflectionTestUtils.setField(provider, "jwtSecret", TEST_SIGNING_KEY);
        ReflectionTestUtils.setField(provider, "jwtExpirationInMillis", -60_000L);

        User user = new User();
        user.setUserId(UUID.randomUUID());
        user.setEmail("expired@example.test");
        user.setRoles(Set.of(new Role(1L, UserRole.USER.name())));

        String token = scenario.equals("expired") ? provider.generateToken(user) : "malformed-test-token";
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/user/userInfo");
        request.setCookies(new Cookie("JWT_TOKEN", token));
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<Boolean> reachedController = new AtomicReference<>(false);

        assertThrows(InvalidTokenException.class, () -> provider.jwtAuthenticationFilter().doFilter(
                request, response, (servletRequest, servletResponse) -> reachedController.set(true)));

        assertFalse(reachedController.get());
        assertNull(SecurityContextHolder.getContext().getAuthentication());
        Cookie cleared = response.getCookie("JWT_TOKEN");
        assertNotNull(cleared);
        assertEquals(0, cleared.getMaxAge());
        assertTrue(cleared.isHttpOnly());
    }
}
