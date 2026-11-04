package com.myproject.video.video_platform.service.product.consultation.calendar;

import com.myproject.video.video_platform.service.security.calendar.CalendarProperties;
import com.myproject.video.video_platform.support.OAuthFormCapture;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MicrosoftCalendarTokenFormTest {
    @ParameterizedTest
    @ValueSource(strings = {"synthetic-simple-code", "synthetic+code/&=x", "synthetic %2B é&scope=unexpected", "synthetic%25+=x"})
    void tokenFormPreservesEveryDecodedFieldExactlyOnce(String code) {
        var properties = new CalendarProperties();
        var microsoft = properties.getMicrosoft();
        microsoft.setClientId("synthetic+client&value=one");
        microsoft.setClientSecret("synthetic secret+&=%2Bé");
        microsoft.setRedirectUri("https://api.example.test/callback?next=a+b&encoded=%2B");
        var client = new MicrosoftCalendarClient(properties);
        var captured = new AtomicReference<OAuthFormCapture.Form>();
        ReflectionTestUtils.setField(client, "web", OAuthFormCapture.transport(
                "{\"access_token\":\"synthetic-access\",\"refresh_token\":\"synthetic-refresh\"}", captured::set));

        assertEquals("synthetic-access", client.exchangeCodeForTokens(code).accessToken());
        var form = captured.get();
        assertNotNull(form);
        assertEquals(HttpMethod.POST, form.method());
        assertEquals(URI.create("https://login.microsoftonline.com/common/oauth2/v2.0/token"), form.uri());
        assertTrue(MediaType.APPLICATION_FORM_URLENCODED.isCompatibleWith(form.contentType()));
        var expected = Map.of("client_id", List.of(microsoft.getClientId()),
                "client_secret", List.of(microsoft.getClientSecret()), "code", List.of(code),
                "redirect_uri", List.of(microsoft.getRedirectUri()), "grant_type", List.of("authorization_code"),
                "scope", List.of("offline_access Calendars.Read Calendars.ReadWrite"));
        assertTrue(expected.equals(form.fields()), "Decoded form must preserve every original field exactly once");
    }
}
