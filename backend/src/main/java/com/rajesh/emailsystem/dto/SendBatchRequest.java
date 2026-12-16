package com.rajesh.emailsystem.dto;

import java.util.List;

public record SendBatchRequest(
        List<Long> recruiterIds,
        boolean sendAllPending,
        Integer maxCount,
        Integer delayMs,
        Boolean dryRunOverride,
        Long templateId
) {
}
