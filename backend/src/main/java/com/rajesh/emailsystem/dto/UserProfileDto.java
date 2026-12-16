package com.rajesh.emailsystem.dto;

import com.rajesh.emailsystem.model.AccountStatus;
import com.rajesh.emailsystem.model.UserRole;

import java.time.Instant;

public record UserProfileDto(
        Long id,
        String username,
        String fullName,
        UserRole role,
        AccountStatus status,
        String currentCompany,
        String currentCompanyDomain,
        String targetRoles,
        String preferredLocations,
        Integer yearsExperience,
        boolean smtpConfigured,
        String smtpUsername,
        Instant createdAt,
        Instant updatedAt
) {
}
