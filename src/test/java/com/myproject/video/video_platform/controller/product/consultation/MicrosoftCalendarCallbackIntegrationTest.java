package com.myproject.video.video_platform.controller.product.consultation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.myproject.video.video_platform.entity.user.User;
import com.myproject.video.video_platform.repository.auth.UserRepository;
import com.myproject.video.video_platform.repository.products.consultation.ConnectedCalendarRepository;
import com.myproject.video.video_platform.service.product.consultation.calendar.MicrosoftCalendarClient;
import com.myproject.video.video_platform.service.security.TokenCrypto;
import com.myproject.video.video_platform.service.security.calendar.CalendarProperties;
import com.myproject.video.video_platform.support.OAuthFormCapture;
import com.myproject.video.video_platform.service.user.CurrentUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.calendar.microsoft.client-id=synthetic-client",
        "app.calendar.microsoft.client-secret=synthetic secret+&=%2Bé",
        "app.calendar.microsoft.redirect-uri=https://api.example.test/callback?next=a+b&encoded=%2B"})
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
@WithMockUser(roles = "CREATOR")
class MicrosoftCalendarCallbackIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired UserRepository users;
    @Autowired ConnectedCalendarRepository calendars;
    @Autowired MicrosoftCalendarClient microsoft;
    @Autowired TokenCrypto crypto;
    @Autowired CalendarProperties properties;
    @MockBean CurrentUserService currentUser;
    private UUID owner;
    private WebClient originalTransport;
    private final AtomicReference<String> response = new AtomicReference<>();

    @BeforeEach
    void setup() {
        User user = new User(); user.setUserId(UUID.randomUUID());
        user.setEmail("calendar-callback-" + UUID.randomUUID() + "@example.test");
        user.setFirstName("Synthetic"); user.setLastName("Callback"); user.setPassword("synthetic");
        owner = users.saveAndFlush(user).getUserId();
        when(currentUser.getCurrentUserId()).thenReturn(owner);
        originalTransport = (WebClient) ReflectionTestUtils.getField(microsoft, "web");
        ReflectionTestUtils.setField(microsoft, "web", WebClient.builder().exchangeFunction(request ->
                Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                        .body(response.get()).build())).build());
    }

    @AfterEach
    void cleanup() {
        if (originalTransport != null) ReflectionTestUtils.setField(microsoft, "web", originalTransport);
        if (owner != null) {
            calendars.deleteAll(calendars.findAllByTeacherId(owner));
            users.deleteById(owner);
        }
    }

    @Test
    void blankAccessTokenCannotCreateConnection() throws Exception { rejectBlank(); }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminAlsoCannotPersistBlankAccessToken() throws Exception { rejectBlank(); }

    private void rejectBlank() throws Exception {
        reject("{\"access_token\":\"\",\"refresh_token\":\"synthetic-refresh\",\"expires_in\":3600}");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"access_token\":null}", "{\"access_token\":\" \\t\\n\"}", "{\"access_token\":23}"})
    void malformedResponsesCannotCreateConnection(String body) throws Exception { reject(body); }

    private void reject(String body) throws Exception {
        response.set(body);
        mvc.perform(get("/api/calendars/oauth/MICROSOFT/callback")
                .param("code", "synthetic-code").param("state", startConsent()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Microsoft token exchange returned no usable access_token"));
        assertTrue(calendars.findAllByTeacherId(owner).isEmpty());
        mvc.perform(get("/api/calendars")).andExpect(status().isOk()).andExpect(content().json("[]"));
    }

    @Test
    void creatorValidTokenResponsePersistsEncryptedConnection() throws Exception { accept(true); }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminValidTokenResponseCanHaveUnknownExpiry() throws Exception { accept(false); }

    private void accept(boolean expiry) throws Exception {
        response.set("{\"access_token\":\"synthetic-access\",\"refresh_token\":\"synthetic-refresh\""
                + (expiry ? ",\"expires_in\":3600}" : "}"));
        String code = "synthetic-code+/= &%2Bé";
        var captured = new AtomicReference<OAuthFormCapture.Form>();
        ReflectionTestUtils.setField(microsoft, "web", OAuthFormCapture.transport(response.get(), captured::set));
        var result = mvc.perform(get("/api/calendars/oauth/MICROSOFT/callback")
                .param("code", code).param("state", startConsent()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.provider").value("MICROSOFT")).andReturn();
        var configured = properties.getMicrosoft();
        var expectedForm = Map.of("client_id", List.of(configured.getClientId()),
                "client_secret", List.of(configured.getClientSecret()), "code", List.of(code),
                "redirect_uri", List.of(configured.getRedirectUri()), "grant_type", List.of("authorization_code"),
                "scope", List.of("offline_access Calendars.Read Calendars.ReadWrite"));
        assertNotNull(captured.get());
        assertTrue(expectedForm.equals(captured.get().fields()), "Callback token form must preserve configured values and code");
        var body = mapper.readTree(result.getResponse().getContentAsString());
        UUID id = UUID.fromString(body.path("id").asText());
        var saved = calendars.findById(id).orElseThrow();
        assertEquals(owner, saved.getTeacherId());
        assertEquals("synthetic-access", crypto.decrypt(saved.getOauthTokenEnc()));
        assertEquals("synthetic-refresh", crypto.decrypt(saved.getRefreshTokenEnc()));
        assertNotEquals("synthetic-access", saved.getOauthTokenEnc());
        assertNotEquals("synthetic-refresh", saved.getRefreshTokenEnc());
        if (expiry) assertNotNull(saved.getExpiresAt()); else assertNull(saved.getExpiresAt());
        assertEquals(1, calendars.findAllByTeacherId(owner).size());
        var listing = mvc.perform(get("/api/calendars")).andExpect(status().isOk()).andReturn();
        assertFalse(listing.getResponse().getContentAsString().contains("synthetic-access"));
        assertFalse(listing.getResponse().getContentAsString().contains(saved.getOauthTokenEnc()));
        mvc.perform(delete("/api/calendars/{id}", id)).andExpect(status().isNoContent());
        assertTrue(calendars.findAllByTeacherId(owner).isEmpty());
    }

    private String startConsent() throws Exception {
        var result = mvc.perform(post("/api/calendars/connect").contentType(MediaType.APPLICATION_JSON)
                .content("{\"provider\":\"MICROSOFT\"}")).andExpect(status().isOk()).andReturn();
        return mapper.readTree(result.getResponse().getContentAsString()).path("state").asText();
    }
}
