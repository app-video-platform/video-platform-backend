package com.myproject.video.video_platform.repository.products.download;

import com.myproject.video.video_platform.entity.products.download.DownloadUploadReceipt;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import java.util.Optional;
import java.util.UUID;

public interface DownloadUploadReceiptRepository extends JpaRepository<DownloadUploadReceipt, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<DownloadUploadReceipt> findByObjectKey(String objectKey);
}
