package com.rajesh.emailsystem.dto;

import java.time.Instant;

public record SharedPdfInfo(
        String fileName,
        long sizeBytes,
        Instant uploadedAt,
        String scanStatus,
        int emailCount,
        int roleCount,
        int placeCount,
        int newForMeCount
) {
}
