package com.myproject.video.video_platform.controller.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.myproject.video.video_platform.entity.auth.VerificationToken;
import com.myproject.video.video_platform.entity.user.Role;
import com.myproject.video.video_platform.repository.auth.RoleRepository;
import com.myproject.video.video_platform.repository.auth.UserRepository;
import com.myproject.video.video_platform.repository.auth.VerificationTokenRepository;
import com.sendgrid.Request;
import com.sendgrid.Response;
import com.sendgrid.SendGrid;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"sendgrid.api.key=synthetic-key", "sendgrid.mail.from=sender@example.test"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RegistrationEmailFailureIntegrationTest {
    private static final String CSRF = "synthetic-registration-csrf";
    private static final String PASSWORD = "SyntheticPassword123";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired VerificationTokenRepository tokens;
    @MockBean SendGrid provider;

    @BeforeEach
    void ensureDefaultRole() {
        if (roles.findByRoleName("USER") == null) roles.save(new Role(null, "USER"));
    }

    @Test
    void guestCanBootstrapCsrfAndRegisterFromAllowedOrigin() throws Exception {
        String origin = "https://app.serious-debauchery.click";
        var bootstrap = mvc.perform(get("/api/auth/csrf").header("Origin", origin))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(cookie().secure("XSRF-TOKEN", true))
                .andExpect(cookie().httpOnly("XSRF-TOKEN", false))
                .andExpect(cookie().doesNotExist("JWT_TOKEN"))
                .andExpect(cookie().doesNotExist("REFRESH_TOKEN"))
                .andReturn();
        Cookie csrf = bootstrap.getResponse().getCookie("XSRF-TOKEN");
        String token = mapper.readTree(bootstrap.getResponse().getContentAsString()).get("token").asText();
        assertEquals(csrf.getValue(), token);
        assertFalse(token.isBlank());
        assertEquals("None", csrf.getAttribute("SameSite"));

        mvc.perform(get("/api/auth/csrf").header("Origin", origin).cookie(csrf))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").value(token))
                .andExpect(cookie().doesNotExist("XSRF-TOKEN"));

        String email = "guest-" + UUID.randomUUID() + "@example.test";
        var accepted = new Response();
        accepted.setStatusCode(202);
        when(provider.api(any(Request.class))).thenReturn(accepted);
        mvc.perform(post("/api/auth/register").header("Origin", origin)
                        .contentType(MediaType.APPLICATION_JSON).cookie(csrf).header("X-XSRF-TOKEN", token)
                        .content(mapper.writeValueAsString(Map.of("firstName", "Synthetic", "lastName", "Guest",
                                "email", email, "password", PASSWORD))))
                .andExpect(status().isOk());
        assertFalse(users.findByEmail(email).orElseThrow().isEnabled());
        verify(provider).api(any(Request.class));
    }

    @Test
    void csrfBootstrapRejectsAnUntrustedOrigin() throws Exception {
        mvc.perform(get("/api/auth/csrf").header("Origin", "https://untrusted.example.test"))
                .andExpect(status().isForbidden())
                .andExpect(cookie().doesNotExist("XSRF-TOKEN"));
    }

    @ParameterizedTest
    @ValueSource(ints = {199, 300, 400, 401, 429, 500})
    void providerFailureRollsBackAndSameAddressCanRetry(int status) throws Exception {
        exerciseFailure(status, false);
    }

    @Test
    void transportFailureRollsBackAndSameAddressCanRetry() throws Exception {
        exerciseFailure(202, true);
    }

    private void exerciseFailure(int initialStatus, boolean initialIoFailure) throws Exception {
        String email = "registration-" + UUID.randomUUID() + "@example.test";
        var status = new AtomicInteger(initialStatus);
        var ioFailure = new AtomicBoolean(initialIoFailure);
        var calls = new AtomicInteger();
        // The actual EmailService still builds and handles every provider request.
        when(provider.api(any(Request.class))).thenAnswer(invocation -> {
            calls.incrementAndGet();
            if (ioFailure.get()) throw new IOException("synthetic transport failure");
            Response response = new Response(); response.setStatusCode(status.get());
            response.setBody("synthetic provider response"); return response;
        });
        long initialUsers = users.count(); long initialTokens = tokens.count();
        register(email, 400);
        assertTrue(users.findByEmail(email).isEmpty(), "A failed new registration must not reserve the email");
        assertEquals(initialUsers, users.count());
        assertEquals(initialTokens, tokens.count(), "A failed send must not leave a valid token");
        assertEquals(1, calls.get());
        status.set(202); ioFailure.set(false);
        register(email, 200);
        verifyAndLogin(email);
        UUID registeredId = users.findByEmail(email).orElseThrow().getUserId();
        register(email, 401);
        assertEquals(2, calls.get(), "An existing account must not be registered or mailed again");
        verify(provider, times(2)).api(any(Request.class));
        assertEquals(registeredId, users.findByEmail(email).orElseThrow().getUserId());
        assertTrue(users.findByEmail(email).orElseThrow().isEnabled());
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 202, 299})
    void acceptedProviderResponsesKeepNormalVerificationFlow(int status) throws Exception {
        String email = "accepted-" + UUID.randomUUID() + "@example.test";
        when(provider.api(any(Request.class))).thenAnswer(invocation -> {
            Request request = invocation.getArgument(0);
            assertEquals("mail/send", request.getEndpoint());
            var body = mapper.readTree(request.getBody());
            assertEquals(email, body.path("personalizations").get(0).path("to").get(0).path("email").asText());
            assertEquals("sender@example.test", body.path("from").path("email").asText());
            Response response = new Response(); response.setStatusCode(status); return response;
        });
        register(email, 200); verifyAndLogin(email);
        verify(provider).api(any(Request.class));
    }

    private void register(String email, int status) throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .cookie(new Cookie("XSRF-TOKEN", CSRF)).header("X-XSRF-TOKEN", CSRF)
                .content(mapper.writeValueAsString(Map.of("firstName", "Synthetic", "lastName", "Recovery",
                        "email", email, "password", PASSWORD))))
                .andExpect(status().is(status));
    }

    private void verifyAndLogin(String email) throws Exception {
        var user = users.findByEmail(email).orElseThrow(); assertFalse(user.isEnabled());
        var matching = tokens.findAll().stream().filter(t -> t.getUser().getUserId().equals(user.getUserId())).toList();
        assertEquals(1, matching.size());
        VerificationToken token = matching.get(0);
        var submitted = ArgumentCaptor.forClass(Request.class);
        verify(provider, atLeastOnce()).api(submitted.capture());
        var requests = submitted.getAllValues();
        var acceptedMail = mapper.readTree(requests.get(requests.size() - 1).getBody());
        assertTrue(acceptedMail.path("content").get(0).path("value").asText()
                .contains("/verify-email?token=" + token.getToken()));
        var login = mapper.writeValueAsString(Map.of("email", email, "password", PASSWORD));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(login))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/verify").param("token", token.getToken())).andExpect(status().isOk());
        assertTrue(tokens.findByToken(token.getToken()).isEmpty());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(login))
                .andExpect(status().isOk()).andExpect(cookie().exists("JWT_TOKEN"));
    }
}
