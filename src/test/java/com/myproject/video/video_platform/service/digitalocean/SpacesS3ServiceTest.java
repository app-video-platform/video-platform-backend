package com.myproject.video.video_platform.service.digitalocean;

import com.myproject.video.video_platform.entity.products.ProductMedia;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.ObjectCannedACL;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import org.mockito.ArgumentCaptor;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SpacesS3ServiceTest {
    private final S3Client client = mock(S3Client.class);
    private final SpacesS3Service service = new SpacesS3Service();

    private void configure() {
        ReflectionTestUtils.setField(service, "s3Client", client);
        ReflectionTestUtils.setField(service, "bucketMedia", "synthetic-media");
    }

    @ParameterizedTest
    @EnumSource(ProductMedia.Kind.class)
    void presentationUploadsArePublicReadAndPreserveContent(ProductMedia.Kind kind) throws Exception {
        configure();
        String extension = kind == ProductMedia.Kind.PROMO_VIDEO ? "mp4" : "png";
        String mime = kind == ProductMedia.Kind.PROMO_VIDEO ? "video/mp4" : "image/png";
        String key = "products/" + UUID.randomUUID() + "/" + UUID.randomUUID() + "/"
                + kind.name().toLowerCase(Locale.ROOT) + "/" + UUID.randomUUID() + "." + extension;
        byte[] bytes = {1, 2, 3, 4};
        service.uploadPublicProductMedia(key, new ByteArrayInputStream(bytes), bytes.length, mime);
        var request = ArgumentCaptor.forClass(PutObjectRequest.class);
        var body = ArgumentCaptor.forClass(RequestBody.class);
        verify(client).putObject(request.capture(), body.capture());
        assertEquals(ObjectCannedACL.PUBLIC_READ, request.getValue().acl());
        assertEquals("synthetic-media", request.getValue().bucket());
        assertEquals(key, request.getValue().key());
        assertEquals(mime, request.getValue().contentType());
        assertEquals(bytes.length, body.getValue().optionalContentLength().orElseThrow());
        try (var stream = body.getValue().contentStreamProvider().newStream()) {
            assertArrayEquals(bytes, stream.readAllBytes());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"users-content/owner/files/section/notes.txt", "private/notes.pdf",
            "products/../../users-content/notes.txt", "products/owner/product/thumbnail/image.png", ""})
    void publicUploadRejectsProtectedOrNoncanonicalKeysBeforeCallingStorage(String key) {
        configure();
        assertThrows(IllegalArgumentException.class, () -> service.uploadPublicProductMedia(key,
                new ByteArrayInputStream(new byte[]{1}), 1, "image/png"));
        verifyNoInteractions(client);
    }

    @Test
    void protectedDownloadPresigningNeverRequestsPublicRead() {
        configure();
        try (var presigner = S3Presigner.builder().region(Region.US_EAST_1)
                .endpointOverride(URI.create("https://storage.example.test"))
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("synthetic", "synthetic")))
                .build()) {
            ReflectionTestUtils.setField(service, "s3Presigner", presigner);
            String key = "users-content/" + UUID.randomUUID() + "/files/" + UUID.randomUUID() + "/notes.txt";
            String put = service.generatePresignedUrlForPut(key, Duration.ofMinutes(5));
            String get = service.generatePresignedUrlForGet(key, Duration.ofMinutes(5));
            assertFalse(put.contains("public-read"));
            assertFalse(put.toLowerCase(Locale.ROOT).contains("x-amz-acl"));
            assertFalse(get.contains("public-read"));
            verifyNoInteractions(client);
        }
    }
}
