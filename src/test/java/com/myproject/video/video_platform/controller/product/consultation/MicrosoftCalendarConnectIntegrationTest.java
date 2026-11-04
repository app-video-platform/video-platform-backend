package com.myproject.video.video_platform.controller.product.consultation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.myproject.video.video_platform.repository.products.consultation.ConnectedCalendarRepository;
import com.myproject.video.video_platform.service.security.OAuthState;
import com.myproject.video.video_platform.service.user.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.calendar.microsoft.client-id=synthetic-calendar-client",
        "app.calendar.microsoft.redirect-uri=https://api.example.test/callback?next=a+b&encoded=%2B",
        "app.calendar.microsoft.tenant=common"})
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("test")
class MicrosoftCalendarConnectIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired OAuthState state;
    @Autowired ConnectedCalendarRepository calendars;
    @MockBean CurrentUserService currentUser;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void configureIdentity() { when(currentUser.getCurrentUserId()).thenReturn(userId); }

    @Test
    @WithMockUser(roles = "CREATOR")
    void creatorCanStartMicrosoftConsentWithBoundState() throws Exception { checkInit(); }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanStartMicrosoftConsentWithBoundState() throws Exception { checkInit(); }

    @Test
    @WithMockUser(roles = "USER")
    void userStillCannotStartCalendarConsent() throws Exception {
        mvc.perform(post("/api/calendars/connect").contentType(MediaType.APPLICATION_JSON)
                .content("{\"provider\":\"MICROSOFT\"}")).andExpect(status().isForbidden());
    }

    private void checkInit() throws Exception {
        long before = calendars.count();
        var result = mvc.perform(post("/api/calendars/connect").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(Map.of("provider", "MICROSOFT", "loginHint", "qa+tag@example.test"))))
                .andExpect(status().isOk()).andReturn();
        var response = mapper.readTree(result.getResponse().getContentAsString());
        URI url = URI.create(response.path("authorizationUrl").asText());
        assertEquals("https", url.getScheme());
        assertEquals("login.microsoftonline.com", url.getHost());
        Map<String, String> query = Arrays.stream(url.getRawQuery().split("&")).map(p -> p.split("=", 2))
                .collect(Collectors.toMap(p -> URLDecoder.decode(p[0], StandardCharsets.UTF_8),
                        p -> URLDecoder.decode(p[1], StandardCharsets.UTF_8)));
        assertEquals("synthetic-calendar-client", query.get("client_id"));
        assertEquals("https://api.example.test/callback?next=a+b&encoded=%2B", query.get("redirect_uri"));
        assertEquals("offline_access Calendars.Read Calendars.ReadWrite", query.get("scope"));
        assertEquals("qa+tag@example.test", query.get("login_hint"));
        assertEquals(response.path("state").asText(), query.get("state"));
        var verified = state.verify(query.get("state"));
        assertEquals(userId.toString(), verified.getUserId());
        assertEquals("MICROSOFT", verified.getProvider());
        assertTrue(verified.getExp() > Instant.now().getEpochSecond());
        assertEquals(before, calendars.count(), "Consent initialization must not create a connection");
    }
}
