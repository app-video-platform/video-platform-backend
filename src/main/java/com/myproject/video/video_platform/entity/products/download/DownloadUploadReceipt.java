package com.myproject.video.video_platform.entity.products.download;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "download_upload_receipts")
@Getter
@Setter
public class DownloadUploadReceipt {
    @Id private UUID id;
    @Column(nullable = false, unique = true, length = 1024) private String objectKey;
    @Column(nullable = false) private UUID ownerId;
    @Column(nullable = false) private UUID productId;
    @Column(nullable = false) private UUID sectionId;
    @Column(nullable = false) private String fileName;
    @Column(nullable = false) private Instant expiresAt;
    private UUID confirmedFileId;
}
