package com.rajesh.emailsystem.dto;

public record DashboardStatsResponse(
        long totalContacts,
        long pendingContacts,
        long sentContacts,
        long failedContacts,
        long skippedContacts,
        long totalLogs,
        long sentToday,
        int dailySendLimit,
        long followUpDueCount
) {
}
