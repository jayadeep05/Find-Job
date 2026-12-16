package com.rajesh.emailsystem.dto;

import java.util.List;

public record PdfConfirmImportRequest(
        String fileName,
        List<Item> items
) {
    public record Item(
            String email,
            String firstName,
            String companyName,
            String location,
            String jobCategory,
            String experience
    ) {
    }
}
