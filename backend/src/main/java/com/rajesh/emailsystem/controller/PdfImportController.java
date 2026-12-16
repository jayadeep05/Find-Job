package com.rajesh.emailsystem.controller;

import com.rajesh.emailsystem.dto.ActionStatusResponse;
import com.rajesh.emailsystem.dto.PdfConfirmImportRequest;
import com.rajesh.emailsystem.dto.PdfImportResponse;
import com.rajesh.emailsystem.dto.PdfPreviewResponse;
import com.rajesh.emailsystem.dto.SharedPdfInfo;
import com.rajesh.emailsystem.model.AppUser;
import com.rajesh.emailsystem.security.CurrentUserService;
import com.rajesh.emailsystem.service.JobPdfParserService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/pdf-import")
public class PdfImportController {

    private final JobPdfParserService pdfParserService;
    private final CurrentUserService currentUserService;

    public PdfImportController(JobPdfParserService pdfParserService, CurrentUserService currentUserService) {
        this.pdfParserService = pdfParserService;
        this.currentUserService = currentUserService;
    }

    @GetMapping("/folder-files")
    public List<String> listFolderFiles() {
        AppUser user = currentUserService.requireCurrentUser();
        return pdfParserService.listFolderPdfs(user);
    }

    @GetMapping("/shared-files")
    public List<SharedPdfInfo> listSharedFiles() {
        AppUser user = currentUserService.requireCurrentUser();
        return pdfParserService.listSharedPdfs(user);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @PostMapping(value = "/shared-upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public SharedPdfInfo uploadSharedPdf(@RequestParam("file") MultipartFile file) throws IOException {
        currentUserService.requireCurrentUser();
        return pdfParserService.storeSharedPdf(file);
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/shared-files/{fileName:.+}")
    public ResponseEntity<ActionStatusResponse> deleteSharedPdf(@PathVariable String fileName) throws IOException {
        currentUserService.requireCurrentUser();
        boolean removed = pdfParserService.deleteSharedPdf(fileName);
        if (!removed) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(new ActionStatusResponse(true, "Deleted shared PDF: " + fileName));
    }

    @PostMapping("/preview-shared")
    public PdfPreviewResponse previewSharedPdf(@RequestBody FolderImportRequest request) throws IOException {
        AppUser user = currentUserService.requireCurrentUser();
        return pdfParserService.previewFromSharedFile(user, request.fileName(), request.mode(), request.categories());
    }

    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PdfImportResponse uploadDailyPdf(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "mode", required = false, defaultValue = "AUTO_DETECT") String mode,
            @RequestParam(value = "categories", required = false) List<String> categories) throws IOException {
        AppUser user = currentUserService.requireCurrentUser();
        return pdfParserService.importFromUploadedPdf(user, file, mode, categories);
    }

    @PostMapping("/from-folder")
    public PdfImportResponse importFromFolder(@RequestBody FolderImportRequest request) throws IOException {
        AppUser user = currentUserService.requireCurrentUser();
        return pdfParserService.importFromFolderFile(user, request.fileName(), request.mode(), request.categories());
    }

    @PostMapping(value = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PdfPreviewResponse previewUploadedPdf(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "mode", required = false, defaultValue = "AUTO_DETECT") String mode,
            @RequestParam(value = "categories", required = false) List<String> categories) throws IOException {
        AppUser user = currentUserService.requireCurrentUser();
        return pdfParserService.previewFromUploadedPdf(user, file, mode, categories);
    }

    @PostMapping("/preview-folder")
    public PdfPreviewResponse previewFolderPdf(@RequestBody FolderImportRequest request) throws IOException {
        AppUser user = currentUserService.requireCurrentUser();
        return pdfParserService.previewFromFolderFile(user, request.fileName(), request.mode(), request.categories());
    }

    @PostMapping("/confirm")
    public PdfImportResponse confirmImport(@RequestBody PdfConfirmImportRequest request) {
        AppUser user = currentUserService.requireCurrentUser();
        return pdfParserService.confirmImport(user, request);
    }

    public record FolderImportRequest(String fileName, String mode, List<String> categories) {
    }
}
