package com.myproject.video.video_platform.service.digitalocean;

import jakarta.annotation.PostConstruct;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.ObjectCannedACL;
import java.util.regex.Pattern;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.time.Duration;
import java.io.InputStream;

@Service
@Slf4j
public class SpacesS3Service {
    private static final String UUID_SEGMENT = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final Pattern PUBLIC_MEDIA_KEY = Pattern.compile("products/" + UUID_SEGMENT + "/" + UUID_SEGMENT
            + "/(?:thumbnail|gallery_image|promo_video)/" + UUID_SEGMENT + "\\.(?:jpg|png|webp|gif|mp4|webm)");
    @Value("${digitalocean.spaces.accessKey}")
    private String accessKey;

    @Value("${digitalocean.spaces.secretKey}")
    private String secretKey;

    @Value("${digitalocean.spaces.originEndpointUrl}")
    private String endpoint;

    @Value("${digitalocean.spaces.region}")
    private String region;

    @Value("${digitalocean.spaces.bucket-media}")
    private String bucketMedia;

    private S3Presigner s3Presigner;
    private S3Client s3Client;

    @PostConstruct
    public void init() {
        AwsBasicCredentials credentials = AwsBasicCredentials.create(accessKey, secretKey);


        this.s3Presigner = S3Presigner.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .build();
        this.s3Client = S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(region))
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .build();
    }

    /**
     * Generates a pre-signed PUT URL (origin endpoint).
     */
    public String generatePresignedUrlForPut(String key, Duration expiration) {
        PutObjectRequest putReq = PutObjectRequest.builder()
                .bucket(bucketMedia)
                .key(key)
                .build();

        PutObjectPresignRequest presignReq = PutObjectPresignRequest.builder()
                .putObjectRequest(putReq)
                .signatureDuration(expiration)
                .build();

        PresignedPutObjectRequest presigned = s3Presigner.presignPutObject(presignReq);
        return presigned.url().toString();
    }

    public String generatePresignedUrlForGet(String key, Duration expiration) {
        GetObjectRequest getRequest = GetObjectRequest.builder()
                .bucket(bucketMedia)
                .key(key)
                .build();
        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .getObjectRequest(getRequest)
                .signatureDuration(expiration)
                .build();
        PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignRequest);
        return presigned.url().toString();
    }

    public HeadObjectResponse head(String key) {
        return s3Client.headObject(HeadObjectRequest.builder()
                .bucket(bucketMedia).key(key).build());
    }

    /** Public presentation assets only; protected Downloads use private presigned uploads. */
    public void uploadPublicProductMedia(String key, InputStream stream, long contentLength, String contentType) {
        if (key == null || !PUBLIC_MEDIA_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Public uploads require a canonical Product presentation key");
        }
        PutObjectRequest request = PutObjectRequest.builder()
                .bucket(bucketMedia).key(key).contentType(contentType).acl(ObjectCannedACL.PUBLIC_READ).build();
        s3Client.putObject(request, RequestBody.fromInputStream(stream, contentLength));
    }

    public void delete(String key) {
        s3Client.deleteObject(DeleteObjectRequest.builder().bucket(bucketMedia).key(key).build());
    }
}
