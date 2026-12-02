package com.myproject.video.video_platform.service.security;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.myproject.video.video_platform.common.enums.user.UserRole;
import com.myproject.video.video_platform.dto.authetication.GoogleLoginRequest;
import com.myproject.video.video_platform.entity.user.Role;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.exception.auth.AuthenticationException;
import com.myproject.video.video_platform.repository.auth.RoleRepository;
import com.myproject.video.video_platform.repository.auth.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class GoogleSignInServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final RoleRepository roleRepository = mock(RoleRepository.class);
    private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);
    private final AuthService authService = mock(AuthService.class);
    private final GoogleTokenVerifier googleTokenVerifier = mock(GoogleTokenVerifier.class);

    private final GoogleSignInService googleSignInService = new GoogleSignInService(
            userRepository,
            roleRepository,
            passwordEncoder,
            authService,
            googleTokenVerifier
    );

    @Test
    void handleSignIn_firstGoogleLoginCreatesEnabledUserWithDefaultUserRole() throws Exception {
        GoogleLoginRequest request = googleLoginRequest();
        GoogleIdToken.Payload payload = googlePayload();
        Role userRole = new Role(1L, UserRole.USER.name());
        MockHttpServletResponse response = new MockHttpServletResponse();

        when(googleTokenVerifier.verify(request)).thenReturn(payload);
        when(userRepository.findByEmail("google@example.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode("GOOGLE_LOGIN_google@example.com")).thenReturn("encoded-google-password");
        when(roleRepository.findByRoleName(UserRole.USER.name())).thenReturn(userRole);

        googleSignInService.handleSignIn(request, response);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User saved = userCaptor.getValue();

        assertEquals("google@example.com", saved.getEmail());
        assertEquals("Grace", saved.getFirstName());
        assertEquals("Hopper", saved.getLastName());
        assertEquals("encoded-google-password", saved.getPassword());
        assertEquals("GOOGLE", saved.getAuthProvider());
        assertTrue(saved.isEnabled());
        assertFalse(saved.isOnboardingcompleted());
        assertTrue(saved.getRoles().contains(userRole));
        verify(authService).setAuthCookies(response, "google@example.com");
    }

    @Test
    void handleSignIn_firstGoogleLoginFailsIfDefaultUserRoleIsMissing() throws Exception {
        GoogleLoginRequest request = googleLoginRequest();

        when(googleTokenVerifier.verify(request)).thenReturn(googlePayload());
        when(userRepository.findByEmail("google@example.com")).thenReturn(Optional.empty());
        when(roleRepository.findByRoleName(UserRole.USER.name())).thenReturn(null);

        assertThrows(IllegalStateException.class, () ->
                googleSignInService.handleSignIn(request, new MockHttpServletResponse()));

        verify(userRepository, never()).save(org.mockito.Mockito.any());
        verify(authService, never()).setAuthCookies(org.mockito.Mockito.any(), org.mockito.Mockito.anyString());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void handleSignIn_rejectsMissingOrUnverifiedPayloadBeforeAccountLookup(boolean hasPayload) throws Exception {
        GoogleLoginRequest request = googleLoginRequest();
        GoogleIdToken.Payload payload = hasPayload ? googlePayload().setEmailVerified(false) : null;
        when(googleTokenVerifier.verify(request)).thenReturn(payload);

        assertThrows(AuthenticationException.class, () ->
                googleSignInService.handleSignIn(request, new MockHttpServletResponse()));

        verifyNoInteractions(userRepository, roleRepository, authService);
    }

    @ParameterizedTest
    @ValueSource(strings = { "LOCAL", "GOOGLE" })
    void handleSignIn_reusesExistingIdentityAndRoleOnEachSignIn(String provider) throws Exception {
        GoogleLoginRequest request = googleLoginRequest();
        User existing = new User();
        UUID existingId = UUID.randomUUID();
        Role creator = new Role(2L, UserRole.CREATOR.name());
        existing.setUserId(existingId);
        existing.setEmail("google@example.com");
        existing.setAuthProvider(provider);
        existing.setEnabled(true);
        existing.setOnboardingcompleted(true);
        existing.setRoles(Set.of(creator));
        when(googleTokenVerifier.verify(request)).thenReturn(googlePayload());
        when(userRepository.findByEmail(existing.getEmail())).thenReturn(Optional.of(existing));

        MockHttpServletResponse first = new MockHttpServletResponse();
        MockHttpServletResponse second = new MockHttpServletResponse();
        googleSignInService.handleSignIn(request, first);
        googleSignInService.handleSignIn(request, second);

        verify(authService).setAuthCookies(first, existing.getEmail());
        verify(authService).setAuthCookies(second, existing.getEmail());
        verify(userRepository, never()).save(org.mockito.Mockito.any());
        verifyNoInteractions(roleRepository, passwordEncoder);
        assertEquals(existingId, existing.getUserId());
        assertEquals(provider, existing.getAuthProvider());
        assertEquals(Set.of(creator), existing.getRoles());
        assertTrue(existing.isOnboardingcompleted());
    }

    private GoogleLoginRequest googleLoginRequest() {
        GoogleLoginRequest request = new GoogleLoginRequest();
        request.setIdToken("google-id-token");
        return request;
    }

    private GoogleIdToken.Payload googlePayload() {
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail("google@example.com");
        payload.setEmailVerified(true);
        payload.set("given_name", "Grace");
        payload.set("family_name", "Hopper");
        payload.set("name", "Grace Hopper");
        return payload;
    }
}
