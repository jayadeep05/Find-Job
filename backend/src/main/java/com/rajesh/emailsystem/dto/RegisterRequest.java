package com.rajesh.emailsystem.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank(message = "Username is required.")
        @Size(min = 3, max = 120, message = "Username must be between 3 and 120 characters.")
        String username,

        @NotBlank(message = "Password is required.")
        @Size(min = 6, max = 120, message = "Password must be at least 6 characters.")
        String password,

        @Size(max = 150)
        String fullName,

        @Size(max = 150)
        String currentCompany,

        @Size(max = 250)
        String currentCompanyDomain
) {
}
