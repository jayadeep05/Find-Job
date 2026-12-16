package com.rajesh.emailsystem.service;

import com.rajesh.emailsystem.dto.ResumeInfoResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.*;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;

@Service
public class ResumeStorageService {

    private final Path uploadDir;
    private final Path defaultResumePath;

    public ResumeStorageService(
            @Value("${app.storage.resume-dir:./uploads}") String resumeDir,
            @Value("${app.storage.default-resume-path:}") String defaultResumePath) {
        this.uploadDir = Paths.get(resumeDir).toAbsolutePath().normalize();
        this.defaultResumePath = (defaultResumePath != null && !defaultResumePath.isBlank())
                ? Paths.get(defaultResumePath).toAbsolutePath().normalize()
                : null;
    }

    public void initDefaultResumeIfMissing() {
        try {
            Files.createDirectories(uploadDir);
            if (defaultResumePath != null
                    && findActiveResumeFile(1L).isEmpty()
                    && Files.exists(defaultResumePath)
                    && Files.isRegularFile(defaultResumePath)) {
                Path target = uploadDir.resolve(defaultResumePath.getFileName().toString());
                Files.copy(defaultResumePath, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
        }
    }

    public ResumeInfoResponse storeResume(Long userId, MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Please choose a non-empty resume file.");
        }
        String original = StringUtils.cleanPath(
                file.getOriginalFilename() != null ? file.getOriginalFilename() : "resume.pdf");
        String fileName = Paths.get(original).getFileName().toString();
        if (fileName.isBlank()) {
            fileName = "resume.pdf";
        }
        String lowerName = fileName.toLowerCase(java.util.Locale.ROOT);
        if (!lowerName.endsWith(".pdf") && !lowerName.endsWith(".doc") && !lowerName.endsWith(".docx")) {
            throw new IllegalArgumentException("Only .pdf, .doc, or .docx resume files are allowed.");
        }

        Path userDir = resolveUserDir(userId);
        Files.createDirectories(userDir);
        try (Stream<Path> existing = Files.list(userDir)) {
            existing.filter(Files::isRegularFile).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        }

        Path target = userDir.resolve(fileName).normalize();
        Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);

        return new ResumeInfoResponse(
                true,
                fileName,
                Files.size(target),
                target.toString()
        );
    }

    public ResumeInfoResponse getResumeInfo(Long userId) {
        Optional<Path> active = findActiveResumeFile(userId);
        if (active.isEmpty()) {
            return new ResumeInfoResponse(false, null, 0L, null);
        }
        Path p = active.get();
        try {
            return new ResumeInfoResponse(true, p.getFileName().toString(), Files.size(p), p.toString());
        } catch (IOException e) {
            return new ResumeInfoResponse(false, null, 0L, null);
        }
    }

    public Optional<FileSystemResource> getResumeResource(Long userId) {
        return findActiveResumeFile(userId).map(FileSystemResource::new);
    }

    public void deleteUserResumeFolder(Long userId) {
        if (userId == null || userId == 1L) return;
        Path userDir = resolveUserDir(userId);
        if (!Files.exists(userDir)) return;
        try (Stream<Path> walk = Files.walk(userDir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    private Path resolveUserDir(Long userId) {
        if (userId == null || userId == 1L) {
            return uploadDir;
        }
        return uploadDir.resolve("user-" + userId).normalize();
    }

    private Optional<Path> findActiveResumeFile(Long userId) {
        try {
            Path userDir = resolveUserDir(userId);
            if (Files.exists(userDir)) {
                try (Stream<Path> files = Files.list(userDir)) {
                    Optional<Path> uploaded = files
                            .filter(Files::isRegularFile)
                            .max(Comparator.comparingLong(p -> p.toFile().lastModified()));
                    if (uploaded.isPresent()) {
                        return uploaded;
                    }
                }
            }
            if ((userId == null || userId == 1L)
                    && defaultResumePath != null
                    && Files.exists(defaultResumePath)
                    && Files.isRegularFile(defaultResumePath)) {
                return Optional.of(defaultResumePath);
            }
        } catch (IOException ignored) {
        }
        return Optional.empty();
    }
}
