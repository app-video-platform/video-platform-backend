package com.myproject.video.video_platform.service.product.consultation.calendar;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.myproject.video.video_platform.exception.auth.OAuthTokenExchangeException;
import com.myproject.video.video_platform.service.security.calendar.CalendarProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;

class MicrosoftCalendarTokenTest {
    static Stream<Arguments> invalidAccessTokens() {
        return Stream.of(Arguments.of((Object) null), Arguments.of(""), Arguments.of(" \t\r\n"),
                Arguments.of(42), Arguments.of(false), Arguments.of(Map.of("unexpected", "value")),
                Arguments.of(List.of("synthetic")));
    }

    @ParameterizedTest
    @MethodSource("invalidAccessTokens")
    void rejectsMissingUsableAccessToken(Object value) throws Exception {
        var response = new HashMap<String, Object>(); response.put("access_token", value);
        response.put("refresh_token", "synthetic-refresh"); response.put("expires_in", 3600);
        var client = client(new ObjectMapper().writeValueAsString(response));
        assertThrows(OAuthTokenExchangeException.class, () -> client.exchangeCodeForTokens("synthetic-code"));
    }

    @Test
    void rejectsAbsentAccessToken() {
        assertThrows(OAuthTokenExchangeException.class, () -> client("{}").exchangeCodeForTokens("synthetic-code"));
    }

    @Test
    void rejectsEmptyResponse() {
        assertThrows(OAuthTokenExchangeException.class, () -> client("").exchangeCodeForTokens("synthetic-code"));
    }

    @Test
    void validAccessAndRefreshTokensRemainOpaqueAndExpiryIsCalculated() {
        Instant before = Instant.now();
        var bundle = client("{\"access_token\":\"synthetic-access+/=\",\"refresh_token\":\"synthetic-refresh+/=\",\"expires_in\":3600}")
                .exchangeCodeForTokens("synthetic-code");
        assertEquals("synthetic-access+/=", bundle.accessToken());
        assertEquals("synthetic-refresh+/=", bundle.refreshToken());
        assertFalse(bundle.expiresAt().isBefore(before.plusSeconds(3600)));
        assertFalse(bundle.expiresAt().isAfter(Instant.now().plusSeconds(3600)));
    }

    @Test
    void validResponseWithoutExpiryKeepsUnknownExpiry() {
        var bundle = client("{\"access_token\":\"synthetic-access\",\"refresh_token\":\"synthetic-refresh\"}")
                .exchangeCodeForTokens("synthetic-code");
        assertEquals("synthetic-access", bundle.accessToken()); assertNull(bundle.expiresAt());
    }

    private MicrosoftCalendarClient client(String body) {
        var properties = new CalendarProperties();
        properties.getMicrosoft().setClientId("synthetic-client");
        properties.getMicrosoft().setClientSecret("synthetic-secret");
        properties.getMicrosoft().setRedirectUri("https://api.example.test/callback");
        var client = new MicrosoftCalendarClient(properties);
        ReflectionTestUtils.setField(client, "web", WebClient.builder().exchangeFunction(request ->
                Mono.just(ClientResponse.create(HttpStatus.OK).header("Content-Type", "application/json")
                        .body(body).build())).build());
        return client;
    }
}
