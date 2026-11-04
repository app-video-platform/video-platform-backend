package com.myproject.video.video_platform.support;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.reactive.MockClientHttpRequest;
import org.springframework.mock.http.client.reactive.MockClientHttpResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Runs the real WebClient request writers without a network connection. */
public final class OAuthFormCapture {
    private OAuthFormCapture() {}

    public record Form(HttpMethod method, URI uri, MediaType contentType, Map<String, List<String>> fields) {}

    public static WebClient transport(String responseBody, Consumer<Form> capture) {
        return WebClient.builder().clientConnector((method, uri, write) -> {
            var request = new MockClientHttpRequest(method, uri);
            return write.apply(request).then(Mono.defer(request::getBodyAsString)).map(body -> {
                capture.accept(new Form(method, uri, request.getHeaders().getContentType(), decode(body)));
                var response = new MockClientHttpResponse(200);
                response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                response.setBody(responseBody);
                return response;
            });
        }).build();
    }

    private static Map<String, List<String>> decode(String body) {
        Map<String, List<String>> fields = new LinkedHashMap<>();
        for (String part : body.split("&")) {
            String[] pair = part.split("=", 2);
            String key = URLDecoder.decode(pair[0], StandardCharsets.UTF_8);
            String value = pair.length == 2 ? URLDecoder.decode(pair[1], StandardCharsets.UTF_8) : "";
            fields.computeIfAbsent(key, unused -> new ArrayList<>()).add(value);
        }
        return fields;
    }
}
