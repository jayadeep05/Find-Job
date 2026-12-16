package com.rajesh.emailsystem.dto;

import com.rajesh.emailsystem.model.*;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

public record ScheduleResponse(
        Long id,
        String scheduleName,
        ScheduleTargetMode targetMode,
        String locationFilter,
        String jobCategoryFilter,
        LocalDate datewiseimportFilter,
        List<Long> selectedRecruiterIds,
        Integer maxCount,
        Integer delayMs,
        ScheduleType scheduleType,
        Instant scheduledAt,
        String timeOfDay,
        String daysOfWeek,
        String cronExpression,
        String zoneId,
        Boolean dryRunOverride,
        boolean enabled,
        ScheduleStatus status,
        Instant nextRunAt,
        Instant lastRunAt,
        Instant lastRunCompletedAt,
        String lastRunSummary,
        Instant createdAt,
        Instant updatedAt
) {
    public static ScheduleResponse fromEntity(ScheduledCampaign s) {
        List<Long> ids = List.of();
        if (s.getSelectedRecruiterIds() != null && !s.getSelectedRecruiterIds().isBlank()) {
            ids = Arrays.stream(s.getSelectedRecruiterIds().split(","))
                    .map(String::trim)
                    .filter(str -> !str.isEmpty())
                    .map(ScheduleResponse::parseIdSafely)
                    .filter(java.util.Objects::nonNull)
                    .toList();
        }
        return new ScheduleResponse(
                s.getId(),
                s.getScheduleName(),
                s.getTargetMode(),
                s.getLocationFilter(),
                s.getJobCategoryFilter(),
                s.getDatewiseimportFilter(),
                ids,
                s.getMaxCount(),
                s.getDelayMs(),
                s.getScheduleType(),
                s.getScheduledAt(),
                s.getTimeOfDay(),
                s.getDaysOfWeek(),
                s.getCronExpression(),
                s.getZoneId(),
                s.getDryRunOverride(),
                s.isEnabled(),
                s.getStatus(),
                s.getNextRunAt(),
                s.getLastRunAt(),
                s.getLastRunCompletedAt(),
                s.getLastRunSummary(),
                s.getCreatedAt(),
                s.getUpdatedAt()
        );
    }

    private static Long parseIdSafely(String raw) {
        try {
            return Long.valueOf(raw);
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
