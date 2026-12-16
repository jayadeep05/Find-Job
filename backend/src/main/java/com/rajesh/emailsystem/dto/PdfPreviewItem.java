package com.rajesh.emailsystem.dto;

public record PdfPreviewItem(
        String email,
        String originalEmail,
        boolean repaired,
        String firstName,
        String companyName,
        String location,
        String jobCategory,
        String experience,
        Integer expMinYears,
        Integer expMaxYears,
        String suggestedEmail,
        String state
) {
}
