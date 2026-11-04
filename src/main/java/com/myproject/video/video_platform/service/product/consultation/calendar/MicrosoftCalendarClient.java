package com.myproject.video.video_platform.service.product.consultation.calendar;

import com.myproject.video.video_platform.service.security.calendar.CalendarProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.core.codec.DecodingException;
import com.myproject.video.video_platform.exception.auth.OAuthTokenExchangeException;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.HashMap;

@Component
@RequiredArgsConstructor
public class MicrosoftCalendarClient implements CalendarProviderClient {

    private static final String SCOPES = "offline_access Calendars.Read Calendars.ReadWrite";

    private final CalendarProperties props;
    private final WebClient web = WebClient.builder().build();

    @Override
    public String buildAuthorizationUrl(String state, String loginHint) {
        Map<String, String> values = new HashMap<>();
        values.put("clientId", props.getMicrosoft().getClientId());
        values.put("redirectUri", props.getMicrosoft().getRedirectUri());
        values.put("scope", SCOPES);
        values.put("state", state);
        UriComponentsBuilder b = UriComponentsBuilder
                .fromUriString("https://login.microsoftonline.com/" + props.getMicrosoft().getTenant() + "/oauth2/v2.0/authorize")
                .queryParam("client_id", "{clientId}")
                .queryParam("redirect_uri", "{redirectUri}")
                .queryParam("response_type", "code")
                .queryParam("response_mode", "query")
                .queryParam("scope", "{scope}")
                .queryParam("state", "{state}");
        if (loginHint != null && !loginHint.isBlank()) {
            b.queryParam("login_hint", "{loginHint}");
            values.put("loginHint", loginHint);
        }
        // Encode opaque values strictly so '+' and query delimiters cannot change them.
        return b.encode().buildAndExpand(values).toUriString();
    }

    @Override
    public TokenBundle exchangeCodeForTokens(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("client_id", props.getMicrosoft().getClientId());
        form.add("scope", SCOPES);
        form.add("code", code);
        form.add("redirect_uri", props.getMicrosoft().getRedirectUri());
        form.add("grant_type", "authorization_code");
        form.add("client_secret", props.getMicrosoft().getClientSecret());

        Map<?, ?> tokenResp = web.post()
                .uri(URI.create("https://login.microsoftonline.com/" + props.getMicrosoft().getTenant() + "/oauth2/v2.0/token"))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData(form))
                .retrieve()
                .bodyToMono(Map.class)
                .onErrorMap(DecodingException.class, failure ->
                        new OAuthTokenExchangeException("Microsoft token exchange returned an invalid token response"))
                .block();

        if (tokenResp == null || !(tokenResp.get("access_token") instanceof String accessToken)
                || accessToken.isBlank()) {
            throw new OAuthTokenExchangeException("Microsoft token exchange returned no usable access_token");
        }
        String refreshToken = (String) tokenResp.get("refresh_token");
        Integer expiresIn = (Integer) tokenResp.get("expires_in");
        Instant expiresAt = expiresIn != null ? Instant.now().plusSeconds(expiresIn) : null;

        return new TokenBundle(accessToken, refreshToken, expiresAt);
    }

    @Override
    public String getAccountEmail(String accessToken) {
        // TODO: call Microsoft Graph /me to fetch mail/UPN.
        return null;
    }
}
