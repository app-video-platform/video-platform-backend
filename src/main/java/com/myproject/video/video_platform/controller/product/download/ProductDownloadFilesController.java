package com.myproject.video.video_platform.controller.product.download;

import com.myproject.video.video_platform.dto.s3_files.ConfirmUploadRequestDto;
import com.myproject.video.video_platform.dto.s3_files.FileS3UploadResponseDto;
import com.myproject.video.video_platform.dto.s3_files.PresignedUrlResponseDto;
import com.myproject.video.video_platform.service.product.FilesService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/products/{productId}/sections/{sectionId}/files")
@PreAuthorize("hasAnyRole('CREATOR','ADMIN')")
@Tag(name = "Download Files", description = "Canonical nested endpoints for downloadable section files.")
public class ProductDownloadFilesController {

    private final FilesService filesService;

    @GetMapping("/presigned-url")
    public ResponseEntity<PresignedUrlResponseDto> getPresignedUrl(
            @PathVariable("productId") String productId,
            @PathVariable("sectionId") String sectionId,
            @RequestParam("filename") String filename
    ) {
        PresignedUrlResponseDto response = filesService.generatePresignedUrl(
                productId,
                sectionId,
                filename,
                Duration.ofMinutes(5)
        );
        return ResponseEntity.ok(response);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Confirm a server-issued Download upload", description = "Requires an unexpired upload receipt for this owner, Product, section and filename, and matching object size/MIME metadata verified in Spaces. Successful retries return the same file. Unissued, foreign, expired and missing uploads are rejected.")
    @PostMapping("/confirm-upload")
    public ResponseEntity<FileS3UploadResponseDto> confirmUpload(
            @PathVariable("productId") String productId,
            @PathVariable("sectionId") String sectionId,
            @RequestBody ConfirmUploadRequestDto request
    ) {
        FileS3UploadResponseDto response = filesService.confirmUpload(productId, sectionId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @io.swagger.v3.oas.annotations.Operation(summary = "Remove authoring content", description = "Published Courses must retain a section and a lesson; Published Downloads must retain a confirmed file. Hide the Product before removing its final required content.")
    @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422", description = "Removal would leave a Published Product without required content; response contains field-keyed errors")
    @DeleteMapping("/{fileId}")
    public ResponseEntity<Void> deleteFile(
            @PathVariable("productId") String productId,
            @PathVariable("sectionId") String sectionId,
            @PathVariable("fileId") String fileId
    ) {
        filesService.deleteFile(productId, sectionId, fileId);
        return ResponseEntity.noContent().build();
    }
}
