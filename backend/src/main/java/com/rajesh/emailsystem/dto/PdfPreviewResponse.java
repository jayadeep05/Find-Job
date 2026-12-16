package com.rajesh.emailsystem.dto;

import java.util.List;
import java.util.Map;

public record PdfPreviewResponse(
        String fileName,
        String mode,
        List<String> matchedSections,
        Map<String, Integer> sectionCounts,
        int totalDetected,
        int newCount,
        int duplicateCount,
        int blockedCount,
        int repairedCount,
        List<PdfPreviewItem> items
) {
}
