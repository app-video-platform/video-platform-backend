package com.myproject.video.video_platform.service.product;

import com.myproject.video.video_platform.common.enums.s3folders.S3UploadFolder;
import com.myproject.video.video_platform.common.enums.products.ProductType;
import com.myproject.video.video_platform.dto.s3_files.ConfirmUploadRequestDto;
import com.myproject.video.video_platform.dto.s3_files.FileS3UploadResponseDto;
import com.myproject.video.video_platform.dto.s3_files.PresignedUrlResponseDto;
import com.myproject.video.video_platform.entity.products.Product;
import com.myproject.video.video_platform.entity.products.download.FileDownloadProduct;
import com.myproject.video.video_platform.entity.products.download.SectionDownloadProduct;
import com.myproject.video.video_platform.exception.product.ResourceNotFoundException;
import com.myproject.video.video_platform.exception.product.UnsupportedProductOperationException;
import com.myproject.video.video_platform.repository.products.ProductRepository;
import com.myproject.video.video_platform.repository.products.download.DownloadProductRepository;
import com.myproject.video.video_platform.repository.products.download.FileDownloadProductRepository;
import com.myproject.video.video_platform.repository.products.download.SectionDownloadProductRepository;
import com.myproject.video.video_platform.service.digitalocean.SpacesS3Service;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Transactional;
import com.myproject.video.video_platform.repository.products.download.DownloadUploadReceiptRepository;
import com.myproject.video.video_platform.entity.products.download.DownloadUploadReceipt;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.core.exception.SdkException;
import org.springframework.security.access.AccessDeniedException;
import java.time.Instant;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class FilesService {

    @Value("${digitalocean.spaces.cdnEndpointUrl}")
    private String cdnEndpointUrl;

    @Value("${digitalocean.spaces.bucket-media}")
    private String s3mediaBucket;

    private final SpacesS3Service spacesS3Service;
    private final DownloadUploadReceiptRepository uploadReceipts;
    private final SectionDownloadProductRepository sectionRepository;
    private final DownloadProductRepository downloadProductRepository;
    private final FileDownloadProductRepository fileRepository;
    private final ProductRepository productRepository;
    private final ProductAuthorizationService productAuthorizationService;
    private final ProductContentDeletionGuard contentDeletionGuard;


    /**
     * Build key, check ownership, sign URL, return all info.
     */
    @Transactional
    public PresignedUrlResponseDto generateLegacyPresignedUrl(
            String sectionIdStr,
            String folderTypeStr,
            String filename,
            Duration expiration
    ) {
        SectionDownloadProduct section = authorizeSectionUpload(sectionIdStr);
        S3UploadFolder folder  = S3UploadFolder.fromString(folderTypeStr);
        UUID fileId = UUID.randomUUID();

        String key = buildKey(section, folder, filename, fileId);
        String presigned = spacesS3Service.generatePresignedUrlForPut(key, expiration);
        String fileUrl   = cdnEndpointUrl + "/" + s3mediaBucket + "/" + key;

        PresignedUrlResponseDto dto = new PresignedUrlResponseDto();
        dto.setFileId(fileId.toString());
        dto.setPresignedUrl(presigned);
        dto.setKey(key);
        dto.setFileUrl(fileUrl);
        var receipt = new DownloadUploadReceipt();
        receipt.setId(fileId);
        receipt.setObjectKey(key);
        receipt.setOwnerId(section.getDownloadProduct().getUser().getUserId());
        receipt.setProductId(section.getDownloadProduct().getId());
        receipt.setSectionId(section.getId());
        receipt.setFileName(filename);
        receipt.setExpiresAt(Instant.now().plus(expiration));
        uploadReceipts.save(receipt);
        return dto;
    }

    @Transactional
    public PresignedUrlResponseDto generatePresignedUrl(
            String productIdStr,
            String sectionIdStr,
            String filename,
            Duration expiration
    ) {
        SectionDownloadProduct section = authorizeSectionUpload(productIdStr, sectionIdStr);
        UUID fileId = UUID.randomUUID();

        String key = buildKey(section, S3UploadFolder.DOWNLOAD_SECTION_FILES, filename, fileId);
        String presigned = spacesS3Service.generatePresignedUrlForPut(key, expiration);
        String fileUrl = cdnEndpointUrl + "/" + s3mediaBucket + "/" + key;

        PresignedUrlResponseDto dto = new PresignedUrlResponseDto();
        dto.setFileId(fileId.toString());
        dto.setPresignedUrl(presigned);
        dto.setKey(key);
        dto.setFileUrl(fileUrl);
        var receipt = new DownloadUploadReceipt();
        receipt.setId(fileId);
        receipt.setObjectKey(key);
        receipt.setOwnerId(section.getDownloadProduct().getUser().getUserId());
        receipt.setProductId(section.getDownloadProduct().getId());
        receipt.setSectionId(section.getId());
        receipt.setFileName(filename);
        receipt.setExpiresAt(Instant.now().plus(expiration));
        uploadReceipts.save(receipt);
        return dto;
    }

    /** throws if the current user isn’t owner of that section */
    private SectionDownloadProduct authorizeSectionUpload(String sectionIdStr) {
        UUID sectionId = UUID.fromString(sectionIdStr);

        SectionDownloadProduct section = sectionRepository.findById(sectionId)
                .orElseThrow(() -> new ResourceNotFoundException("Section not found: " + sectionId));

        productAuthorizationService.requireOwnerOrAdmin(section.getDownloadProduct());
        return section;
    }

    private SectionDownloadProduct authorizeSectionUpload(String productIdStr, String sectionIdStr) {
        Product product = productRepository.findById(UUID.fromString(productIdStr))
                .orElseThrow(() -> new ResourceNotFoundException("Product not found: " + productIdStr));

        if (product.getType() != ProductType.DOWNLOAD) {
            throw new UnsupportedProductOperationException("File uploads are only supported for DOWNLOAD products.");
        }

        productAuthorizationService.requireOwnerOrAdmin(product);

        SectionDownloadProduct section = sectionRepository.findById(UUID.fromString(sectionIdStr))
                .orElseThrow(() -> new ResourceNotFoundException("Section not found: " + sectionIdStr));

        if (!section.getDownloadProduct().getId().equals(product.getId())) {
            throw new ResourceNotFoundException(
                    "Section not found for download product " + productIdStr + ": " + sectionIdStr
            );
        }

        return section;
    }

    /** place to construct S3 path for ANY upload type */
    private String buildKey(SectionDownloadProduct section,
                            S3UploadFolder folder,
                            String filename, UUID fileId) {

        String userId     = section.getDownloadProduct().getUser().getUserId().toString();
        String sectionId  = section.getId().toString();
        if (filename == null || filename.isBlank() || filename.length() > 255
                || filename.contains("/") || filename.contains("\\") || filename.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid upload filename");
        }
        String safeName   = filename.replaceAll("\\s+", "_");
        return String.join("/",
                "users-content",
                userId,
                folder.getFolderName(),
                sectionId,
                fileId + "_" + safeName
        );
    }

    @Transactional
    public FileS3UploadResponseDto confirmUpload(ConfirmUploadRequestDto dto) {
        SectionDownloadProduct section = authorizeSectionUpload(dto.getSectionId());

        return confirmAuthorized(section, dto);
    }

    @Transactional
    public FileS3UploadResponseDto confirmUpload(String productIdStr, String sectionIdStr, ConfirmUploadRequestDto dto) {
        SectionDownloadProduct section = authorizeSectionUpload(productIdStr, sectionIdStr);
        if (dto.getSectionId() != null && !sectionIdStr.equals(dto.getSectionId())) {
            throw new IllegalArgumentException("Upload section does not match request path");
        }
        return confirmAuthorized(section, dto);
    }

    private FileS3UploadResponseDto confirmAuthorized(SectionDownloadProduct section, ConfirmUploadRequestDto dto) {
        DownloadObjectKeyScope.requireMatchingSection(dto.getKey(), section);
        var receipt = uploadReceipts.findByObjectKey(dto.getKey())
                .orElseThrow(() -> new IllegalArgumentException("Upload was not issued by this server"));
        if (!receipt.getOwnerId().equals(section.getDownloadProduct().getUser().getUserId())
                || !receipt.getProductId().equals(section.getDownloadProduct().getId())
                || !receipt.getSectionId().equals(section.getId())
                || !receipt.getFileName().equals(dto.getFileName())) {
            throw new AccessDeniedException("Upload receipt does not match this file");
        }
        String requestedType = normalizeContentType(dto.getFileType());
        if (dto.getFileSize() == null || dto.getFileSize() < 0) {
            throw new IllegalArgumentException("Invalid upload metadata");
        }
        String url = cdnEndpointUrl + "/" + s3mediaBucket + "/" + receipt.getObjectKey();
        if (dto.getFileUrl() != null && !url.equals(dto.getFileUrl())) {
            throw new IllegalArgumentException("Upload URL does not match server-issued URL");
        }
        if (receipt.getConfirmedFileId() != null) {
            FileDownloadProduct previous = fileRepository.findById(receipt.getConfirmedFileId())
                    .orElseThrow(() -> new ResourceNotFoundException("Confirmed file no longer exists"));
            if (previous.getSize() != dto.getFileSize() || !previous.getFileType().equals(requestedType)) {
                throw new IllegalArgumentException("Confirmed upload metadata cannot be changed");
            }
            return uploadResponse(previous, url);
        }
        if (!receipt.getExpiresAt().isAfter(Instant.now())) {
            throw new IllegalArgumentException("Upload receipt expired; request a new upload URL");
        }
        HeadObjectResponse metadata;
        try {
            metadata = spacesS3Service.head(receipt.getObjectKey());
        } catch (SdkException ex) {
            throw new IllegalArgumentException("Uploaded object could not be verified; retry after upload completes");
        }
        if (metadata == null || metadata.contentLength() == null || !metadata.contentLength().equals(dto.getFileSize())
                || !normalizeContentType(metadata.contentType()).equals(requestedType)) {
            throw new IllegalArgumentException("Uploaded object does not match confirmation metadata");
        }
        FileDownloadProduct fileEntity = new FileDownloadProduct();
        fileEntity.setFileName(receipt.getFileName());
        fileEntity.setUserId(receipt.getOwnerId());
        fileEntity.setSection(section);
        fileEntity.setSize(metadata.contentLength());
        fileEntity.setPath(receipt.getObjectKey());
        fileEntity.setFileType(normalizeContentType(metadata.contentType()));
        fileEntity.setUploadedAt(LocalDateTime.now());
        fileEntity.setDownloadCount(0);
        fileEntity = fileRepository.save(fileEntity);
        receipt.setConfirmedFileId(fileEntity.getId());
        uploadReceipts.save(receipt);
        section.getDownloadProduct().setUpdatedAt(LocalDateTime.now());
        downloadProductRepository.save(section.getDownloadProduct());
        return uploadResponse(fileEntity, url);
    }

    private String normalizeContentType(String value) {
        // Browsers legitimately report no MIME type for unknown file extensions.
        String type = value == null || value.isBlank() ? "application/octet-stream"
                : value.split(";", 2)[0].trim().toLowerCase(java.util.Locale.ROOT);
        if (!type.matches("[A-Za-z0-9!#$&^_.+\\-]+/[A-Za-z0-9!#$&^_.+\\-]+")) {
            throw new IllegalArgumentException("Invalid upload MIME type");
        }
        return type;
    }

    private FileS3UploadResponseDto uploadResponse(FileDownloadProduct file, String url) {
        FileS3UploadResponseDto response = new FileS3UploadResponseDto();
        response.setFileId(file.getId().toString());
        response.setFileName(file.getFileName());
        response.setUrl(url);
        return response;
    }

    @Transactional
    public void deleteFile(String productIdStr, String sectionIdStr, String fileIdStr) {
        SectionDownloadProduct section = authorizeSectionUpload(productIdStr, sectionIdStr);

        FileDownloadProduct file = fileRepository.findById(UUID.fromString(fileIdStr))
                .orElseThrow(() -> new ResourceNotFoundException("File not found: " + fileIdStr));

        if (!file.getSection().getId().equals(section.getId())) {
            throw new ResourceNotFoundException(
                    "File not found for section " + sectionIdStr + ": " + fileIdStr
            );
        }

        contentDeletionGuard.requireContentRemains(section.getDownloadProduct(), file.getId(), ProductContentDeletionGuard.Removal.FILE);
        section.getFiles().removeIf(existing -> file.getId().equals(existing.getId()));
        fileRepository.delete(file);
        section.getDownloadProduct().setUpdatedAt(LocalDateTime.now());
        downloadProductRepository.save(section.getDownloadProduct());
    }
}
