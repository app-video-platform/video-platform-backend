package com.myproject.video.video_platform.service.digitalocean;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.io.ByteArrayInputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises SDK HTTP serialization against a loopback receiver, not live Spaces permissions. */
class SpacesS3HttpIntegrationTest {
    record Received(String path, String acl, String contentType) {}

    @Test
    void sdkSendsPublicAclOnlyForPresentationUpload() throws Exception {
        List<Received> received = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            received.add(new Received(exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("x-amz-acl"),
                    exchange.getRequestHeaders().getFirst("Content-Type")));
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        SpacesS3Service service = new SpacesS3Service();
        ReflectionTestUtils.setField(service, "accessKey", "synthetic-access");
        ReflectionTestUtils.setField(service, "secretKey", "synthetic-secret");
        ReflectionTestUtils.setField(service, "endpoint", "http://127.0.0.1:" + server.getAddress().getPort());
        ReflectionTestUtils.setField(service, "region", "us-east-1");
        ReflectionTestUtils.setField(service, "bucketMedia", "synthetic-media");
        try {
            service.init();
            String publicKey = "products/" + UUID.randomUUID() + "/" + UUID.randomUUID()
                    + "/thumbnail/" + UUID.randomUUID() + ".png";
            service.uploadPublicProductMedia(publicKey, new ByteArrayInputStream(new byte[]{1, 2, 3}), 3, "image/png");
            String protectedKey = "users-content/" + UUID.randomUUID() + "/files/" + UUID.randomUUID()
                    + "/" + UUID.randomUUID() + "_notes.txt";
            String privatePut = service.generatePresignedUrlForPut(protectedKey, Duration.ofMinutes(1));
            var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(privatePut))
                    .timeout(Duration.ofSeconds(10)).header("Content-Type", "text/plain")
                    .PUT(HttpRequest.BodyPublishers.ofString("synthetic notes")).build(), HttpResponse.BodyHandlers.discarding());
            assertEquals(200, response.statusCode());
            assertEquals(2, received.size());
            assertTrue(received.get(0).path().endsWith("/" + publicKey));
            assertEquals("public-read", received.get(0).acl());
            assertEquals("image/png", received.get(0).contentType());
            assertTrue(received.get(1).path().endsWith("/" + protectedKey));
            assertNull(received.get(1).acl());
        } finally {
            server.stop(0);
            for (String field : List.of("s3Client", "s3Presigner")) {
                var resource = ReflectionTestUtils.getField(service, field);
                if (resource instanceof AutoCloseable closeable) closeable.close();
            }
        }
    }
}
