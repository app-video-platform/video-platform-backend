package com.myproject.video.video_platform.qa;

import com.myproject.video.video_platform.service.product.consultation.calendar.GoogleCalendarClient;
import com.myproject.video.video_platform.service.product.consultation.calendar.MicrosoftCalendarClient;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.URI;

/** Keeps real provider parsers and form writers while confining token transport to the local fixture. */
final class CalendarProviderTransport implements BeanPostProcessor {
    private final String origin;

    CalendarProviderTransport(String origin) {
        if (!origin.matches("http://127\\.0\\.0\\.1:[0-9]+")) {
            throw new IllegalArgumentException("Calendar fixture transport requires loopback");
        }
        this.origin = origin;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String name) {
        String provider;
        String expectedHost;
        if (bean instanceof GoogleCalendarClient) {
            provider = "google";
            expectedHost = "oauth2.googleapis.com";
        } else if (bean instanceof MicrosoftCalendarClient) {
            provider = "microsoft";
            expectedHost = "login.microsoftonline.com";
        } else {
            return bean;
        }
        WebClient original = (WebClient) ReflectionTestUtils.getField(bean, "web");
        if (original == null) throw new IllegalStateException("Calendar provider has no HTTP transport");
        WebClient controlled = original.mutate().filter((request, next) -> {
            if (!"https".equals(request.url().getScheme()) || !expectedHost.equals(request.url().getHost())) {
                return Mono.error(new IllegalStateException("Unexpected Calendar provider transport destination"));
            }
            return next.exchange(ClientRequest.from(request)
                    .url(URI.create(origin + "/tokens/" + provider)).build());
        }).build();
        ReflectionTestUtils.setField(bean, "web", controlled);
        return bean;
    }
}
