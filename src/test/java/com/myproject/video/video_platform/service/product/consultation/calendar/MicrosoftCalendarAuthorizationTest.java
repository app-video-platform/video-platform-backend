package com.myproject.video.video_platform.service.product.consultation.calendar;

import com.myproject.video.video_platform.service.security.calendar.CalendarProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

class MicrosoftCalendarAuthorizationTest {
    @ParameterizedTest
    @ValueSource(strings = {"https://api.example.test/callback", "https://api.example.test/callback?next=a+b&encoded=%2B",
            "https://api.example.test/é/callback?value={literal}&return=/a?b=c"})
    void queryValuesRoundTripWithoutLosingScopesStateOrTaggedLoginHint(String redirect) {
        CalendarProperties properties = properties(redirect);
        var client = new MicrosoftCalendarClient(properties);
        String state = "synthetic+state/&?= %é";
        String hint = "qa+tag@example.test";
        URI uri = URI.create(client.buildAuthorizationUrl(state, hint));
        assertEquals("https", uri.getScheme());
        assertEquals("login.microsoftonline.com", uri.getHost());
        assertEquals("/common/oauth2/v2.0/authorize", uri.getPath());
        assertEquals(Map.of("client_id", "synthetic+client&value=one", "redirect_uri", redirect,
                "response_type", "code", "response_mode", "query",
                "scope", "offline_access Calendars.Read Calendars.ReadWrite", "state", state, "login_hint", hint), query(uri));
        assertFalse(uri.toString().contains(properties.getMicrosoft().getClientSecret()));
    }

    @Test
    void missingOrBlankLoginHintIsOmitted() {
        var properties = properties("https://api.example.test/callback");
        properties.getMicrosoft().setClientId("synthetic-client");
        var client = new MicrosoftCalendarClient(properties);
        for (String hint : new String[]{null, "", " \t"}) {
            Map<String, String> query = query(URI.create(client.buildAuthorizationUrl("synthetic-state", hint)));
            assertEquals(6, query.size());
            assertFalse(query.containsKey("login_hint"));
            assertEquals("synthetic-state", query.get("state"));
        }
    }

    private CalendarProperties properties(String redirect) {
        var properties = new CalendarProperties();
        properties.getMicrosoft().setClientId("synthetic+client&value=one");
        properties.getMicrosoft().setClientSecret("synthetic-secret-never-in-authorization-url");
        properties.getMicrosoft().setRedirectUri(redirect);
        return properties;
    }

    private Map<String, String> query(URI uri) {
        return Arrays.stream(uri.getRawQuery().split("&")).map(pair -> pair.split("=", 2))
                .collect(Collectors.toMap(pair -> decode(pair[0]), pair -> decode(pair[1])));
    }

    private String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
