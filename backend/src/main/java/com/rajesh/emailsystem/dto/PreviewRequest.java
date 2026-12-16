package com.rajesh.emailsystem.dto;

public record PreviewRequest(
        Long recruiterId,
        String firstName,
        String companyName,
        String email,
        String subjectTemplate,
        String bodyTemplate,
        String targetRole,
        String yearsExperience,
        String senderName,
        String senderPhone,
        String senderEmail,
        String sampleJobCategory,
        Boolean autoRoleFromContact
) {
}
