package com.rajesh.emailsystem.controller;

import com.rajesh.emailsystem.dto.ResumeInfoResponse;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.security.CurrentUserService;
import com.rajesh.emailsystem.service.ResumeStorageService;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@RestController
@RequestMapping("/api/resume")
public class ResumeController {

    private final ResumeStorageService resumeStorageService;
    private final CurrentUserService currentUserService;

    public ResumeController(ResumeStorageService resumeStorageService, CurrentUserService currentUserService) {
        this.resumeStorageService = resumeStorageService;
        this.currentUserService = currentUserService;
    }

    @GetMapping
    public ResumeInfoResponse getResumeInfo() {
        AppUser user = currentUserService.requireCurrentUser();
        return resumeStorageService.getResumeInfo(user.getId());
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ResumeInfoResponse> uploadResume(@RequestParam("file") MultipartFile file) throws IOException {
        AppUser user = currentUserService.requireCurrentUser();
        return ResponseEntity.ok(resumeStorageService.storeResume(user.getId(), file));
    }

    @GetMapping("/download")
    public ResponseEntity<FileSystemResource> downloadResume() {
        AppUser user = currentUserService.requireCurrentUser();
        return resumeStorageService.getResumeResource(user.getId())
                .map(res -> {
                    String rawName = res.getFilename() != null ? res.getFilename() : "resume.pdf";
                    String safeName = rawName.replaceAll("[\\r\\n\"\\\\]", "_");
                    String lower = safeName.toLowerCase(java.util.Locale.ROOT);
                    MediaType mediaType = MediaType.APPLICATION_PDF;
                    if (lower.endsWith(".docx")) {
                        mediaType = MediaType.parseMediaType(
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
                    } else if (lower.endsWith(".doc")) {
                        mediaType = MediaType.parseMediaType("application/msword");
                    }
                    return ResponseEntity.ok()
                            .header(HttpHeaders.CONTENT_DISPOSITION,
                                    "attachment; filename=\"" + safeName + "\"")
                            .contentType(mediaType)
                            .body(res);
                })
                .orElse(ResponseEntity.notFound().build());
    }
}
