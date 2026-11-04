package com.myproject.video.video_platform.service.product;

import com.myproject.video.video_platform.common.enums.s3folders.S3UploadFolder;
import com.myproject.video.video_platform.entity.products.download.SectionDownloadProduct;
import org.springframework.security.access.AccessDeniedException;
import java.util.Arrays;
import java.util.UUID;

public final class DownloadObjectKeyScope {
    private DownloadObjectKeyScope() {}

    public static void requireMatchingSection(String key, SectionDownloadProduct section) {
        String[] parts = key == null ? new String[0] : key.split("/", -1);
        if (parts.length != 5 || !"users-content".equals(parts[0])
                || !section.getDownloadProduct().getUser().getUserId().toString().equals(parts[1])
                || !section.getId().toString().equals(parts[3])
                || Arrays.stream(S3UploadFolder.values()).noneMatch(folder -> folder.getFolderName().equals(parts[2]))) {
            throw new AccessDeniedException("File object does not belong to this section");
        }
        try {
            if (parts[4].length() < 38 || parts[4].charAt(36) != '_') throw new IllegalArgumentException();
            UUID.fromString(parts[4].substring(0, 36));
        } catch (IllegalArgumentException ex) {
            throw new AccessDeniedException("Invalid file object key");
        }
    }
}
